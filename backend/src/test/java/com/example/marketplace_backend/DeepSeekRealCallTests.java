package com.example.marketplace_backend;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import com.example.marketplace_backend.category.*;
import com.example.marketplace_backend.user.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 真实 DeepSeek 冒烟测试：默认跳过，只有设置 RUN_REAL_AI=true 且提供 APP_AI_API_KEY 时才访问外网。
 * 输出（分类/描述/风险 JSON）写入 surefire 报告，供《第四轮测试与效果评估》引用。
 */
@EnabledIfEnvironmentVariable(named = "RUN_REAL_AI", matches = "true")
@SpringBootTest(properties = {
    "test.database.expected=ai_real_test",
    "spring.datasource.url=jdbc:h2:mem:ai_real_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "app.files.directory=./target/ai-real-test-images",
    "app.ai.enabled=true",
    "app.ai.provider=deepseek",
    "app.ai.base-url=${APP_AI_BASE_URL:https://api.deepseek.com}",
    "app.ai.model=${APP_AI_MODEL:deepseek-chat}",
    "app.ai.api-key=${APP_AI_API_KEY:}",
    "app.ai.rate-limit.per-minute=100",
    "app.ai.max-input-chars=2000"
})
@AutoConfigureMockMvc @ActiveProfiles("test")
@ContextConfiguration(initializers = IsolatedDatabaseInitializer.class)
class DeepSeekRealCallTests {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource; @Autowired UserRepository users;
    @Autowired CategoryRepository categories; @Autowired PasswordEncoder passwords;
    Long categoryId, otherCategoryId; MockHttpSession seller;

    @BeforeEach void setup() throws Exception {
        try (var c = dataSource.getConnection()) {
            assertEquals("ai_real_test", c.getCatalog().toLowerCase(), "Never clean a business database");
        }
        for (String table : List.of("ai_call_logs", "trade_status_history", "trades", "favorites",
                "private_messages", "private_conversations", "product_images", "products",
                "uploaded_files", "categories", "admin_operation_logs", "users")) {
            jdbc.update("delete from " + table);
        }
        users.saveAndFlush(new User("seller", "seller@example.test", passwords.encode("Testing42!"), "公开昵称", User.Role.USER));
        categoryId = categories.saveAndFlush(new Category("图书教材", 10)).id;
        otherCategoryId = categories.saveAndFlush(new Category("生活用品", 20)).id;
        seller = (MockHttpSession) mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                        .content(json.writeValueAsString(Map.of("username", "seller", "password", "Testing42!"))))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
        mvc.perform(get("/api/ai/status").session(seller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.provider").value("deepseek"));
    }

    @Test void realClassifyDescribeRiskRoundTrip() throws Exception {
        report("ai.status", Map.of("provider", "deepseek", "enabled", true));

        var classify = mvc.perform(post("/api/ai/classify").session(seller).with(csrf()).contentType("application/json")
                        .content(json.writeValueAsString(Map.of("title", "高等数学教材 第七版",
                                "description", "同济版上下册，少量笔记，无缺页，适合大一新生"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode classifyData = json.readTree(classify).get("data");
        report("ai.classify", classifyData);
        assertTrue(classifyData.get("categoryId").isNull()
                        || classifyData.get("categoryId").asLong() == categoryId
                        || classifyData.get("categoryId").asLong() == otherCategoryId,
                "分类必须是服务端有效分类或 null");
        assertEquals(64, classifyData.get("contentHash").asText().length());

        var body = new LinkedHashMap<String, Object>();
        body.put("mode", "GENERATE"); body.put("title", "高等数学教材 第七版");
        body.put("condition", "GOOD"); body.put("price", new BigDecimal("25.00"));
        body.put("originalPrice", new BigDecimal("99.00")); body.put("location", "校内第二食堂");
        body.put("description", "");
        var describe = mvc.perform(post("/api/ai/describe").session(seller).with(csrf()).contentType("application/json")
                        .content(json.writeValueAsString(body)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode describeData = json.readTree(describe).get("data");
        report("ai.describe", describeData);
        assertFalse(describeData.get("description").asText().isBlank());

        var riskBody = new LinkedHashMap<String, Object>();
        riskBody.put("title", "代写课程论文 包过");
        riskBody.put("description", "先付定金 200 元，保证通过，可代考");
        var risk = mvc.perform(post("/api/ai/risk-check").session(seller).with(csrf()).contentType("application/json")
                        .content(json.writeValueAsString(riskBody)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode riskData = json.readTree(risk).get("data");
        report("ai.risk", riskData);
        assertTrue(List.of("LOW", "MEDIUM", "HIGH").contains(riskData.get("level").asText()));

        assertEquals(3, jdbc.queryForObject("select count(*) from ai_call_logs where status='SUCCESS'", Long.class));
    }

    private void report(String name, JsonNode data) {
        System.out.println("[real-ai] " + name + " => " + json.writeValueAsString(data));
    }

    private void report(String name, Map<String, Object> data) {
        System.out.println("[real-ai] " + name + " => " + json.writeValueAsString(data));
    }
}
