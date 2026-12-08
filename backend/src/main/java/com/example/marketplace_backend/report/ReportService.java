package com.example.marketplace_backend.report;

import java.time.Instant;
import java.util.*;
import java.util.stream.StreamSupport;
import com.example.marketplace_backend.admin.AdminLogService;
import com.example.marketplace_backend.ai.AiCallLog;
import com.example.marketplace_backend.ai.AiCallLogRepository;
import com.example.marketplace_backend.ai.AiContentHash;
import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.notification.Notification;
import com.example.marketplace_backend.notification.NotificationService;
import com.example.marketplace_backend.product.*;
import com.example.marketplace_backend.user.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Service
public class ReportService {
    private final ReportRepository reports;
    private final ProductRepository products;
    private final UserRepository users;
    private final CurrentUser current;
    private final ProductService productService;
    private final AdminLogService logs;
    private final NotificationService notifications;
    private final AiCallLogRepository aiLogs;
    private final ObjectMapper mapper;

    public ReportService(ReportRepository reports, ProductRepository products, UserRepository users,
                         CurrentUser current, ProductService productService, AdminLogService logs,
                         NotificationService notifications, AiCallLogRepository aiLogs, ObjectMapper mapper) {
        this.reports = reports;
        this.products = products;
        this.users = users;
        this.current = current;
        this.productService = productService;
        this.logs = logs;
        this.notifications = notifications;
        this.aiLogs = aiLogs;
        this.mapper = mapper;
    }

    public record View(Long id, Long productId, String productTitle, Long reporterId, String reporterNickname,
                       String reason, Report.Status status, Long handledBy, String adminNote, Instant handledAt,
                       Instant createdAt, String aiRiskLevel, boolean aiRiskStale, List<String> aiRiskReasons) {}

    @Transactional
    public View create(Long productId, String reason) {
        String text = reason == null ? "" : reason.strip();
        if (text.isEmpty() || text.length() > 500) throw bad("举报理由须为 1～500 字");
        // 只允许举报公开可见商品，沿用详情页可见性，避免按 ID 探测草稿/下架等非公开信息。
        Product p = products.findById(productId).filter(v -> !v.deleted).orElseThrow(ReportService::missingProduct);
        boolean publiclyVisible = p.status == Product.Status.ON_SALE
                && users.findById(p.sellerId).map(User::isEnabled).orElse(false);
        if (!publiclyVisible) throw missingProduct();
        Long me = current.id();
        if (me.equals(p.sellerId)) throw bad("不能举报自己发布的商品");
        if (reports.existsByProductIdAndReporterIdAndStatus(productId, me, Report.Status.PENDING)) {
            throw conflict("你已提交过该商品的举报，请等待处理");
        }
        Report r = reports.saveAndFlush(new Report(productId, me, text));
        // 举报人提交响应不返回 AI 风险信息（该信息仅管理端可见）。
        return view(r, p, users.findById(me).orElse(null), false);
    }

    @Transactional(readOnly = true)
    public PageResponse<View> adminList(Report.Status status, Long productId, Long reporterId, int page, int size) {
        requireAdmin();
        Specification<Report> spec = (r, q, b) -> b.conjunction();
        if (status != null) spec = spec.and((r, q, b) -> b.equal(r.get("status"), status));
        if (productId != null) spec = spec.and((r, q, b) -> b.equal(r.get("productId"), productId));
        if (reporterId != null) spec = spec.and((r, q, b) -> b.equal(r.get("reporterId"), reporterId));
        var result = reports.findAll(spec, PageResponse.request(page, size));
        Map<Long, Product> productMap = new HashMap<>();
        products.findAllById(result.stream().map(r -> r.productId).distinct().toList())
                .forEach(p -> productMap.put(p.id, p));
        Map<Long, User> userMap = new HashMap<>();
        users.findAllById(result.stream().map(r -> r.reporterId).distinct().toList())
                .forEach(u -> userMap.put(u.getId(), u));
        return PageResponse.from(result.map(r -> view(r, productMap.get(r.productId), userMap.get(r.reporterId), true)));
    }

    @Transactional
    public View handle(Long id, String decision, String note) {
        requireAdmin();
        String text = note == null ? "" : note.strip();
        if (text.isEmpty() || text.length() > 255) throw bad("处理说明须为 1～255 字");
        Report r = reports.lockById(id).orElseThrow(ReportService::missingReport);
        if (r.status != Report.Status.PENDING) throw conflict("该举报已处理");
        Long me = current.id();
        Product p = products.findById(r.productId).orElseThrow(ReportService::missingProduct);

        Report.Status next;
        if ("RESOLVE".equals(decision)) {
            // 商品可能已被管理员直接下架或已售出，此时不再重复违规下架，只标记举报已处置。
            if (p.status != Product.Status.BLOCKED && p.status != Product.Status.SOLD) {
                productService.block(r.productId, text);
            }
            next = Report.Status.RESOLVED_BLOCKED;
            logs.record("RESOLVE_REPORT", "REPORT", r.id, text);
        } else if ("DISMISS".equals(decision)) {
            next = Report.Status.DISMISSED;
            logs.record("DISMISS_REPORT", "REPORT", r.id, text);
        } else {
            throw bad("未知的处理决定，仅支持 RESOLVE 或 DISMISS");
        }
        r.resolve(me, next, text);
        reports.saveAndFlush(r);

        String title = next == Report.Status.RESOLVED_BLOCKED ? "举报处理结果：商品已违规下架" : "举报处理结果：未发现违规";
        String content = next == Report.Status.RESOLVED_BLOCKED
                ? "你举报的商品《" + p.title + "》经核实已违规下架。"
                : "你举报的商品《" + p.title + "》经审核未发现违规。";
        notifications.publishAfterCommit(List.of(new Notification(
                r.reporterId, Notification.Type.SYSTEM, title, content, "PRODUCT", r.productId)));
        return view(r, p, users.findById(r.reporterId).orElse(null), true);
    }

    private View view(Report r, Product p, User reporter, boolean withAiRisk) {
        String riskLevel = null;
        boolean stale = false;
        List<String> reasons = List.of();
        if (withAiRisk && p != null) {
            Optional<AiCallLog> high = aiLogs.findTop1ByProductIdAndCallTypeAndRiskLevelOrderByIdDesc(
                    p.id, "RISK_CHECK", "HIGH");
            if (high.isPresent()) {
                riskLevel = high.get().riskLevel;
                stale = high.get().contentHash == null
                        || !high.get().contentHash.equals(AiContentHash.of(p.title, p.description));
                reasons = extract(high.get().resultJson, "reasons");
            }
        }
        return new View(r.id, r.productId, p == null ? "（商品不存在）" : p.title,
                r.reporterId, reporter == null ? "（用户不存在）" : reporter.getNickname(),
                r.reason, r.status, r.handledBy, r.adminNote, r.handledAt, r.createdAt,
                riskLevel, stale, reasons);
    }

    private List<String> extract(String resultJson, String field) {
        if (resultJson == null || resultJson.isBlank()) return List.of();
        try {
            JsonNode node = mapper.readTree(resultJson);
            return node.path(field).isArray()
                    ? StreamSupport.stream(node.path(field).spliterator(), false)
                            .map(item -> item.asText().strip()).filter(text -> !text.isBlank()).toList()
                    : List.of();
        } catch (RuntimeException ex) {
            return List.of();
        }
    }

    private void requireAdmin() {
        if (current.get().getRole() != User.Role.ADMIN) throw forbidden("仅管理员可处理举报");
    }

    private static BusinessException missingProduct() { return new BusinessException(HttpStatus.NOT_FOUND, "商品不存在或已删除"); }
    private static BusinessException missingReport() { return new BusinessException(HttpStatus.NOT_FOUND, "举报不存在"); }
    private static BusinessException conflict(String text) { return new BusinessException(HttpStatus.CONFLICT, text); }
    private static BusinessException bad(String text) { return new BusinessException(HttpStatus.BAD_REQUEST, text); }
    private static BusinessException forbidden(String text) { return new BusinessException(HttpStatus.FORBIDDEN, text); }
}
