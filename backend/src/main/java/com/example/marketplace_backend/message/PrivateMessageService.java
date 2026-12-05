package com.example.marketplace_backend.message;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.product.*;
import com.example.marketplace_backend.user.*;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Service
public class PrivateMessageService {
    private static final int WINDOW_SIZE = 50;
    private final PrivateConversationRepository conversations;
    private final PrivateMessageRepository messages;
    private final UserRepository users;
    private final CurrentUser current;
    private final ProductRepository products;
    public PrivateMessageService(PrivateConversationRepository conversations, PrivateMessageRepository messages,
                                 UserRepository users, CurrentUser current, ProductRepository products) {
        this.conversations = conversations;
        this.messages = messages;
        this.users = users;
        this.current = current;
        this.products = products;
    }

    public record Peer(Long id, String nickname, String avatarUrl, boolean enabled) {}
    public record ConversationView(Long id, Peer peer, String preview, Instant lastMessageAt,
                                   long unreadCount, long readThroughId, long peerReadThroughId) {}
    public record MessageView(Long id, Long senderId, String content, Instant createdAt, boolean read) {}
    public record MessageWindow(List<MessageView> records, boolean hasMore, long readThroughId,
                                long peerReadThroughId) {}

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ConversationView openForProduct(Long productId) {
        Product product = products.lockShared(productId)
                .filter(p -> !p.deleted && p.status == Product.Status.ON_SALE)
                .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "商品不存在或暂不可见"));
        return openWithPeer(product.sellerId, true);
    }

    // Internal entry used only after product visibility or private trade participation is authorized.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ConversationView openWithPeer(Long peer) {
        return openWithPeer(peer, true);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ConversationView openWithPeer(Long peer, boolean allowCreate) {
        requireReadCommitted();
        Long me = current.id();
        if (me.equals(peer)) throw bad("不能向自己发送私信");
        // Acquire both user locks in ascending ID order before touching private_conversations
        // so openWithPeer and send follow one DAG without gap-locking uk_private_conversation_pair.
        Long low = Math.min(me, peer), high = Math.max(me, peer);
        User lowUser = users.findForUpdate(low).orElseThrow(PrivateMessageService::missing);
        User highUser = users.findForShare(high).orElseThrow(PrivateMessageService::missing);
        Optional<Long> existing = conversations.findPairId(low, high);
        if (existing.isPresent()) {
            PrivateConversation locked = conversations.lock(existing.get())
                    .orElseThrow(PrivateMessageService::missing);
            return view(locked, me);
        }
        if (!allowCreate) {
            throw conflict("当前交易已关闭，不能发起新的私信会话");
        }
        User recipient = peer.equals(low) ? lowUser : highUser;
        if (!recipient.isEnabled()) throw conflict("对方账号暂不可用");
        PrivateConversation created = conversations.saveAndFlush(new PrivateConversation(me, peer));
        return view(created, me);
    }

    @Transactional(readOnly = true)
    public PageResponse<ConversationView> inbox(int page, int size) {
        Long me = current.id();
        var validated = PageResponse.request(page, size);
        var request = PageRequest.of(validated.getPageNumber(), validated.getPageSize(),
                Sort.by(Sort.Direction.DESC, "lastMessageId").and(Sort.by(Sort.Direction.DESC, "id")));
        var result = conversations.inbox(me, request);
        return new PageResponse<>(views(result.getContent(), me), result.getTotalElements(),
                result.getNumber() + 1, result.getSize());
    }

    @Transactional(readOnly = true)
    public long unreadCount() { return messages.unreadTotal(current.id()); }

    @Transactional(readOnly = true)
    public ConversationView detail(Long id) { return view(member(id, false), current.id()); }

    @Transactional(readOnly = true)
    public MessageWindow history(Long id, Long beforeId, Long afterId) {
        PrivateConversation c = member(id, false);
        if (beforeId != null && afterId != null) throw bad("不能同时使用前后游标");
        if ((beforeId != null && beforeId < 1) || (afterId != null && afterId < 0)) throw bad("消息游标不合法");
        var limit = PageRequest.of(0, WINDOW_SIZE + 1);
        List<PrivateMessage> result;
        if (afterId != null) result = messages.findByConversationIdAndIdGreaterThanOrderByIdAsc(id, afterId, limit);
        else if (beforeId != null) result = messages.findByConversationIdAndIdLessThanOrderByIdDesc(id, beforeId, limit);
        else result = messages.findByConversationIdOrderByIdDesc(id, limit);
        boolean hasMore = result.size() > WINDOW_SIZE;
        var page = new ArrayList<>(result.subList(0, Math.min(result.size(), WINDOW_SIZE)));
        if (afterId == null) Collections.reverse(page);
        Long me = current.id();
        return new MessageWindow(page.stream().map(m -> messageView(m, c)).toList(), hasMore,
                c.readId(me), c.readId(c.peer(me)));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MessageView send(Long id, String content, String clientId) {
        requireReadCommitted();
        Long me = current.id();
        Long peer = conversations.peerId(id, me).orElseThrow(PrivateMessageService::missing);
        // Match openWithPeer: users in ID order, then the conversation by primary key.
        User low = users.findForShare(Math.min(me, peer)).orElseThrow(PrivateMessageService::missing);
        User high = users.findForShare(Math.max(me, peer)).orElseThrow(PrivateMessageService::missing);
        User recipient = peer.equals(low.getId()) ? low : high;
        PrivateConversation c = member(id, true);
        if (!c.peer(me).equals(peer)) throw missing();
        if (!recipient.isEnabled()) throw conflict("对方账号暂不可用，不能发送消息");
        String text = content.strip();
        if (text.isBlank()) throw bad("消息不能为空");
        var previous = messages.findByConversationIdAndSenderIdAndClientId(id, me, clientId);
        if (previous.isPresent()) {
            PrivateMessage m = previous.get();
            if (!m.content.equals(text)) throw conflict("消息标识已使用，请重新发送");
            return messageView(m, c);
        }
        PrivateMessage message = messages.saveAndFlush(new PrivateMessage(id, me, text, clientId));
        c.lastMessageId = message.id;
        return messageView(message, c);
    }

    private static void requireReadCommitted() {
        // REQUIRED joins an existing transaction without changing its isolation.
        if (!Objects.equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel(),
                TransactionDefinition.ISOLATION_READ_COMMITTED)) {
            throw new IllegalTransactionStateException("Conversation writes require a READ_COMMITTED transaction");
        }
    }

    @Transactional
    public ConversationView markRead(Long id, Long throughId) {
        PrivateConversation c = member(id, true);
        PrivateMessage through = messages.findById(throughId).filter(m -> m.conversationId.equals(id))
                .orElseThrow(() -> bad("已读位置不属于此会话"));
        c.markRead(current.id(), through.id);
        return view(c, current.id());
    }

    private PrivateConversation member(Long id, boolean lock) {
        PrivateConversation c = (lock ? conversations.lock(id) : conversations.findById(id))
                .orElseThrow(PrivateMessageService::missing);
        if (!c.includes(current.id())) throw missing();
        return c;
    }

    private List<ConversationView> views(List<PrivateConversation> list, Long me) {
        if (list.isEmpty()) return List.of();
        Set<Long> peerIds = list.stream().map(c -> c.peer(me)).collect(Collectors.toSet());
        Set<Long> lastIds = list.stream().map(c -> c.lastMessageId).filter(Objects::nonNull).collect(Collectors.toSet());
        List<Long> conversationIds = list.stream().map(c -> c.id).toList();

        Map<Long, User> peerMap = users.findAllById(peerIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        Map<Long, PrivateMessage> lastMap = lastIds.isEmpty() ? Map.of()
                : messages.findAllById(lastIds).stream()
                        .collect(Collectors.toMap(m -> m.id, Function.identity()));
        Map<Long, Long> unreadMap = new HashMap<>();
        for (Object[] row : messages.countUnreadByConversationIds(conversationIds, me)) {
            unreadMap.put((Long) row[0], ((Number) row[1]).longValue());
        }

        return list.stream().map(c -> {
            User peer = peerMap.get(c.peer(me));
            if (peer == null) throw missing();
            PrivateMessage last = c.lastMessageId == null ? null : lastMap.get(c.lastMessageId);
            long unread = unreadMap.getOrDefault(c.id, 0L);
            return assembleView(c, me, peer, last, unread);
        }).toList();
    }

    private ConversationView view(PrivateConversation c, Long me) {
        User peer = users.findById(c.peer(me)).orElseThrow(PrivateMessageService::missing);
        PrivateMessage last = c.lastMessageId == null ? null : messages.findById(c.lastMessageId).orElse(null);
        long unread = messages.countByConversationIdAndSenderIdNotAndIdGreaterThan(c.id, me, c.readId(me));
        return assembleView(c, me, peer, last, unread);
    }

    private ConversationView assembleView(PrivateConversation c, Long me, User peer, PrivateMessage last, long unread) {
        String avatarUrl = peer.isEnabled() && peer.getAvatarFileId() != null
                ? "/api/files/" + peer.getAvatarFileId() : null;
        return new ConversationView(c.id, new Peer(peer.getId(), peer.getNickname(), avatarUrl, peer.isEnabled()),
                last == null ? "" : preview(last.content), last == null ? null : last.createdAt,
                unread, c.readId(me), c.readId(c.peer(me)));
    }

    private MessageView messageView(PrivateMessage m, PrivateConversation c) {
        return new MessageView(m.id, m.senderId, m.content, m.createdAt, m.id <= c.readId(c.peer(m.senderId)));
    }

    static String preview(String content) {
        String text = content.replaceAll("\\s+", " ");
        return text.codePointCount(0, text.length()) > 15
                ? text.substring(0, text.offsetByCodePoints(0, 15)) + "…" : text;
    }

    private static BusinessException missing() { return new BusinessException(HttpStatus.NOT_FOUND, "会话不存在或无权访问"); }
    private static BusinessException bad(String text) { return new BusinessException(HttpStatus.BAD_REQUEST, text); }
    private static BusinessException conflict(String text) { return new BusinessException(HttpStatus.CONFLICT, text); }
}
