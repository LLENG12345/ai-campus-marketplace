package com.example.marketplace_backend;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import com.example.marketplace_backend.category.*;
import com.example.marketplace_backend.config.*;
import com.example.marketplace_backend.file.FileService;
import com.example.marketplace_backend.product.*;
import com.example.marketplace_backend.user.*;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "test.database.expected=round3_test",
    "spring.datasource.url=${ROUND3_TEST_DB_URL:jdbc:h2:mem:round3_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}",
    "app.files.directory=./target/round3-review-test-images",
    "app.files.max-per-user=5"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ContextConfiguration(initializers = IsolatedDatabaseInitializer.class)
class Round3ReviewRegressionTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired CategoryRepository categories;
    @Autowired ProductRepository products;
    @Autowired PasswordEncoder passwords;
    @Autowired FileService fileService;
    @Autowired SecurityJson securityJson;

    MockHttpSession seller, buyer, outsider, admin;
    Long sellerId, buyerId, outsiderId, adminId, categoryId;

    @BeforeEach
    void setup() throws Exception {
        try (var c = dataSource.getConnection()) {
            assertEquals("round3_test", c.getCatalog().toLowerCase());
        }
        jdbc.update("update users set avatar_file_id=null");
        jdbc.update("update products set reserved_trade_id=null");
        for (String table : List.of("trade_status_history", "trades", "favorites", "private_messages",
                "private_conversations", "product_images", "products", "uploaded_files",
                "categories", "admin_operation_logs", "users")) {
            jdbc.update("delete from " + table);
        }
        String hash = passwords.encode("Testing42!");
        sellerId = users.saveAndFlush(new User("rv_seller", "rv_seller@example.test", hash, "卖家", User.Role.USER)).getId();
        buyerId = users.saveAndFlush(new User("rv_buyer", "rv_buyer@example.test", hash, "买家", User.Role.USER)).getId();
        outsiderId = users.saveAndFlush(new User("rv_outsider", "rv_outsider@example.test", hash, "访客", User.Role.USER)).getId();
        adminId = users.saveAndFlush(new User("rv_admin", "rv_admin@example.test", hash, "管理员", User.Role.ADMIN)).getId();
        categoryId = categories.saveAndFlush(new Category("复核分类", 10)).id;
        seller = login("rv_seller");
        buyer = login("rv_buyer");
        outsider = login("rv_outsider");
        admin = login("rv_admin");
    }

    private MockHttpSession login(String username) throws Exception {
        return (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf())
                        .contentType("application/json")
                        .content(json.writeValueAsString(Map.of("username", username, "password", "Testing42!"))))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);
    }

    private Long uploadPng(MockHttpSession session) throws Exception {
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", bytes);
        String body = mvc.perform(multipart("/api/files")
                        .file(new MockMultipartFile("file", "pic.png", "image/png", bytes.toByteArray()))
                        .session(session).with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("data").get("id").asLong();
    }

    private Long createPublishedProduct(String title, Long fileId) throws Exception {
        String body = mvc.perform(post("/api/products").session(seller).with(csrf())
                        .contentType("application/json")
                        .content(json.writeValueAsString(Map.of(
                                "title", title, "description", "完整物品描述", "price", 88,
                                "categoryId", categoryId, "condition", "GOOD", "location", "图书馆",
                                "imageIds", List.of(fileId)))))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        Long productId = json.readTree(body).get("data").get("id").asLong();
        mvc.perform(post("/api/products/" + productId + "/publish").session(seller).with(csrf()))
                .andExpect(status().isOk());
        return productId;
    }

    private Long applyTrade(MockHttpSession session, Long productId) throws Exception {
        String body = mvc.perform(post("/api/products/" + productId + "/trades").session(session).with(csrf())
                        .contentType("application/json")
                        .content(json.writeValueAsString(Map.of("buyerNote", "想买"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("data").get("id").asLong();
    }

    @Test
    void tradeBuyerRetainsDetailAndImageAccessWhileReservedAndSoldButOutsiderDoesNot() throws Exception {
        Long fileId = uploadPng(seller);
        Long productId = createPublishedProduct("iPhone 15 二手", fileId);
        mvc.perform(put("/api/products/" + productId + "/favorite").session(outsider).with(csrf())).andExpect(status().isOk());

        Long tradeId = applyTrade(buyer, productId);
        mvc.perform(post("/api/trades/" + tradeId + "/accept").session(seller).with(csrf())).andExpect(status().isOk());

        // RESERVED: trade buyer can read product detail & image; non-party favoriter gets 404
        mvc.perform(get("/api/products/" + productId).session(buyer)).andExpect(status().isOk());
        mvc.perform(get("/api/files/" + fileId).session(buyer)).andExpect(status().isOk());
        mvc.perform(get("/api/products/" + productId).session(outsider)).andExpect(status().isNotFound());
        mvc.perform(get("/api/files/" + fileId).session(outsider)).andExpect(status().isNotFound());

        // COMPLETED -> SOLD: trade buyer still retains access; outsider still gets 404
        mvc.perform(post("/api/trades/" + tradeId + "/complete").session(buyer).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/products/" + productId).session(buyer)).andExpect(status().isOk());
        mvc.perform(get("/api/files/" + fileId).session(buyer)).andExpect(status().isOk());
        mvc.perform(get("/api/products/" + productId).session(outsider)).andExpect(status().isNotFound());
        mvc.perform(get("/api/files/" + fileId).session(outsider)).andExpect(status().isNotFound());
    }

    @Test
    void disabledSellerBlocksCompletionAndConversationAllowsExistingHistoryOnly() throws Exception {
        Long fileId = uploadPng(seller);
        Long productId = createPublishedProduct("交易治理商品", fileId);
        Long tradeId = applyTrade(buyer, productId);
        Long rejectedId = applyTrade(outsider, productId);

        // Open existing conversation between buyer and seller before seller is disabled
        String convBody = mvc.perform(post("/api/trades/" + tradeId + "/conversation").session(buyer).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Long convId = json.readTree(convBody).get("data").get("id").asLong();

        mvc.perform(post("/api/trades/" + tradeId + "/accept").session(seller).with(csrf())).andExpect(status().isOk());
        // Outsider's trade was rejected; outsider never had a conversation -> cannot initiate new DM
        mvc.perform(post("/api/trades/" + rejectedId + "/conversation").session(outsider).with(csrf()))
                .andExpect(status().isConflict());

        // Disable seller mid-trade
        User s = users.findById(sellerId).orElseThrow();
        s.changeStatus(false);
        users.saveAndFlush(s);

        // Buyer cannot complete trade with disabled seller, but CAN re-open existing DM thread & cancel trade
        mvc.perform(get("/api/trades/" + tradeId).session(buyer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trade.actions.complete").value(false))
                .andExpect(jsonPath("$.data.trade.actions.cancel").value(true));
        mvc.perform(post("/api/trades/" + tradeId + "/complete").session(buyer).with(csrf()))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/trades/" + tradeId + "/conversation").session(buyer).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(convId));
        mvc.perform(post("/api/trades/" + tradeId + "/cancel").session(buyer).with(csrf())
                        .contentType("application/json")
                        .content(json.writeValueAsString(Map.of("reason", "卖家异常取消"))))
                .andExpect(status().isOk());
    }

    @Test
    void adminTradeSearchIsCaseInsensitiveAndAdminReadOnlyDisablesActions() throws Exception {
        Long fileId = uploadPng(seller);
        Long productId = createPublishedProduct("MacBook Air M2", fileId);
        // Admin participates as buyer on this product
        Long tradeId = applyTrade(admin, productId);

        mvc.perform(get("/api/admin/trades").session(admin).param("keyword", "macbook"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].actions.cancel").value(false));
        mvc.perform(get("/api/admin/trades/" + tradeId).session(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trade.actions.cancel").value(false));
    }

    @Test
    void softDeleteReleasesFilesAndCarryOverGuardsWork() throws Exception {
        Long fileId = uploadPng(seller);
        Long productId = createPublishedProduct("软删释放图", fileId);
        mvc.perform(delete("/api/products/" + productId).session(seller).with(csrf())).andExpect(status().isOk());
        mvc.perform(delete("/api/files/" + fileId).session(seller).with(csrf())).andExpect(status().isOk());

        // Category requires sortOrder and checks existence (404) before name conflict (409)
        mvc.perform(post("/api/admin/categories").session(admin).with(csrf())
                        .contentType("application/json")
                        .content(json.writeValueAsString(Map.of("name", "缺排序", "enabled", true, "reason", "测试"))))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/admin/categories/999999").session(admin).with(csrf())
                        .contentType("application/json")
                        .content(json.writeValueAsString(Map.of("name", "复核分类", "enabled", true, "sortOrder", 1, "reason", "测试"))))
                .andExpect(status().isNotFound());

        // Unicode full-width space rejected
        mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json")
                        .content(json.writeValueAsString(Map.of(
                                "username", "fw_check", "email", "fw_check@example.test",
                                "password", "Testing42!", "nickname", "\u3000\u3000"))))
                .andExpect(status().isBadRequest());

        // RateLimitFilter returns 429 on burst
        var filter = new RateLimitFilter(true, securityJson);
        FilterChain passThrough = (req, res) -> ((MockHttpServletResponse) res).setStatus(200);
        for (int i = 0; i < 20; i++) {
            var req = new MockHttpServletRequest("POST", "/api/auth/login");
            req.setRemoteAddr("10.1.1.1");
            var res = new MockHttpServletResponse();
            filter.doFilter(req, res, passThrough);
            assertEquals(200, res.getStatus());
        }
        var req = new MockHttpServletRequest("POST", "/api/auth/login");
        req.setRemoteAddr("10.1.1.1");
        var res = new MockHttpServletResponse();
        filter.doFilter(req, res, passThrough);
        assertEquals(429, res.getStatus());

        // Orphan purge works cleanly
        Long orphan = uploadPng(buyer);
        assertTrue(fileService.purgeOrphan(orphan));
        mvc.perform(get("/api/files/" + orphan).session(buyer)).andExpect(status().isNotFound());
    }
}
