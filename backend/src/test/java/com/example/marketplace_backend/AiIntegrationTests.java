package com.example.marketplace_backend;

import java.math.BigDecimal;
import java.util.*;
import javax.sql.DataSource;
import com.example.marketplace_backend.ai.client.LlmException;
import com.example.marketplace_backend.ai.client.MockLlmClient;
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
    "test.database.expected=ai_test",
    "spring.datasource.url=${AI_TEST_DB_URL:jdbc:h2:mem:ai_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}",
    "app.files.directory=./target/ai-test-images",
    "app.ai.enabled=true",
    "app.ai.provider=mock",
    "app.ai.api-key=test-secret",
    "app.ai.model=deepseek-chat",
    "app.ai.rate-limit.per-minute=1000",
    "app.ai.max-input-chars=2000"
})
@AutoConfigureMockMvc @ActiveProfiles("test")
@ContextConfiguration(initializers=IsolatedDatabaseInitializer.class)
class AiIntegrationTests {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource; @Autowired UserRepository users;
    @Autowired CategoryRepository categories; @Autowired ProductRepository products;
    @Autowired PasswordEncoder passwords; @Autowired MockLlmClient llm;
    Long sellerId,otherSellerId,adminId,categoryId,otherCategoryId; MockHttpSession seller,otherSeller,admin,buyer;

    @BeforeEach void setup() throws Exception {
        try(var c=dataSource.getConnection()){assertEquals("ai_test",c.getCatalog().toLowerCase(),"Never clean a business database");}
        for(String table:List.of("ai_call_logs","trade_status_history","trades","favorites","private_messages","private_conversations","product_images","products","uploaded_files","categories","admin_operation_logs","users"))
            jdbc.update("delete from "+table);
        llm.reset();
        String hash=passwords.encode("Testing42!");
        sellerId=user("seller",hash,User.Role.USER); otherSellerId=user("other",hash,User.Role.USER);
        adminId=user("admin",hash,User.Role.ADMIN); user("buyer",hash,User.Role.USER);
        categoryId=categories.saveAndFlush(new Category("教材书籍",10)).id;
        otherCategoryId=categories.saveAndFlush(new Category("生活用品",20)).id;
        seller=login("seller"); buyer=login("buyer"); otherSeller=login("other"); admin=login("admin");
    }
    Long user(String name,String hash,User.Role role){return users.saveAndFlush(new User(name,name+"@example.test",hash,"公开昵称",role)).getId();}
    MockHttpSession login(String name) throws Exception {
        return (MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("username",name,"password","Testing42!"))))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }
    Product product(Long ownerId,String title,String description){
        Product p=new Product();p.sellerId=ownerId;p.categoryId=categoryId;p.title=title;p.description=description;
        p.price=new BigDecimal("25.00");p.condition=Product.Condition.GOOD;p.location="校内";p.status=Product.Status.ON_SALE;
        return products.saveAndFlush(p);
    }
    JsonNode data(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");
    }
    ResultActions classify(MockHttpSession session,String title,String description) throws Exception {
        return mvc.perform(post("/api/ai/classify").session(session).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("title",title,"description",description))));
    }
    ResultActions describe(MockHttpSession session,String mode,String title,String description) throws Exception {
        return describe(session,mode,title,description,false);
    }
    ResultActions describe(MockHttpSession session,String mode,String title,String description,boolean refresh) throws Exception {
        var body=new LinkedHashMap<String,Object>();
        body.put("mode",mode);body.put("title",title);body.put("condition","GOOD");body.put("price",new BigDecimal("25.00"));
        body.put("originalPrice",new BigDecimal("99.00"));body.put("location","校内第二食堂");body.put("description",description);
        if(refresh)body.put("refresh",true);
        return mvc.perform(post("/api/ai/describe").session(session).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(body)));
    }
    ResultActions risk(MockHttpSession session,String title,String description) throws Exception {
        return risk(session,title,description,null);
    }
    ResultActions risk(MockHttpSession session,String title,String description,Long productId) throws Exception {
        var body=new LinkedHashMap<String,Object>();
        body.put("title",title);body.put("description",description);
        if(productId!=null)body.put("productId",productId);
        return mvc.perform(post("/api/ai/risk-check").session(session).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(body)));
    }
    long logCount(String where){return jdbc.queryForObject("select count(*) from ai_call_logs where "+where,Long.class);}

    @Test void statusOnlyExposesProviderAndModel() throws Exception {
        var response=mvc.perform(get("/api/ai/status").session(seller)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.provider").value("mock"))
                .andExpect(jsonPath("$.data.model").value("deepseek-chat")).andReturn().getResponse();
        assertFalse(response.getContentAsString().contains("test-secret"),"密钥绝不能出现在响应中");
        mvc.perform(get("/api/ai/status")).andExpect(status().isUnauthorized());
    }

    @Test void classifyTrustsServerCategoryListAndRejectsUnknownIds() throws Exception {
        Category disabled=categories.saveAndFlush(new Category("停用分类",30));disabled.enabled=false;categories.saveAndFlush(disabled);
        llm.enqueueJson("{\"categoryId\":"+categoryId+",\"categoryName\":\"模型编造的名称\",\"reason\":\"教材类\",\"alternatives\":["
                +"{\"categoryId\":"+otherCategoryId+",\"categoryName\":\"生活用品\",\"reason\":\"备选\"},"
                +"{\"categoryId\":"+disabled.id+",\"categoryName\":\"停用分类\",\"reason\":\"停用\"},"
                +"{\"categoryId\":999999,\"reason\":\"不存在\"}]}");
        JsonNode result=data(classify(seller,"高数教材","第七版，有少量笔记").andExpect(status().isOk()));
        assertEquals(categoryId,result.get("categoryId").asLong());
        assertEquals("教材书籍",result.get("categoryName").asText(),"分类名必须以服务端为准");
        assertEquals(1,result.get("alternatives").size(),"停用与不存在的备选必须被过滤");
        assertEquals(otherCategoryId,result.get("alternatives").get(0).get("categoryId").asLong());
        assertEquals(64,result.get("contentHash").asText().length());
        assertFalse(result.get("callId").isNull());
        assertEquals(1,logCount("call_type='CLASSIFY' and status='SUCCESS'"));

        llm.enqueueJson("{\"categoryId\":"+disabled.id+",\"categoryName\":\"停用分类\",\"reason\":\"猜的\"}");
        JsonNode unknown=data(classify(seller,"第二件","停用分类之外").andExpect(status().isOk()));
        assertTrue(unknown.get("categoryId").isNull(),"集合外 ID 必须降级为空");
        assertTrue(unknown.get("categoryName").isNull());
        assertTrue(unknown.get("reason").asText().contains("不在可选范围"));

        llm.enqueueJson("{\"categoryId\":424242,\"reason\":\"乱猜\"}");
        assertTrue(data(classify(seller,"第三件","不存在的分类").andExpect(status().isOk())).get("categoryId").isNull());
    }

    @Test void classifyReusesResultForNormalizedContentWithin30Seconds() throws Exception {        llm.enqueueJson("{\"categoryId\":"+categoryId+",\"categoryName\":\"教材书籍\",\"reason\":\"教材\"}");
        JsonNode first=data(classify(seller,"  线性代数  ","全新\n\n未拆封").andExpect(status().isOk()));
        JsonNode second=data(classify(seller,"线性代数","全新 未拆封").andExpect(status().isOk()));
        assertEquals(first.get("contentHash").asText(),second.get("contentHash").asText());
        assertEquals(first.get("callId").asLong(),second.get("callId").asLong(),"30 秒内同内容应复用结果");
        assertEquals(1,llm.requests().size(),"缓存命中不应再次调用模型");
    }

    @Test void classifyCacheDoesNotResurrectDisabledCategory() throws Exception {
        llm.enqueueJson("{\"categoryId\":"+categoryId+",\"categoryName\":\"教材书籍\",\"reason\":\"教材\"}");
        JsonNode first=data(classify(seller,"高数教材","第七版").andExpect(status().isOk()));
        assertEquals(categoryId,first.get("categoryId").asLong());

        Category target=categories.findById(categoryId).orElseThrow();
        target.enabled=false; categories.saveAndFlush(target);

        llm.enqueueJson("{\"categoryId\":"+otherCategoryId+",\"categoryName\":\"生活用品\",\"reason\":\"文具\"}");
        JsonNode second=data(classify(seller,"高数教材","第七版").andExpect(status().isOk()));
        assertEquals(otherCategoryId,second.get("categoryId").asLong(),"停用分类不能从缓存复活");
        assertEquals(2,llm.requests().size(),"命中缓存前必须按当前启用分类重新校验");
    }

    @Test void describeGeneratesAndRequiresTextForPolish() throws Exception {
        llm.enqueueJson("{\"description\":\"九成新高数教材，仅前两章有铅笔笔记。\",\"notes\":\"已核实成色描述\"}");
        JsonNode result=data(describe(seller,"GENERATE","高数教材","").andExpect(status().isOk()));
        assertEquals("九成新高数教材，仅前两章有铅笔笔记。",result.get("description").asText());
        assertEquals("已核实成色描述",result.get("notes").asText());
        assertFalse(result.get("callId").isNull());
        String prompt=llm.lastUserPrompt();
        assertTrue(prompt.contains("¥25.00"),"提示词应包含格式化价格");
        assertTrue(prompt.contains("¥99.00"));
        assertTrue(prompt.contains("轻微使用痕迹"));
        assertTrue(prompt.contains("校内第二食堂"));

        mvc.perform(post("/api/ai/describe").session(seller).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("mode","POLISH","title","标题","condition","GOOD","price",new BigDecimal("1.00")))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.message").value("润色模式需要先填写现有描述"));
    }

    @Test void describeTruncatesOversizedInputAndMarksIt() throws Exception {
        llm.enqueueJson("{\"description\":\"生成的描述\",\"notes\":\"\"}");
        describe(seller,"POLISH","超长描述","啊".repeat(5000)).andExpect(status().isOk());
        String prompt=llm.lastUserPrompt();
        assertTrue(prompt.contains("内容过长，已截断"),"超过 max-input-chars 的内容必须标注截断");
        assertTrue(prompt.length()<2600,"截断后提示词不应包含全部原文");
    }

    @Test void describeCacheFollowsPromptInsteadOfRawInput() throws Exception {
        llm.enqueueJson("{\"description\":\"生成结果\",\"notes\":\"\"}");
        JsonNode generated=data(describe(seller,"GENERATE","台灯","").andExpect(status().isOk()));
        JsonNode withDescription=data(describe(seller,"GENERATE","台灯","这段描述不会进入生成提示词").andExpect(status().isOk()));
        assertEquals(generated.get("callId").asLong(),withDescription.get("callId").asLong(),
                "GENERATE 的缓存键不应包含模型看不到的描述");
        assertEquals(1,llm.requests().size());

        String prefix="啊".repeat(2000);
        llm.enqueueJson("{\"description\":\"润色结果\",\"notes\":\"\"}");
        JsonNode first=data(describe(seller,"POLISH","台灯",prefix+"尾部甲").andExpect(status().isOk()));
        JsonNode second=data(describe(seller,"POLISH","台灯",prefix+"尾部乙").andExpect(status().isOk()));
        assertEquals(first.get("callId").asLong(),second.get("callId").asLong(),
                "描述被截断时尾部差异不应产生新的缓存键");
        assertEquals(2,llm.requests().size());
    }

    @Test void describeRefreshBypassesCacheAndRegenerates() throws Exception {
        llm.enqueueJson("{\"description\":\"第一版\",\"notes\":\"\"}");
        JsonNode first=data(describe(seller,"GENERATE","高数教材","").andExpect(status().isOk()));
        JsonNode cached=data(describe(seller,"GENERATE","高数教材","").andExpect(status().isOk()));
        assertEquals(first.get("callId").asLong(),cached.get("callId").asLong());
        assertEquals(1,llm.requests().size());

        llm.enqueueJson("{\"description\":\"第二版\",\"notes\":\"\"}");
        JsonNode refreshed=data(describe(seller,"GENERATE","高数教材","",true).andExpect(status().isOk()));
        assertEquals("第二版",refreshed.get("description").asText(),"重新生成必须真正重新调用模型");
        assertNotEquals(first.get("callId").asLong(),refreshed.get("callId").asLong());
        assertEquals(2,llm.requests().size());
        assertEquals(2,logCount("call_type='DESCRIBE' and status='SUCCESS'"));
    }

    @Test void riskParsesLevelsCapsListsAndAcceptsOwnProduct() throws Exception {
        Product mine=product(sellerId,"校园卡套","九成新");
        llm.enqueueJson("{\"level\":\"HIGH\",\"reasons\":[\"疑似违禁品\",\"含联系方式\",\"夸大宣传\",\"第四条\",\"第五条\"],\"suggestions\":[\"删除联系方式\",\"核实来源\"]}");
        JsonNode high=data(risk(seller,"校园卡套","九成新，加微信",mine.id).andExpect(status().isOk()));
        assertEquals("HIGH",high.get("level").asText());
        assertEquals(3,high.get("reasons").size(),"理由最多保留 3 条");
        assertEquals(2,high.get("suggestions").size());
        assertFalse(high.get("callId").isNull());
        JsonNode logResult=json.readTree(jdbc.queryForObject("select result_json from ai_call_logs where call_type='RISK_CHECK' order by id desc limit 1",String.class));
        assertEquals("HIGH",logResult.get("level").asText());

        llm.enqueueJson("{\"level\":\"LOW\",\"reasons\":[],\"suggestions\":[]}");
        assertEquals("LOW",data(risk(seller,"台灯","正常",null).andExpect(status().isOk())).get("level").asText());
    }

    @Test void riskRejectsForeignOrMissingProduct() throws Exception {
        Product theirs=product(otherSellerId,"别人的商品","描述");
        risk(seller,"别人的商品","描述",theirs.id).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("只能检查自己的商品"));
        risk(seller,"不存在","描述",999999L).andExpect(status().isNotFound());
        assertEquals(0,llm.requests().size(),"校验失败不应调用模型");
    }

    @Test void riskReusesSameCallIdWithinWindow() throws Exception {
        llm.enqueueJson("{\"level\":\"MEDIUM\",\"reasons\":[\"价格异常低\"],\"suggestions\":[\"补充说明\"]}");
        JsonNode first=data(risk(seller,"耳机","全新未拆",null).andExpect(status().isOk()));
        JsonNode second=data(risk(seller,"耳机","全新未拆",null).andExpect(status().isOk()));
        assertEquals(first.get("callId").asLong(),second.get("callId").asLong());
        assertEquals(1,llm.requests().size());
    }

    @Test void riskReuseAfterManualCheckStillBindsReviewLogToProduct() throws Exception {
        llm.enqueueJson("{\"level\":\"HIGH\",\"reasons\":[\"含联系方式\"],\"suggestions\":[\"删除\"]}");
        // 发布前先在表单里手动预检，此时还没有商品 ID。
        JsonNode manual=data(risk(seller,"校园卡套","九成新，加微信").andExpect(status().isOk()));
        // 保存并上架时先落草稿，再带 productId 复核；30 秒内同内容只能复用结论，不能复用日志关联。
        Product draft=product(sellerId,"校园卡套","九成新，加微信");
        JsonNode review=data(risk(seller,"校园卡套","九成新，加微信",draft.id).andExpect(status().isOk()));
        assertEquals("HIGH",review.get("level").asText());
        assertEquals(1,llm.requests().size(),"同内容复用不应再次调用模型");
        assertNotEquals(manual.get("callId").asLong(),review.get("callId").asLong(),"复核必须留下绑定商品的独立记录");
        assertEquals(1,logCount("call_type='RISK_CHECK' and status='SUCCESS' and product_id is not null"));
        mvc.perform(get("/api/admin/ai/risks").session(admin).param("level","HIGH"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].productId").value(draft.id))
                .andExpect(jsonPath("$.data.records[0].reasons[0]").value("含联系方式"));

        // 同一商品再次检测走商品维度缓存，不再新增日志。
        JsonNode again=data(risk(seller,"校园卡套","九成新，加微信",draft.id).andExpect(status().isOk()));
        assertEquals(review.get("callId").asLong(),again.get("callId").asLong());
        assertEquals(1,llm.requests().size());
        assertEquals(2,logCount("call_type='RISK_CHECK' and status='SUCCESS'"));
    }

    @Test void riskDoesNotShareReviewLogAcrossProductsWithSameContent() throws Exception {
        Product firstProduct=product(sellerId,"同款耳机","全新未拆封");
        Product secondProduct=product(sellerId,"同款耳机","全新未拆封");
        llm.enqueueJson("{\"level\":\"MEDIUM\",\"reasons\":[\"价格异常低\"],\"suggestions\":[\"补充说明\"]}");
        JsonNode first=data(risk(seller,"同款耳机","全新未拆封",firstProduct.id).andExpect(status().isOk()));
        JsonNode second=data(risk(seller,"同款耳机","全新未拆封",secondProduct.id).andExpect(status().isOk()));
        assertEquals(1,llm.requests().size(),"同内容复用不应再次调用模型");
        assertNotEquals(first.get("callId").asLong(),second.get("callId").asLong());
        assertEquals(2,logCount("call_type='RISK_CHECK' and status='SUCCESS' and product_id is not null"));

        mvc.perform(get("/api/admin/ai/risks").session(admin).param("level","MEDIUM"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records[0].productId").value(secondProduct.id))
                .andExpect(jsonPath("$.data.records[1].productId").value(firstProduct.id));

        // 再查第一件商品时按商品维度命中它自己的记录，不会反复克隆日志。
        JsonNode again=data(risk(seller,"同款耳机","全新未拆封",firstProduct.id).andExpect(status().isOk()));
        assertEquals(first.get("callId").asLong(),again.get("callId").asLong());
        assertEquals(2,logCount("call_type='RISK_CHECK' and status='SUCCESS'"));
    }

    @Test void mapsUpstreamFailuresToStableCodesAndLogs() throws Exception {
        llm.enqueueFailure(new LlmException(LlmException.Kind.TIMEOUT,"timeout"));
        risk(seller,"超时用例","内容").andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.message").value("AI 服务响应超时，请稍后重试"));
        assertEquals(1,logCount("status='FAILED' and error_code='AI_TIMEOUT'"));

        llm.enqueueFailure(new LlmException(LlmException.Kind.RATE_LIMITED,"busy",42,null));
        risk(seller,"限流用例","内容").andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After","42"))
                .andExpect(jsonPath("$.message").value("AI 服务繁忙，请稍后再试"));
        assertEquals(1,logCount("error_code='AI_RATE_LIMITED'"));

        llm.enqueueFailure(new LlmException(LlmException.Kind.CONFIG_INVALID,"bad key"));
        risk(seller,"配置用例","内容").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("AI 服务配置无效，请联系管理员"));

        llm.enqueueFailure(new LlmException(LlmException.Kind.UNAVAILABLE,"down"));
        risk(seller,"不可用例","内容").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("AI 服务暂时不可用，请稍后重试"));
        assertEquals(4,logCount("status='FAILED'"));
    }

    @Test void malformedJsonIsCorrectedOnce() throws Exception {
        llm.enqueueJson("这不是 JSON");
        llm.enqueueJson("{\"level\":\"LOW\",\"reasons\":[],\"suggestions\":[]}");
        data(risk(seller,"纠错用例","内容").andExpect(status().isOk()));
        assertEquals(2,llm.requests().size());
        assertEquals(3,llm.requests().get(1).size(),"第二次请求应追加纠错消息");
        assertTrue(llm.requests().get(1).get(2).content().contains("只返回合法 JSON 对象"));
        assertEquals(1,logCount("call_type='RISK_CHECK' and status='SUCCESS'"));
    }

    @Test void malformedJsonTwiceReturns502AndInvalidLog() throws Exception {
        llm.enqueueJson("{\"level\":\"未知\"}");
        llm.enqueueJson("{\"level\":\"CRITICAL\"}");
        risk(seller,"非法等级","内容").andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value("AI 返回内容无法解析，请稍后重试"));
        assertEquals(1,logCount("status='INVALID' and error_code='AI_BAD_RESPONSE'"));
        assertEquals(2,llm.requests().size());
    }

    @Test void validationAndInputLimitsAreEnforced() throws Exception {
        mvc.perform(post("/api/ai/classify").session(seller).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("title","","description","x")))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/ai/classify").session(seller).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("title","x".repeat(101),"description","x")))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/ai/risk-check").session(seller).with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("title","x","description","y","productId",0)))).andExpect(status().isBadRequest());
        assertEquals(0,llm.requests().size());
    }

    @Test void adminLogsRequireAdminAndFilterByTypeAndStatus() throws Exception {
        llm.enqueueJson("{\"categoryId\":"+categoryId+",\"categoryName\":\"教材书籍\",\"reason\":\"教材\"}");
        classify(seller,"日志用例","内容").andExpect(status().isOk());
        mvc.perform(get("/api/admin/ai/logs").session(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].callType").value("CLASSIFY"))
                .andExpect(jsonPath("$.data.records[0].status").value("SUCCESS"));
        mvc.perform(get("/api/admin/ai/logs").session(admin).param("type","CLASSIFY").param("status","SUCCESS"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get("/api/admin/ai/logs").session(admin).param("type","DESCRIBE"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get("/api/admin/ai/logs").session(seller)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/ai/logs").session(admin).param("status","UNKNOWN")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/ai/logs").session(admin).param("page","0")).andExpect(status().isBadRequest());
    }

    @Test void adminRisksKeepLatestHighPerProductAndFlagStaleContent() throws Exception {
        Product mine=product(sellerId,"风险商品","疑似内容");
        llm.enqueueJson("{\"level\":\"HIGH\",\"reasons\":[\"含联系方式\"],\"suggestions\":[\"删除\"]}");
        risk(seller,"风险商品","疑似内容",mine.id).andExpect(status().isOk());
        mvc.perform(get("/api/admin/ai/risks").session(admin).param("level","HIGH").param("stale","false"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].productId").value(mine.id))
                .andExpect(jsonPath("$.data.records[0].stale").value(false))
                .andExpect(jsonPath("$.data.records[0].reasons[0]").value("含联系方式"));
        jdbc.update("update products set title=? where id=?","风险商品（已改名）",mine.id);
        mvc.perform(get("/api/admin/ai/risks").session(admin).param("level","HIGH"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.records[0].stale").value(true));
        mvc.perform(get("/api/admin/ai/risks").session(admin).param("level","HIGH").param("stale","false"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get("/api/admin/ai/risks").session(seller)).andExpect(status().isForbidden());
    }

    @Test void adminRiskQueuePaginatesInsteadOfTruncatingAtOneHundred() throws Exception {
        for(int i=0;i<3;i++){
            Product p=product(sellerId,"高风险商品"+i,"疑似内容"+i);
            llm.enqueueJson("{\"level\":\"HIGH\",\"reasons\":[\"原因"+i+"\"],\"suggestions\":[]}");
            risk(seller,"高风险商品"+i,"疑似内容"+i,p.id).andExpect(status().isOk());
        }
        JsonNode firstPage=data(mvc.perform(get("/api/admin/ai/risks").session(admin)
                .param("level","HIGH").param("page","1").param("size","2")).andExpect(status().isOk()));
        assertEquals(3,firstPage.get("total").asInt(),"total 必须是过滤后的完整数量");
        assertEquals(2,firstPage.get("records").size());
        assertEquals(1,firstPage.get("page").asInt());
        assertEquals(2,firstPage.get("size").asInt());

        JsonNode secondPage=data(mvc.perform(get("/api/admin/ai/risks").session(admin)
                .param("level","HIGH").param("page","2").param("size","2")).andExpect(status().isOk()));
        assertEquals(1,secondPage.get("records").size());
        Set<Long> seen=new HashSet<>();
        for(JsonNode page:List.of(firstPage,secondPage)) {
            for(JsonNode record:page.get("records")) seen.add(record.get("productId").asLong());
        }
        assertEquals(3,seen.size(),"分页不应丢失任何商品");
    }

    @Test void unknownLogStatusAndRiskLevelAreRejected() throws Exception {
        mvc.perform(get("/api/admin/ai/risks").session(admin).param("level","CRITICAL"))
                .andExpect(status().isBadRequest());
    }
}
