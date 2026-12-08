package com.example.marketplace_backend.notification;

import java.time.Instant;
import java.util.List;
import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.common.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class NotificationService {
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationRepository notifications;
    private final PlatformTransactionManager txManager;
    private final CurrentUser current;

    public NotificationService(NotificationRepository notifications, PlatformTransactionManager txManager,
                               CurrentUser current) {
        this.notifications = notifications;
        this.txManager = txManager;
        this.current = current;
    }

    public record View(Long id, Notification.Type type, String title, String content,
                       String refType, Long refId, boolean read, Instant createdAt) {}
    public record Unread(long count) {}

    @Transactional(readOnly = true)
    public PageResponse<View> mine(int page, int size) {
        return PageResponse.from(notifications.findByUserIdOrderByIdDesc(current.id(),
                PageResponse.request(page, size)).map(this::view));
    }

    @Transactional(readOnly = true)
    public Unread unread() {
        return new Unread(notifications.countByUserIdAndReadAtIsNull(current.id()));
    }

    @Transactional
    public View markRead(Long id) {
        Notification notification = notifications.findByIdAndUserId(id, current.id())
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "通知不存在或无权访问"));
        notification.markRead();
        notifications.saveAndFlush(notification);
        return view(notification);
    }

    @Transactional
    public Unread markAllRead() {
        notifications.markAllRead(current.id(), Instant.now());
        return new Unread(0);
    }

    /**
     * 在业务事务提交后落库通知：业务回滚则不产生通知，通知写库失败只告警、不影响业务。
     * 构造 drafts 必须在业务事务内（此时仍能读到交易/商品数据），落库放到 AFTER_COMMIT。
     */
    public void publishAfterCommit(List<Notification> drafts) {
        if (drafts == null || drafts.isEmpty()) return;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { saveQuietly(drafts); }
            });
        } else {
            saveQuietly(drafts);
        }
    }

    private void saveQuietly(List<Notification> drafts) {
        try {
            // REQUIRES_NEW: afterCommit runs while the outer transaction's resources are still
            // bound to the thread but already committed. A fresh transaction avoids joining a
            // committed EntityManager and losing the writes.
            TransactionTemplate tx = new TransactionTemplate(txManager);
            tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            tx.executeWithoutResult(status -> {
                for (Notification draft : drafts) notifications.save(draft);
            });
        } catch (RuntimeException ex) {
            // 通知失败不回滚业务，但留足可追踪信息供人工按恢复方法补齐（见交接文档）。
            log.error("Failed to persist {} notification(s); business unaffected. Drafts: {}",
                    drafts.size(),
                    drafts.stream().map(d -> "userId=" + d.userId + ",type=" + d.type
                            + ",title=" + d.title + ",refType=" + d.refType + ",refId=" + d.refId).toList(),
                    ex);
        }
    }

    private View view(Notification n) {
        return new View(n.id, n.type, n.title, n.content, n.refType, n.refId, n.readAt != null, n.createdAt);
    }
}
