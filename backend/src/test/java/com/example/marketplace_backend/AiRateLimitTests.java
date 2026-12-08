package com.example.marketplace_backend;

import java.util.*;
import javax.sql.DataSource;
import com.example.marketplace_backend.ai.client.MockLlmClient;
import com.example.marketplace_backend.category.Category;
import com.example.marketplace_backend.category.CategoryRepository;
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

/** AI 三端点共享单用户配额：超过 per-minute 后必须 429，且不触达模型。 */
@SpringBootTest(properties={
    "test.database.expected=ai_rate_test",
    "spring.datasource.url=${AI_RATE_TEST_DB_URL:jdbc:h2:mem:ai_rate_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}",
    "app.files.directory=./target/ai-rate-test-images",
    "app.ai.enabled=true",
    "app.ai.provider=mock",
    "app.ai.api-key=test-secret",
    "app.ai.rate-limit.per-minute=2",
    "app.rate-limit.enabled=true"
})
@AutoConfigureMockMvc @ActiveProfiles("test")
@ContextConfiguration(initializers=IsolatedDatabaseInitializer.class)
class AiRateLimitTests {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource; @Autowired UserRepository users;
    @Autowired CategoryRepository categories; @Autowired PasswordEncoder passwords; @Autowired MockLlmClient llm;
    MockHttpSession session; Long categoryId;

    @BeforeEach void setup() throws Exception {
        try(var c=dataSource.getConnection()){assertEquals("ai_rate_test",c.getCatalog().toLowerCase());}
        jdbc.update("delete from ai_call_logs");
        // MySQL 测试库保留迁移脚本的种子分类，先清空才能复用固定名称；H2 下这两条删除是空操作。
        jdbc.update("delete from categories");
        jdbc.update("delete from users");
        llm.reset();
        users.saveAndFlush(new User("seller","seller@example.test",passwords.encode("Testing42!"),"卖家",User.Role.USER));
        categoryId=categories.saveAndFlush(new Category("教材书籍",10)).id;
        session=(MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("username","seller","password","Testing42!"))))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    private void classify(String title) throws Exception {
        mvc.perform(post("/api/ai/classify").session(session).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("title",title,"description","描述"))));
    }

    @Test void thirdRequestWithinAMinuteIsRejectedAndNeverReachesModel() throws Exception {
        llm.enqueueJson("{\"categoryId\":"+categoryId+",\"categoryName\":\"教材书籍\",\"reason\":\"教材\"}");
        llm.enqueueJson("{\"categoryId\":"+categoryId+",\"categoryName\":\"教材书籍\",\"reason\":\"教材\"}");
        classify("第一件");classify("第二件");
        assertEquals(2,llm.requests().size());
        mvc.perform(post("/api/ai/risk-check").session(session).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("title","第三件","description","描述"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After","60"));
        assertEquals(2,llm.requests().size(),"被限流的请求不应调用模型");
        assertEquals(2,jdbc.queryForObject("select count(*) from ai_call_logs",Long.class),"限流发生在业务之前，不应产生日志");
    }
}
