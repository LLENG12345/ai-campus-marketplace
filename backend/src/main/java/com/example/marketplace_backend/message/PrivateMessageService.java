package com.example.marketplace_backend.message;

import java.time.Instant;
import java.util.*;
import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.common.*;
import com.example.marketplace_backend.product.ProductService;
import com.example.marketplace_backend.user.*;
import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrivateMessageService {
    private static final int WINDOW_SIZE = 50;
    private final PrivateConversationRepository conversations;
    private final PrivateMessageRepository messages;
    private final UserRepository users;
    private final CurrentUser current;
    private final ProductService products;

    public PrivateMessageService(PrivateConversationRepository conversations, PrivateMessageRepository messages,
                                 UserRepository users, CurrentUser current, ProductService products) {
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

    @Transactional
    public ConversationView openForProduct(Long productId) {
        Long me = current.id();
        Long peer = products.detail(productId).seller().id();
        if (me.equals(peer)) throw bad("不能向自己发送私信");
        User recipient = users.findById(peer).orElseThrow(PrivateMessageService::missing);
        if (!recipient.isEnabled()) throw conflict("对方账号暂不可用");
        // Serialize first creation for this ordered pair without retrying a failed transaction.
        Long low = Math.min(me, peer), high = Math.max(me, peer);
        users.findForUpdate(low).orElseThrow(PrivateMessageService::missing);
        PrivateConversation conversation = conversations.findByLowUserIdAndHighUserId(low, high)
                .orElseGet(() -> conversations.saveAndFlush(new PrivateConversation(me, peer)));
        return view(conversation, me);
    }

    @Transactional(readOnly = true)
    public PageResponse<ConversationView> inbox(int page, int size) {
        Long me = current.id();
        var validated = PageResponse.request(page, size);
        var request = PageRequest.of(validated.getPageNumber(), validated.getPageSize(),
                Sort.by(Sort.Direction.DESC, "lastMessageId").and(Sort.by(Sort.Direction.DESC, "id")));
        return PageResponse.from(conversations.inbox(me, request).map(c -> view(c, me)));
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

    @Transactional
    public MessageView send(Long id, String content, String clientId) {
        PrivateConversation c = member(id, true);
        Long me = current.id();
        User recipient = users.findById(c.peer(me)).orElseThrow(PrivateMessageService::missing);
        if (!recipient.isEnabled()) throw conflict("对方账号暂不可用，不能发送消息");
        String text = content.strip();
        if (text.isBlank()) throw bad("消息不能为空");
        var previous = messages.findByConversationIdAndClientId(id, clientId);
        if (previous.isPresent()) {
            PrivateMessage m = previous.get();
            if (!m.senderId.equals(me) || !m.content.equals(text)) throw conflict("消息标识已使用，请重新发送");
            return messageView(m, c);
        }
        PrivateMessage message = messages.saveAndFlush(new PrivateMessage(id, me, text, clientId));
        c.lastMessageId = message.id;
        return messageView(message, c);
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

    private ConversationView view(PrivateConversation c, Long me) {
        User peer = users.findById(c.peer(me)).orElseThrow(PrivateMessageService::missing);
        PrivateMessage last = c.lastMessageId == null ? null : messages.findById(c.lastMessageId).orElse(null);
        long unread = messages.countByConversationIdAndSenderIdNotAndIdGreaterThan(c.id, me, c.readId(me));
        return new ConversationView(c.id, new Peer(peer.getId(), peer.getNickname(),
                peer.getAvatarFileId() == null ? null : "/api/files/" + peer.getAvatarFileId(), peer.isEnabled()),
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
