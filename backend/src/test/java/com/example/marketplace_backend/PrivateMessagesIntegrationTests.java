package com.example.marketplace_backend;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import com.example.marketplace_backend.category.*;
import com.example.marketplace_backend.product.*;
import com.example.marketplace_backend.user.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "test.database.expected=private_message_test",
    "spring.datasource.url=${DM_TEST_DB_URL:jdbc:h2:mem:private_message_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}"
})
@AutoConfigureMockMvc @ActiveProfiles("test")
@org.springframework.test.context.ContextConfiguration(initializers=IsolatedDatabaseInitializer.class)
class PrivateMessagesIntegrationTests {
    private static final String API = "/api/private-messages";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired UserRepository users;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;
    @Autowired PasswordEncoder passwords;
    MockHttpSession buyer, seller, outsider, admin;
    Long buyerId, sellerId, sellerProduct, buyerProduct, otherProduct;

    @BeforeEach void setup() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertEquals("private_message_test", connection.getCatalog().toLowerCase(), "Never clean a business database");
        }
        jdbc.update("update users set avatar_file_id=null");
        for (String table : List.of("private_messages", "private_conversations", "product_images", "products",
                "uploaded_files", "categories", "admin_operation_logs", "users")) jdbc.update("delete from " + table);
        sellerId = user("chat_seller", User.Role.USER);
        buyerId = user("chat_buyer", User.Role.USER);
        Long other = user("chat_other", User.Role.USER);
        user("chat_admin", User.Role.ADMIN);
        Long category = categories.saveAndFlush(new Category("测试分类", 10)).id;
        sellerProduct = product(sellerId, category);
        buyerProduct = product(buyerId, category);
        otherProduct = product(other, category);
        seller = login("chat_seller"); buyer = login("chat_buyer");
        outsider = login("chat_other"); admin = login("chat_admin");
    }

    Long user(String name, User.Role role) {
        return users.saveAndFlush(new User(name, name + "@example.test", passwords.encode("Testing42!"), "测试用户", role)).getId();
    }
    Long product(Long owner, Long category) {
        Product p = new Product(); p.sellerId = owner; p.categoryId = category;
        p.title = "咨询测试物品"; p.description = "用于隔离测试"; p.price = BigDecimal.ONE;
        p.condition = Product.Condition.GOOD; p.location = "公共交接点"; p.status = Product.Status.ON_SALE;
        return products.saveAndFlush(p).id;
    }
    MockHttpSession login(String name) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("username", name, "password", "Testing42!"))))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }
    ResultActions postJson(String path, MockHttpSession session, Object data) throws Exception {
        return mvc.perform(post(path).session(session).with(csrf()).contentType("application/json").content(json.writeValueAsString(data)));
    }
    Long open(MockHttpSession session, Long product) throws Exception {
        var result = postJson(API + "/conversations", session, Map.of("productId", product))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(result).get("data").get("id").asLong();
    }
    String path(Long id) { return API + "/conversations/" + id; }
    Long send(MockHttpSession session, Long id, String text) throws Exception {
        var result = postJson(path(id) + "/messages", session, Map.of("content", text, "clientId", UUID.randomUUID().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.read").value(false)).andReturn().getResponse().getContentAsString();
        return json.readTree(result).get("data").get("id").asLong();
    }
    void unread(MockHttpSession session, long count) throws Exception {
        mvc.perform(get(API + "/unread-count").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.data.count").value(count));
    }

    @Test void messagesAreUnreadUntilExplicitReadAndReplyUpdatesBothSides() throws Exception {
        Long id = open(buyer, sellerProduct);
        mvc.perform(get(API + "/conversations").session(buyer)).andExpect(jsonPath("$.data.total").value(0));
        Long first = send(buyer, id, "请问物品还在吗？"); unread(seller, 1); unread(buyer, 0);
        mvc.perform(get(path(id) + "/messages").session(seller)).andExpect(jsonPath("$.data.records[0].read").value(false));
        unread(seller, 1); // GET and polling alone must not acknowledge messages.
        postJson(path(id) + "/read", seller, Map.of("throughId", first)).andExpect(status().isOk()); unread(seller, 0);
        mvc.perform(get(path(id) + "/messages").session(buyer)).andExpect(jsonPath("$.data.records[0].read").value(true));
        Long reply = send(seller, id, "还在，可以咨询。"); unread(buyer, 1);
        postJson(path(id) + "/read", buyer, Map.of("throughId", reply)).andExpect(status().isOk()); unread(buyer, 0);
        mvc.perform(get(path(id) + "/messages").session(seller)).andExpect(jsonPath("$.data.records[1].read").value(true));
    }

    @Test void sameUserPairSharesOneThreadInEitherDirection() throws Exception {
        Long id = open(buyer, sellerProduct);
        assertEquals(id, open(buyer, sellerProduct));
        assertEquals(id, open(seller, buyerProduct));
        assertEquals(1, jdbc.queryForObject("select count(*) from private_conversations", Integer.class));
        postJson(API + "/conversations", seller, Map.of("productId", sellerProduct)).andExpect(status().isBadRequest());
    }

    @Test void simultaneousOpeningDoesNotCreateDuplicateConversations() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(3);
        try {
            List<Future<Long>> results = new ArrayList<>();
            for (int i = 0; i < 3; i++) results.add(executor.submit(() -> open(buyer, sellerProduct)));
            Set<Long> ids = new HashSet<>();
            for (Future<Long> result : results) ids.add(result.get(15, TimeUnit.SECONDS));
            assertEquals(1, ids.size());
        } finally { executor.shutdownNow(); }
    }

    @Test void inboxHasLatestPreviewExactlyFifteenCodepointsAndActivityOrder() throws Exception {
        Long first = open(buyer, sellerProduct), second = open(buyer, otherProduct);
        String content = "一二三四五六七八九十一二三四五六七八";
        send(seller, first, content);
        mvc.perform(get(API + "/conversations").session(buyer))
                .andExpect(jsonPath("$.data.records[0].preview").value(content.substring(0, 15) + "…"))
                .andExpect(jsonPath("$.data.records[0].unreadCount").value(1))
                .andExpect(jsonPath("$.data.records[0].peer.email").doesNotExist());
        send(outsider, second, "你好");
        mvc.perform(get(API + "/conversations").session(buyer)).andExpect(jsonPath("$.data.records[0].id").value(second));
        String emojis = "😀".repeat(16);
        send(seller, first, emojis);
        mvc.perform(get(API + "/conversations").session(buyer))
                .andExpect(jsonPath("$.data.records[0].id").value(first))
                .andExpect(jsonPath("$.data.records[0].preview").value("😀".repeat(15) + "…"));
    }

    @Test void nonMembersIncludingAdminsCannotInspectSendOrAcknowledge() throws Exception {
        Long id = open(buyer, sellerProduct), message = send(buyer, id, "仅双方可见");
        for (MockHttpSession session : List.of(outsider, admin)) {
            mvc.perform(get(path(id)).session(session)).andExpect(status().isNotFound());
            mvc.perform(get(path(id) + "/messages").session(session)).andExpect(status().isNotFound());
            postJson(path(id) + "/messages", session, Map.of("content", "越权", "clientId", UUID.randomUUID().toString())).andExpect(status().isNotFound());
            postJson(path(id) + "/read", session, Map.of("throughId", message)).andExpect(status().isNotFound());
            unread(session, 0);
        }
        mvc.perform(get(API + "/conversations")).andExpect(status().isUnauthorized());
        mvc.perform(post(path(id) + "/messages").session(buyer).contentType("application/json")
                .content(json.writeValueAsString(Map.of("content", "缺失令牌", "clientId", UUID.randomUUID().toString())))).andExpect(status().isForbidden());
    }

    @Test void readCursorIsMonotonicAndDoesNotReadUnseenNewerMessages() throws Exception {
        Long id = open(buyer, sellerProduct);
        Long first = send(buyer, id, "第一条"), second = send(buyer, id, "第二条");
        postJson(path(id) + "/read", seller, Map.of("throughId", first)).andExpect(status().isOk()); unread(seller, 1);
        postJson(path(id) + "/read", seller, Map.of("throughId", second)).andExpect(status().isOk());
        postJson(path(id) + "/read", seller, Map.of("throughId", first)).andExpect(status().isOk()); unread(seller, 0);
        send(buyer, id, "随后到达"); unread(seller, 1);
        Long another = open(buyer, otherProduct), foreign = send(buyer, another, "别的会话");
        postJson(path(id) + "/read", seller, Map.of("throughId", foreign)).andExpect(status().isBadRequest());
    }

    @Test void retryIsIdempotentAndContentAndInputAreValidated() throws Exception {
        Long id = open(buyer, sellerProduct);
        String key = UUID.randomUUID().toString();
        var payload = Map.of("content", "同一次发送", "clientId", key);
        postJson(path(id) + "/messages", buyer, payload).andExpect(status().isOk());
        postJson(path(id) + "/messages", buyer, payload).andExpect(status().isOk()); unread(seller, 1);
        assertEquals(1, jdbc.queryForObject("select count(*) from private_messages", Integer.class));
        postJson(path(id) + "/messages", buyer, Map.of("content", "不同内容", "clientId", key)).andExpect(status().isConflict());
        for (String text : List.of("   ", "x".repeat(2001))) {
            postJson(path(id) + "/messages", buyer, Map.of("content", text, "clientId", UUID.randomUUID().toString())).andExpect(status().isBadRequest());
        }
        postJson(path(id) + "/messages", buyer, Map.of("content", "伪造发送者", "clientId", UUID.randomUUID().toString(), "senderId", sellerId)).andExpect(status().isBadRequest());
    }

    @Test void cursorPaginationPreservesMessageOrderAndReportsReadWatermark() throws Exception {
        Long id = open(buyer, sellerProduct);
        List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 53; i++) ids.add(send(buyer, id, "消息 " + i));
        mvc.perform(get(path(id) + "/messages").session(seller))
                .andExpect(jsonPath("$.data.records.length()").value(50))
                .andExpect(jsonPath("$.data.records[0].id").value(ids.get(3)))
                .andExpect(jsonPath("$.data.hasMore").value(true));
        mvc.perform(get(path(id) + "/messages").session(seller).param("beforeId", ids.get(3).toString()))
                .andExpect(jsonPath("$.data.records.length()").value(3)).andExpect(jsonPath("$.data.records[0].id").value(ids.get(0)));
        mvc.perform(get(path(id) + "/messages").session(seller).param("afterId", ids.get(51).toString()))
                .andExpect(jsonPath("$.data.records.length()").value(1)).andExpect(jsonPath("$.data.records[0].id").value(ids.get(52)));
        mvc.perform(get(path(id) + "/messages").session(seller).param("afterId", "0").param("beforeId", "2")).andExpect(status().isBadRequest());
    }

    @Test void disabledPeerCannotReceiveNewMessagesButHistoryRemainsReadable() throws Exception {
        Long id = open(buyer, sellerProduct); send(buyer, id, "历史消息");
        User user = users.findById(sellerId).orElseThrow(); user.changeStatus(false); users.saveAndFlush(user);
        mvc.perform(get(path(id)).session(buyer)).andExpect(status().isOk()).andExpect(jsonPath("$.data.peer.enabled").value(false));
        mvc.perform(get(path(id) + "/messages").session(buyer)).andExpect(status().isOk());
        postJson(path(id) + "/messages", buyer, Map.of("content", "新的消息", "clientId", UUID.randomUUID().toString())).andExpect(status().isConflict());
        mvc.perform(get(API + "/unread-count").session(seller)).andExpect(status().isUnauthorized());
    }
}
