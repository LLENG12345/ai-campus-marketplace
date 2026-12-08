package com.example.marketplace_backend;

import java.util.*;
import javax.sql.DataSource;
import com.example.marketplace_backend.user.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** app.ai.enabled=false（或未配置密钥）时：状态关闭、三端点一律 503，且不落日志。 */
@SpringBootTest(properties={
    "test.database.expected=ai_disabled_test",
    "spring.datasource.url=${AI_DISABLED_TEST_DB_URL:jdbc:h2:mem:ai_disabled_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}",
    "app.files.directory=./target/ai-disabled-test-images",
    "app.ai.enabled=false",
    "app.ai.provider=mock",
    "app.ai.api-key=test-secret"
})
@AutoConfigureMockMvc @ActiveProfiles("test")
@ContextConfiguration(initializers=IsolatedDatabaseInitializer.class)
class AiDisabledTests {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource; @Autowired UserRepository users; @Autowired PasswordEncoder passwords;
    MockHttpSession session;

    @BeforeEach void setup() throws Exception {
        try(var c=dataSource.getConnection()){assertEquals("ai_disabled_test",c.getCatalog().toLowerCase());}
        jdbc.update("delete from ai_call_logs");
        // MySQL 测试库保留迁移脚本的种子数据，先清空才能复用固定用户名；H2 下为空操作。
        jdbc.update("delete from categories");
        jdbc.update("delete from users");
        users.saveAndFlush(new User("seller","seller@example.test",passwords.encode("Testing42!"),"卖家",User.Role.USER));
        session=(MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("username","seller","password","Testing42!"))))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    @Test void statusReportsDisabledAndEndpointsFailClosed() throws Exception {
        mvc.perform(get("/api/ai/status").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false));
        String message="AI 功能未启用或未配置密钥，请联系管理员";
        mvc.perform(post("/api/ai/classify").session(session).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("title","标题","description","描述"))))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.message").value(message));
        mvc.perform(post("/api/ai/describe").session(session).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("mode","GENERATE","title","标题","condition","GOOD","price",new java.math.BigDecimal("1.00")))))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.message").value(message));
        mvc.perform(post("/api/ai/risk-check").session(session).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("title","标题","description","描述"))))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.message").value(message));
        assertEquals(0,jdbc.queryForObject("select count(*) from ai_call_logs",Long.class),"未启用时不应写调用日志");
    }
}
