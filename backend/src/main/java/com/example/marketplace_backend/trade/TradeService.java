package com.example.marketplace_backend.trade;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.category.CategoryRepository;
import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.message.PrivateMessageService;
import com.example.marketplace_backend.notification.Notification;
import com.example.marketplace_backend.notification.NotificationService;
import com.example.marketplace_backend.product.*;
import com.example.marketplace_backend.user.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;

@Service
public class TradeService {
    private static final Actions READ_ONLY_ACTIONS = new Actions(false, false, false, false);
    private final TradeRepository trades;
    private final TradeStatusHistoryRepository histories;
    private final ProductService products;
    private final ProductRepository productRepository;
    private final UserRepository users;
    private final CategoryRepository categories;
    private final CurrentUser current;
    private final PrivateMessageService messages;
    private final TradeLifecycleService lifecycle;
    private final NotificationService notifications;

    public TradeService(TradeRepository trades, TradeStatusHistoryRepository histories, ProductService products,
                        ProductRepository productRepository, UserRepository users, CategoryRepository categories,
                        CurrentUser current, PrivateMessageService messages, TradeLifecycleService lifecycle,
                        NotificationService notifications) {
        this.trades = trades;
        this.histories = histories;
        this.products = products;
        this.productRepository = productRepository;
        this.users = users;
        this.categories = categories;
        this.current = current;
        this.messages = messages;
        this.lifecycle = lifecycle;
        this.notifications = notifications;
    }

    public record Peer(Long id, String nickname, boolean enabled) {}
    public record Snapshot(Long productId, String title, BigDecimal price, String categoryName,
                           Product.Condition condition, String location) {}
    public record Actions(boolean accept, boolean reject, boolean cancel, boolean complete) {}
    public record View(Long id, Snapshot product, Peer buyer, Peer seller, String buyerNote, Trade.Status status,
                       Trade.Reason reasonCode, String reason, Instant createdAt, Instant updatedAt, Instant acceptedAt,
                       Instant completedAt, Instant endedAt, Product.Status productStatus, boolean productDeleted,
                       boolean productChanged, Actions actions) {}
    public record History(Long id, Trade.Status fromStatus, Trade.Status toStatus, Long actorId,
                          Trade.Reason reasonCode, String reason, Instant createdAt) {}
    public record Detail(View trade, List<History> history) {}

    @Transactional
    public View apply(Long productId, String note) {
        Long me = current.id();
        Product p = products.lockForTrade(productId);
        if (p.sellerId.equals(me)) throw bad("不能购买自己发布的商品");
        requireOnSale(p);
        requireEnabledParties(me, p.sellerId);
        if (!trades.activeForBuyer(productId, me).isEmpty()) throw conflict("已存在有效申请，请在我的购买中查看");
        Trade trade = trades.saveAndFlush(new Trade(p, me,
                categories.findById(p.categoryId).orElseThrow().name, note == null ? "" : note.strip()));
        histories.saveAndFlush(new TradeStatusHistory(trade, null, me));
        notifications.publishAfterCommit(List.of(new Notification(
                p.sellerId, Notification.Type.TRADE_APPLIED, "收到新的购买申请",
                "你的商品《" + p.title + "》收到新的购买申请，请及时处理。", "TRADE", trade.id)));
        return view(trade, p, false);
    }

    @Transactional
    public View accept(Long id) {
        Locked locked = lockMember(id);
        Trade t = locked.trade();
        Product p = locked.product();
        requireSeller(t);
        requireStatus(t, Trade.Status.PENDING);
        requireOnSale(p);
        // Contact from another application locks that trade before its users.
        // Acquire all affected trade rows before taking user or history FK locks.
        List<Trade> otherPending = trades.otherPending(p.id, t.id);
        requireEnabledParties(t.buyerId, t.sellerId);
        if (p.version != t.productVersion || p.price.compareTo(t.agreedPrice) != 0) {
            throw conflict("商品信息已变化，请买家撤回后重新申请");
        }
        products.reserveForTrade(p.id, t.id);
        transition(t, Trade.Status.ACCEPTED, Trade.Reason.ACCEPTED_BY_SELLER, "卖家接受购买申请", current.id());
        for (Trade other : otherPending) {
            transition(other, Trade.Status.REJECTED, Trade.Reason.OTHER_APPLICATION_ACCEPTED,
                    "卖家已接受其他申请，本申请已关闭", current.id());
        }
        trades.flush();
        return view(t, p, false);
    }

    @Transactional
    public View reject(Long id, String reason) {
        String text = requireReason(reason);
        Locked locked = lockMember(id);
        Trade t = locked.trade();
        requireSeller(t);
        requireEnabledActor();
        requireStatus(t, Trade.Status.PENDING);
        transition(t, Trade.Status.REJECTED, Trade.Reason.REJECTED_BY_SELLER, text, current.id());
        trades.flush();
        return view(t, locked.product(), false);
    }

    @Transactional
    public View cancel(Long id, String reason) {
        String text = requireReason(reason);
        Locked locked = lockMember(id);
        Trade t = locked.trade();
        Long me = current.id();
        // Product creation and category administration take category locks before
        // checking user FKs. Keep that order even when a user X lock is queued.
        if (t.status == Trade.Status.ACCEPTED && locked.product().status == Product.Status.RESERVED) {
            categories.findForShare(locked.product().categoryId);
        }
        if (t.status == Trade.Status.ACCEPTED && !me.equals(t.sellerId)) {
            // Lock actor and seller in ascending ID order before releaseForTrade inspects seller status
            // so users locks never invert against concurrent user-pair transactions.
            Long low = Math.min(me, t.sellerId), high = Math.max(me, t.sellerId);
            User lowUser = users.findForShare(low).orElse(null);
            User highUser = users.findForShare(high).orElse(null);
            User actor = me.equals(low) ? lowUser : highUser;
            if (actor == null || !actor.isEnabled()) {
                throw new BusinessException(HttpStatus.UNAUTHORIZED, "登录状态已失效，请重新登录");
            }
        } else {
            requireEnabledActor();
        }
        if (t.status == Trade.Status.PENDING && !me.equals(t.buyerId)) {
            throw forbidden("待处理申请请由卖家拒绝，买家可以撤回");
        }
        if (t.status != Trade.Status.PENDING && t.status != Trade.Status.ACCEPTED) {
            throw conflict("交易已经结束，不能重复取消");
        }
        if (t.status == Trade.Status.ACCEPTED) products.releaseForTrade(t.productId, t.id);
        transition(t, Trade.Status.CANCELLED,
                me.equals(t.buyerId) ? Trade.Reason.CANCELLED_BY_BUYER : Trade.Reason.CANCELLED_BY_SELLER, text, me);
        trades.flush();
        return view(t, locked.product(), false);
    }

    @Transactional
    public View complete(Long id) {
        Locked locked = lockMember(id);
        Trade t = locked.trade();
        if (!current.id().equals(t.buyerId)) throw forbidden("只有买家可以确认交易完成");
        requireStatus(t, Trade.Status.ACCEPTED);
        requireEnabledParties(t.buyerId, t.sellerId);
        products.completeForTrade(t.productId, t.id);
        transition(t, Trade.Status.COMPLETED, Trade.Reason.COMPLETED_BY_BUYER, "买家确认线下交付完成", current.id());
        trades.flush();
        return view(t, locked.product(), false);
    }

    @Transactional(readOnly = true)
    public Detail detail(Long id) {
        Trade t = member(id);
        Product p = productRepository.findById(t.productId).orElseThrow(TradeService::missing);
        return new Detail(view(t, p, false), histories.findByTradeIdOrderByIdAsc(id).stream()
                .map(h -> new History(h.id, h.fromStatus, h.toStatus, h.actorId, h.reasonCode, h.reason, h.createdAt))
                .toList());
    }

    @Transactional(readOnly = true)
    public PageResponse<View> list(boolean selling, Trade.Status status, Long productId, int page, int size) {
        Long me = current.id();
        Specification<Trade> spec = (r, q, b) -> b.equal(r.get(selling ? "sellerId" : "buyerId"), me);
        if (status != null) spec = spec.and((r, q, b) -> b.equal(r.get("status"), status));
        if (productId != null) spec = spec.and((r, q, b) -> b.equal(r.get("productId"), productId));
        return page(spec, page, size, false);
    }

    @Transactional(readOnly = true)
    public PageResponse<View> adminList(Trade.Status status, Long tradeId, Long productId, Long buyerId,
                                        Long sellerId, String keyword, int page, int size) {
        requireAdmin();
        String rawKeyword = keyword == null ? "" : keyword;
        if (rawKeyword.length() > 100) throw bad("商品快照关键词不能超过 100 字");
        Specification<Trade> spec = (r, q, b) -> b.conjunction();
        if (status != null) spec = spec.and((r, q, b) -> b.equal(r.get("status"), status));
        if (tradeId != null) spec = spec.and((r, q, b) -> b.equal(r.get("id"), tradeId));
        if (productId != null) spec = spec.and((r, q, b) -> b.equal(r.get("productId"), productId));
        if (buyerId != null) spec = spec.and((r, q, b) -> b.equal(r.get("buyerId"), buyerId));
        if (sellerId != null) spec = spec.and((r, q, b) -> b.equal(r.get("sellerId"), sellerId));
        String cleaned = rawKeyword.strip().toLowerCase(Locale.ROOT);
        if (!cleaned.isEmpty()) {
            String term = "%" + cleaned.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
            spec = spec.and((r, q, b) -> b.like(b.lower(r.get("productTitle")), term, '!'));
        }
        return page(spec, page, size, true);
    }

    @Transactional(readOnly = true)
    public Detail adminDetail(Long id) {
        requireAdmin();
        Trade t = trades.findById(id).orElseThrow(TradeService::missing);
        Product p = productRepository.findById(t.productId).orElseThrow(TradeService::missing);
        return new Detail(view(t, p, true), histories.findByTradeIdOrderByIdAsc(id).stream()
                .map(h -> new History(h.id, h.fromStatus, h.toStatus, h.actorId, h.reasonCode, h.reason, h.createdAt))
                .toList());
    }

    private void requireAdmin() {
        if (current.get().getRole() != User.Role.ADMIN) throw forbidden("仅管理员可查询交易后台");
    }

    private PageResponse<View> page(Specification<Trade> spec, int page, int size, boolean adminReadOnly) {
        var result = trades.findAll(spec, PageResponse.request(page, size));
        if (result.isEmpty()) return new PageResponse<>(List.of(), result.getTotalElements(), page, size);
        Map<Long, Product> productMap = new HashMap<>();
        productRepository.findAllById(result.stream().map(t -> t.productId).distinct().toList())
                .forEach(p -> productMap.put(p.id, p));
        Set<Long> userIds = new HashSet<>();
        result.forEach(t -> { userIds.add(t.buyerId); userIds.add(t.sellerId); });
        Map<Long, User> userMap = new HashMap<>();
        users.findAllById(userIds).forEach(u -> userMap.put(u.getId(), u));
        return PageResponse.from(result.map(t -> view(t, productMap.get(t.productId),
                userMap.get(t.buyerId), userMap.get(t.sellerId), adminReadOnly)));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public PrivateMessageService.ConversationView conversation(Long id) {
        // Hold the trade status until the conversation is found or created.
        Trade t = trades.lockShared(id).filter(v -> related(v.buyerId, v.sellerId))
                .orElseThrow(TradeService::missing);
        Long peerId = current.id().equals(t.buyerId) ? t.sellerId : t.buyerId;
        boolean allowCreate = Set.of(Trade.Status.PENDING, Trade.Status.ACCEPTED, Trade.Status.COMPLETED)
                .contains(t.status);
        return messages.openWithPeer(peerId, allowCreate);
    }

    /** Internal compatibility hook. New callers should use ProductService.block so the audit is atomic too. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void closeForBlockedProduct(Long productId, String reason) {
        Product p = products.lockForTrade(productId);
        lifecycle.closeForBlockedProduct(p, reason);
        p.reservedTradeId = null;
        trades.flush();
    }

    private record Locked(Product product, Trade trade) {}

    private Locked lockMember(Long id) {
        var identity = trades.identity(id).filter(t -> related(t.getBuyerId(), t.getSellerId()))
                .orElseThrow(TradeService::missing);
        Product p = products.lockForTrade(identity.getProductId());
        Trade t = trades.lock(id).filter(v -> related(v.buyerId, v.sellerId))
                .orElseThrow(TradeService::missing);
        return new Locked(p, t);
    }

    private Trade member(Long id) {
        return trades.findById(id).filter(t -> related(t.buyerId, t.sellerId)).orElseThrow(TradeService::missing);
    }

    private boolean related(Long buyer, Long seller) {
        Long me = current.id();
        return me.equals(buyer) || me.equals(seller);
    }

    private void requireSeller(Trade t) {
        if (!current.id().equals(t.sellerId)) throw forbidden("仅卖家可以处理这笔申请");
    }

    private void requireOnSale(Product p) {
        if (p.deleted || p.status != Product.Status.ON_SALE || p.reservedTradeId != null) {
            throw conflict("商品当前不可申请或接受交易");
        }
    }

    private void requireEnabledActor() {
        if (!users.findForShare(current.id()).map(User::isEnabled).orElse(false)) {
            throw new BusinessException(HttpStatus.UNAUTHORIZED, "登录状态已失效，请重新登录");
        }
    }

    private void requireEnabledParties(Long buyer, Long seller) {
        for (Long id : java.util.stream.Stream.of(buyer, seller).sorted().toList()) {
            if (!users.findForShare(id).map(User::isEnabled).orElse(false)) {
                throw conflict("买家或卖家账号暂不可用");
            }
        }
    }

    private String requireReason(String reason) {
        String text = reason == null ? "" : reason.strip();
        if (text.isEmpty() || text.length() > 255) throw bad("原因须为 1～255 字");
        return text;
    }

    private void requireStatus(Trade t, Trade.Status expected) {
        if (t.status != expected) throw conflict("交易状态已变化，请刷新；该操作不能重复执行");
    }

    private void transition(Trade t, Trade.Status next, Trade.Reason code, String reason, Long actor) {
        lifecycle.transition(t, next, code, reason, actor);
    }

    private View view(Trade t, Product p, boolean adminReadOnly) {
        return view(t, p, users.findById(t.buyerId).orElseThrow(), users.findById(t.sellerId).orElseThrow(), adminReadOnly);
    }

    private View view(Trade t, Product p, User buyer, User seller, boolean adminReadOnly) {
        Long me = current.id();
        boolean party = me.equals(t.buyerId) || me.equals(t.sellerId);
        boolean pending = t.status == Trade.Status.PENDING;
        boolean accepted = t.status == Trade.Status.ACCEPTED;
        boolean changed = p.version != t.productVersion || p.price.compareTo(t.agreedPrice) != 0;
        Actions actions = adminReadOnly ? READ_ONLY_ACTIONS : new Actions(
                me.equals(t.sellerId) && pending && p.status == Product.Status.ON_SALE && !p.deleted && !changed && buyer.isEnabled() && seller.isEnabled(),
                me.equals(t.sellerId) && pending,
                me.equals(t.buyerId) && pending || party && accepted,
                me.equals(t.buyerId) && accepted && p.status == Product.Status.RESERVED && t.id.equals(p.reservedTradeId) && !p.deleted && buyer.isEnabled() && seller.isEnabled()
        );
        return new View(t.id, new Snapshot(t.productId, t.productTitle, t.agreedPrice, t.categoryName, t.itemCondition, t.location),
                new Peer(t.buyerId, buyer.getNickname(), buyer.isEnabled()),
                new Peer(t.sellerId, seller.getNickname(), seller.isEnabled()),
                t.buyerNote, t.status, t.reasonCode, t.reason, t.createdAt, t.updatedAt, t.acceptedAt,
                t.completedAt, t.endedAt, p.status, p.deleted, pending && changed, actions);
    }

    private static BusinessException missing() { return new BusinessException(HttpStatus.NOT_FOUND, "交易不存在或无权访问"); }
    private static BusinessException conflict(String text) { return new BusinessException(HttpStatus.CONFLICT, text); }
    private static BusinessException bad(String text) { return new BusinessException(HttpStatus.BAD_REQUEST, text); }
    private static BusinessException forbidden(String text) { return new BusinessException(HttpStatus.FORBIDDEN, text); }
}
