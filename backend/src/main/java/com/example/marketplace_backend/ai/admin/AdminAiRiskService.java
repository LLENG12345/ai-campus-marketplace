package com.example.marketplace_backend.ai.admin;

import java.util.*;
import com.example.marketplace_backend.ai.*;
import com.example.marketplace_backend.ai.dto.AiDtos;
import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.product.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理端风险复核列表。展示每个商品最近一次 HIGH 风险预检结果，
 * stale=true 表示商品当前内容指纹已与检测时不同，需要重新检测。
 */
@Service
public class AdminAiRiskService {
    /** 复核队列只扫描最近的记录，避免历史数据无限增长拖慢后台列表。 */
    private static final int SCAN_LIMIT = 1000;

    private final AiCallLogService callLogs;
    private final ProductRepository products;
    private final tools.jackson.databind.ObjectMapper mapper;

    public AdminAiRiskService(AiCallLogService callLogs, ProductRepository products,
                              tools.jackson.databind.ObjectMapper mapper) {
        this.callLogs = callLogs;
        this.products = products;
        this.mapper = mapper;
    }

    @Transactional(readOnly = true)
    public PageResponse<AiDtos.RiskView> risks(String level, Boolean stale, int page, int size) {
        PageResponse.request(page, size); // 复用统一的页码校验
        String normalized = level == null || level.isBlank() ? "HIGH" : level.strip().toUpperCase(Locale.ROOT);
        if (!Set.of("LOW", "MEDIUM", "HIGH").contains(normalized)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "未知的风险等级: " + level);
        }

        List<AiCallLog> rows = callLogs.highRiskLogs(normalized, SCAN_LIMIT);
        Map<Long, AiCallLog> latestByProduct = new LinkedHashMap<>();
        for (AiCallLog row : rows) {
            latestByProduct.putIfAbsent(row.productId, row);
        }
        Set<Long> productIds = latestByProduct.keySet();
        Map<Long, Product> productMap = new HashMap<>();
        products.findAllById(productIds).forEach(product -> productMap.put(product.id, product));

        List<AiDtos.RiskView> views = new ArrayList<>();
        for (AiCallLog entry : latestByProduct.values()) {
            Product product = productMap.get(entry.productId);
            String currentHash = product == null ? null : AiContentHash.of(product.title, product.description);
            boolean isStale = currentHash == null || !currentHash.equals(entry.contentHash);
            if (stale != null && stale != isStale) continue;
            views.add(new AiDtos.RiskView(entry.id, entry.productId,
                    product == null ? "（商品不存在）" : product.title, entry.riskLevel,
                    reasons(entry.resultJson), suggestions(entry.resultJson),
                    entry.contentHash, isStale, entry.createdAt));
        }
        int total = views.size();
        int from = Math.min((page - 1) * size, total);
        int to = Math.min(from + size, total);
        return new PageResponse<>(List.copyOf(views.subList(from, to)), total, page, size);
    }

    private List<String> reasons(String resultJson) {
        return extract(resultJson, "reasons");
    }

    private List<String> suggestions(String resultJson) {
        return extract(resultJson, "suggestions");
    }

    private List<String> extract(String resultJson, String field) {
        if (resultJson == null || resultJson.isBlank()) return List.of();
        try {
            tools.jackson.databind.JsonNode node = mapper.readTree(resultJson);
            return node.path(field).isArray()
                    ? java.util.stream.StreamSupport.stream(node.path(field).spliterator(), false)
                            .map(item -> item.asText().strip()).filter(text -> !text.isBlank()).toList()
                    : List.of();
        } catch (RuntimeException ex) {
            return List.of();
        }
    }
}
