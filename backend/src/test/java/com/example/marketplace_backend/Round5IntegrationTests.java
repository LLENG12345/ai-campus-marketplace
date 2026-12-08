package com.example.marketplace_backend;

import java.math.BigDecimal;
import java.util.*;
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
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "test.database.expected=round5_test",
    "spring.datasource.url=${ROUND5_TEST_DB_URL:jdbc:h2:mem:round5_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}",
    "app.files.directory=./target/round5-test-images"
})
@AutoConfigureMockMvc @ActiveProfiles("test")
@ContextConfiguration(initializers=IsolatedDatabaseInitializer.class)
class Round5IntegrationTests {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource; @Autowired UserRepository users;
    @Autowired CategoryRepository categories; @Autowired ProductRepository products;
    @Autowired PasswordEncoder passwords;
    Long sellerId, buyerId, otherId, categoryId;
    MockHttpSession seller, buyer, other, admin;

    @BeforeEach void setup() throws Exception {
        try (var c = dataSource.getConnection()) { assertEquals("round5_test", c.getCatalog().toLowerCase(), "Never clean a business database"); }
        jdbc.update("update users set avatar_file_id=null");
        jdbc.update("update products set reserved_trade_id=null");
        for (String table : List.of("reports", "notifications", "ai_call_logs", "trade_status_history", "trades",
                "favorites", "private_messages", "private_conversations", "product_images", "products",
                "uploaded_files", "categories", "admin_operation_logs", "users"))
            jdbc.update("delete from " + table);
        String hash = passwords.encode("Testing42!");
        sellerId = user("seller", hash, User.Role.USER);
        buyerId = user("buyer", hash, User.Role.USER);
        otherId = user("other", hash, User.Role.USER);
        user("admin", hash, User.Role.ADMIN);
        categoryId = categories.saveAndFlush(new Category("教材书籍", 10)).id;
        seller = login("seller"); buyer = login("buyer"); other = login("other"); admin = login("admin");
    }

    Long user(String name, String hash, User.Role role) {
        return users.saveAndFlush(new User(name, name + "@example.test", hash, "公开昵称", role)).getId();
    }
    MockHttpSession login(String name) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("username", name, "password", "Testing42!"))))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }
    Product item() {
        Product p = new Product(); p.sellerId = sellerId; p.categoryId = categoryId; p.title = "阅读灯";
        p.description = "支持充电，功能正常"; p.price = new BigDecimal("25.00"); p.condition = Product.Condition.GOOD;
        p.location = "图书馆门口"; p.status = Product.Status.ON_SALE;
        return products.saveAndFlush(p);
    }
    JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }
    long notifications(Long userId) {
        return jdbc.queryForObject("select count(*) from notifications where user_id=?", Long.class, userId);
    }
    long unread(Long userId) {
        return jdbc.queryForObject("select count(*) from notifications where user_id=? and read_at is null", Long.class, userId);
    }
    Long apply(MockHttpSession session, Long productId) throws Exception {
        return data(mvc.perform(post("/api/products/" + productId + "/trades").session(session).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("buyerNote", "想购买"))))
                .andExpect(status().isCreated())).get("id").asLong();
    }

    @Test void applyAcceptCompleteNotifyTheRightUsersInOrder() throws Exception {
        Long productId = item().id;
        Long trade = apply(buyer, productId);
        assertEquals(1, notifications(sellerId));
        assertEquals(1, unread(sellerId));

        Long otherTrade = apply(other, productId);
        assertEquals(2, notifications(sellerId));

        mvc.perform(post("/api/trades/" + trade + "/accept").session(seller).with(csrf())).andExpect(status().isOk());
        assertEquals(1, notifications(buyerId));
        assertEquals(1, notifications(otherId));
        assertEquals("TRADE_ACCEPTED", jdbc.queryForObject(
                "select type from notifications where user_id=?", String.class, buyerId));
        assertEquals("TRADE_REJECTED", jdbc.queryForObject(
                "select type from notifications where user_id=?", String.class, otherId));
        assertEquals("REJECTED", jdbc.queryForObject(
                "select status from trades where id=?", String.class, otherTrade));

        mvc.perform(post("/api/trades/" + trade + "/complete").session(buyer).with(csrf())).andExpect(status().isOk());
        assertEquals(3, notifications(sellerId));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from notifications where user_id=? and type='TRADE_COMPLETED'", Long.class, sellerId));
    }

    @Test void rejectAndCancelNotifyTheCounterparty() throws Exception {
        Long rejected = item().id;
        Long t1 = apply(buyer, rejected);
        mvc.perform(post("/api/trades/" + t1 + "/reject").session(seller).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("reason", "已卖出"))))
                .andExpect(status().isOk());
        assertEquals("TRADE_REJECTED", jdbc.queryForObject(
                "select type from notifications where user_id=?", String.class, buyerId));

        Long cancelled = item().id;
        Long t2 = apply(buyer, cancelled);
        mvc.perform(post("/api/trades/" + t2 + "/accept").session(seller).with(csrf())).andExpect(status().isOk());
        mvc.perform(post("/api/trades/" + t2 + "/cancel").session(buyer).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("reason", "不需要了"))))
                .andExpect(status().isOk());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from notifications where user_id=? and type='TRADE_CANCELLED'", Long.class, sellerId));
    }

    @Test void notificationsAreScopedToOwnerAndSupportMarkRead() throws Exception {
        Long productId = item().id;
        apply(buyer, productId); // notifies seller

        mvc.perform(get("/api/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/notifications/unread-count").session(seller)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(1));

        long notificationId = jdbc.queryForObject("select id from notifications where user_id=?", Long.class, sellerId);
        // Other users cannot mark another user's notification as read.
        mvc.perform(put("/api/notifications/" + notificationId + "/read").session(buyer).with(csrf()))
                .andExpect(status().isNotFound());
        assertEquals(1, unread(sellerId));

        mvc.perform(put("/api/notifications/" + notificationId + "/read").session(seller).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.read").value(true));
        assertEquals(0, unread(sellerId));

        // A second notification then mark-all-read clears the badge.
        apply(other, productId);
        mvc.perform(put("/api/notifications/read-all").session(seller).with(csrf())).andExpect(status().isOk());
        assertEquals(0, unread(sellerId));
        assertEquals(2, notifications(sellerId));
    }

    @Test void reportRequiresReasonAndBlocksDuplicatesAndSelfReports() throws Exception {
        Long productId = item().id;
        mvc.perform(post("/api/products/" + productId + "/reports").session(buyer).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("reason", "  "))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/products/" + productId + "/reports").session(buyer).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("reason", "涉嫌代写服务"))))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/products/" + productId + "/reports").session(buyer).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("reason", "再次举报"))))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/products/" + productId + "/reports").session(seller).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("reason", "自己举报"))))
                .andExpect(status().isBadRequest());
        assertEquals(1, jdbc.queryForObject("select count(*) from reports", Long.class));
    }

    @Test void reportRejectsNonPublicProducts() throws Exception {
        // 草稿商品不可举报（沿用详情页可见性，防止按 ID 探测非公开信息）
        Long draft = item().id;
        jdbc.update("update products set status='DRAFT' where id=?", draft);
        mvc.perform(post("/api/products/" + draft + "/reports").session(buyer).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("reason", "违规内容"))))
                .andExpect(status().isNotFound());
        // 已删除商品不可举报
        Long deleted = item().id;
        jdbc.update("update products set deleted=1 where id=?", deleted);
        mvc.perform(post("/api/products/" + deleted + "/reports").session(buyer).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("reason", "违规内容"))))
                .andExpect(status().isNotFound());
        assertEquals(0, jdbc.queryForObject("select count(*) from reports", Long.class));
    }

    @Test void adminResolveBlocksProductAndNotifiesReporterAndSeller() throws Exception {
        Long productId = item().id;
        mvc.perform(post("/api/products/" + productId + "/reports").session(buyer).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("reason", "疑似代考服务"))))
                .andExpect(status().isCreated());
        long reportId = jdbc.queryForObject("select id from reports", Long.class);

        // Non-admin cannot list or handle reports.
        mvc.perform(get("/api/admin/reports").session(buyer)).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/reports/" + reportId + "/handle").session(buyer).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("decision", "RESOLVE", "note", "核实违规"))))
                .andExpect(status().isForbidden());

        mvc.perform(get("/api/admin/reports").session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].status").value("PENDING"));

        mvc.perform(post("/api/admin/reports/" + reportId + "/handle").session(admin).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("decision", "RESOLVE", "note", "核实为违规代考服务"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("RESOLVED_BLOCKED"));

        assertEquals("BLOCKED", jdbc.queryForObject("select status from products where id=?", String.class, productId));
        assertEquals("SYSTEM", jdbc.queryForObject("select type from notifications where user_id=?", String.class, buyerId));
        assertEquals("SYSTEM", jdbc.queryForObject("select type from notifications where user_id=?", String.class, sellerId));
        assertEquals(1, jdbc.queryForObject("select count(*) from reports where status='RESOLVED_BLOCKED'", Long.class));
    }

    @Test void adminDismissKeepsProductAndNotifiesReporter() throws Exception {
        Long productId = item().id;
        mvc.perform(post("/api/products/" + productId + "/reports").session(buyer).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("reason", "商品描述夸大"))))
                .andExpect(status().isCreated());
        long reportId = jdbc.queryForObject("select id from reports", Long.class);

        mvc.perform(post("/api/admin/reports/" + reportId + "/handle").session(admin).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("decision", "DISMISS", "note", "描述属实，驳回"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DISMISSED"));

        assertEquals("ON_SALE", jdbc.queryForObject("select status from products where id=?", String.class, productId));
        assertEquals("SYSTEM", jdbc.queryForObject("select type from notifications where user_id=?", String.class, buyerId));
        assertEquals(0, notifications(sellerId));
        mvc.perform(post("/api/admin/reports/" + reportId + "/handle").session(admin).with(csrf())
                .contentType("application/json").content(json.writeValueAsString(Map.of("decision", "DISMISS", "note", "重复处理"))))
                .andExpect(status().isConflict());
    }
}
