package com.example.marketplace_backend;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import com.example.marketplace_backend.auth.PlatformUser;
import com.example.marketplace_backend.category.*;
import com.example.marketplace_backend.common.BusinessException;
import com.example.marketplace_backend.product.*;
import com.example.marketplace_backend.trade.*;
import com.example.marketplace_backend.user.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.*;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.mock.web.*;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.*;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "test.database.expected=round3_test",
    "spring.datasource.url=${ROUND3_TEST_DB_URL:jdbc:h2:mem:round3_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}",
    "app.files.directory=./target/trade-test-images",
    "spring.jpa.properties.hibernate.query.fail_on_pagination_over_collection_fetch=true",
    "spring.jpa.properties.hibernate.generate_statistics=true"
})
@AutoConfigureMockMvc @ActiveProfiles("test")
@ContextConfiguration(initializers=IsolatedDatabaseInitializer.class)
class AdminTradeIntegrationTests {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource; @Autowired UserRepository users; @Autowired CategoryRepository categories;
    @Autowired ProductService products; @Autowired TradeService service; @Autowired PasswordEncoder passwords;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;
    @MockitoSpyBean com.example.marketplace_backend.admin.AdminOperationLogRepository auditRepository;
    @MockitoSpyBean TradeStatusHistoryRepository historyRepository;
    MockHttpSession seller,buyer,buyer2,outsider,admin;
    Long sellerId,buyerId,buyer2Id,adminId,categoryId,productId;
    boolean mysql;
    static String engine;
    static ObjectMapper evidenceJson;
    static final List<Map<String,Object>> EVIDENCE=new CopyOnWriteArrayList<>();

    @BeforeEach void setup() throws Exception {
        reset(historyRepository,auditRepository);
        try(var connection=dataSource.getConnection()){
            assertEquals("round3_test",connection.getCatalog().toLowerCase(),"Never clear a business database");
            engine=connection.getMetaData().getDatabaseProductName()+" "+connection.getMetaData().getDatabaseProductVersion();
            mysql=connection.getMetaData().getDatabaseProductName().equals("MySQL");
        }
        if(mysql&&jdbc.queryForObject("select count(*) from information_schema.TABLE_CONSTRAINTS where CONSTRAINT_SCHEMA=DATABASE() and TABLE_NAME='trade_status_history' and CONSTRAINT_NAME='ck_trade_test_fail_other'",Integer.class)>0)
            jdbc.execute("ALTER TABLE trade_status_history DROP CHECK ck_trade_test_fail_other");
        jdbc.update("update users set avatar_file_id=null");jdbc.update("update products set reserved_trade_id=null");
        for(String table:List.of("trade_status_history","trades","favorites","private_messages","private_conversations","product_images","products","uploaded_files","categories","admin_operation_logs","users"))jdbc.update("delete from "+table);
        String hash=passwords.encode("Testing42!");
        sellerId=user("trade_seller",hash,User.Role.USER);buyerId=user("trade_buyer",hash,User.Role.USER);
        buyer2Id=user("trade_buyer2",hash,User.Role.USER);user("trade_outsider",hash,User.Role.USER);adminId=user("trade_admin",hash,User.Role.ADMIN);
        seller=login("trade_seller");buyer=login("trade_buyer");buyer2=login("trade_buyer2");outsider=login("trade_outsider");admin=login("trade_admin");
        categoryId=categories.saveAndFlush(new Category("交易测试分类",1)).id;
        productId=createProduct("原始阅读灯",25);
        evidenceJson=json;
    }
    @AfterEach void clearSecurity(){SecurityContextHolder.clearContext();}
    @AfterAll static void saveEvidence() throws Exception {
        Files.createDirectories(Path.of("target"));
        Files.writeString(Path.of("target/admin-concurrency-evidence.json"),evidenceJson.writeValueAsString(Map.of("engine",engine,"cases",EVIDENCE)));
    }
    Long user(String name,String hash,User.Role role){return users.saveAndFlush(new User(name,name+"@example.test",hash,"交易验收"+name,role)).getId();}
    MockHttpSession login(String name) throws Exception{
        return (MockHttpSession)postJson("/api/auth/login",null,Map.of("username",name,"password","Testing42!"))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }
    ResultActions postJson(String path,MockHttpSession session,Object body) throws Exception{
        var builder=post(path).with(csrf()).contentType("application/json").content(json.writeValueAsString(body));
        if(session!=null)builder.session(session);return mvc.perform(builder);
    }
    JsonNode data(ResultActions actions) throws Exception{return json.readTree(actions.andReturn().getResponse().getContentAsString()).get("data");}
    Long uploadFile() throws Exception{
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(8,8,BufferedImage.TYPE_INT_RGB),"png",bytes);
        return data(mvc.perform(multipart("/api/files").file(new MockMultipartFile("file","fixture.png","image/png",bytes.toByteArray())).session(seller).with(csrf())).andExpect(status().isOk())).get("id").asLong();
    }
    Long createProduct(String title,int price) throws Exception{
        Long file=uploadFile();
        Long id=data(postJson("/api/products",seller,Map.of("title",title,"description","交易快照与并发测试","categoryId",categoryId,"price",price,"condition","GOOD","location","公共交接点","imageIds",List.of(file))).andExpect(status().isOk())).get("id").asLong();
        mvc.perform(post("/api/products/"+id+"/publish").session(seller).with(csrf())).andExpect(status().isOk());return id;
    }
    String path(Long id,String action){return "/api/trades/"+id+(action==null?"":"/"+action);}
    Long apply(MockHttpSession who,Long product) throws Exception{return data(postJson("/api/products/"+product+"/trades",who,Map.of("buyerNote","希望明天在公共交接点见面" )).andExpect(status().isCreated())).get("id").asLong();}
    ResultActions action(MockHttpSession who,Long id,String action) throws Exception{return postJson(path(id,action),who,Map.of("reason","隔离验收原因"));}
    String productStatus(){return jdbc.queryForObject("select status from products where id=?",String.class,productId);}
    String tradeStatus(Long id){return jdbc.queryForObject("select status from trades where id=?",String.class,id);}
    long historyCount(Long id){return jdbc.queryForObject("select count(*) from trade_status_history where trade_id=?",Long.class,id);}
    Map<String,Object> state(){
        var state=new LinkedHashMap<String,Object>();state.put("product",jdbc.queryForMap("select id,status,reserved_trade_id from products where id=?",productId));
        state.put("trades",jdbc.queryForList("select id,buyer_id,status,reason_code from trades where product_id=? order by id",productId));
        state.put("audit",jdbc.queryForList("select admin_id,action,target_id,reason from admin_operation_logs order by id"));
        state.put("history",jdbc.queryForList("select trade_id,from_status,to_status,actor_id,reason_code from trade_status_history order by id"));return state;
    }
    void record(String name,Object detail){EVIDENCE.add(Map.of("case",name,"engine",engine,"detail",detail,"finalDatabaseState",state()));}
    void authenticate(Long id){
        var principal=new PlatformUser(users.findById(id).orElseThrow());
        var context=SecurityContextHolder.createEmptyContext();context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal,null,principal.getAuthorities()));SecurityContextHolder.setContext(context);
    }
    record Job(Long actor,Callable<Integer> run){}
    record Outcome(int status,long connectionId,boolean transactionActive,boolean autoCommit,int isolation){}
    List<Outcome> race(List<Job> jobs) throws Exception{
        var pool=Executors.newFixedThreadPool(jobs.size());var ready=new CountDownLatch(jobs.size());var start=new CountDownLatch(1);
        try{
            List<Future<Outcome>> futures=new ArrayList<>();
            for(Job job:jobs)futures.add(pool.submit(()->{
                authenticate(job.actor());long[] connectionId={-1};boolean[] tx={false},auto={true};int[] isolation={0};
                try{
                    var template=new TransactionTemplate(transactionManager);template.setTimeout(30);
                    int result=template.execute(transaction->{
                        var connection=DataSourceUtils.getConnection(dataSource);
                        try{
                            assertTrue(DataSourceUtils.isConnectionTransactional(connection,dataSource));
                            auto[0]=connection.getAutoCommit();tx[0]=TransactionSynchronizationManager.isActualTransactionActive();isolation[0]=connection.getTransactionIsolation();
                            try(var statement=connection.createStatement();var row=statement.executeQuery(mysql?"SELECT CONNECTION_ID()":"SELECT SESSION_ID()")){assertTrue(row.next());connectionId[0]=row.getLong(1);}
                            ready.countDown();assertTrue(start.await(10,TimeUnit.SECONDS));return job.run().call();
                        }catch(RuntimeException|Error ex){throw ex;}catch(Exception ex){throw new IllegalStateException(ex);}
                        finally{DataSourceUtils.releaseConnection(connection,dataSource);}
                    });
                    return new Outcome(result,connectionId[0],tx[0],auto[0],isolation[0]);
                }catch(BusinessException ex){return new Outcome(ex.getStatus().value(),connectionId[0],tx[0],auto[0],isolation[0]);}
                finally{SecurityContextHolder.clearContext();}
            }));
            assertTrue(ready.await(15,TimeUnit.SECONDS),"All independent transactions must reach the controlled start");start.countDown();
            List<Outcome> result=new ArrayList<>();for(var future:futures)result.add(future.get(40,TimeUnit.SECONDS));
            assertEquals(jobs.size(),result.stream().map(Outcome::connectionId).distinct().count());
            assertTrue(result.stream().allMatch(r->r.transactionActive()&&!r.autoCommit()));return result;
        }finally{start.countDown();pool.shutdownNow();}
    }
    void oneWinner(List<Outcome> outcomes,int success){assertEquals(1,outcomes.stream().filter(o->o.status()==success).count());assertTrue(outcomes.stream().allMatch(o->o.status()==success||o.status()==409));}

    static class SqlCapture implements AutoCloseable {
        final ch.qos.logback.classic.Logger sql=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger("org.hibernate.SQL");
        final ch.qos.logback.classic.Logger errors=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger("org.hibernate.orm.jdbc.error");
        final ch.qos.logback.classic.Level previous=sql.getLevel();
        final ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> capture=new ch.qos.logback.core.read.ListAppender<>();
        SqlCapture(){capture.start();sql.setLevel(ch.qos.logback.classic.Level.DEBUG);sql.addAppender(capture);errors.addAppender(capture);}
        List<String> statements(){return capture.list.stream().map(e->e.getFormattedMessage().toLowerCase(Locale.ROOT)).toList();}
        void assertDatabaseFaultAfterBusinessWrites(String constraint,String failingInsert){
            var lines=statements();assertTrue(lines.stream().anyMatch(s->s.contains("3819")));assertTrue(lines.stream().anyMatch(s->s.contains(constraint)));
            int lastInsert=-1,productUpdate=-1,tradeUpdate=-1;
            for(int i=0;i<lines.size();i++){
                String s=lines.get(i);if(s.startsWith(failingInsert))lastInsert=i;
                if(s.startsWith("update products"))productUpdate=i;if(s.startsWith("update trades"))tradeUpdate=i;
            }
            assertTrue(lastInsert>productUpdate&&lastInsert>tradeUpdate&&productUpdate>=0&&tradeUpdate>=0,"Business SQL must actually precede the rejected INSERT");
        }
        public void close(){sql.detachAppender(capture);errors.detachAppender(capture);sql.setLevel(previous);capture.stop();}
    }


    ResultActions block(String reason) throws Exception{return postJson("/api/admin/products/"+productId+"/block",admin,Map.of("reason",reason));}
    int audits(){return jdbc.queryForObject("select count(*) from admin_operation_logs where action='BLOCK_PRODUCT' and target_id=?",Integer.class,productId);}
    void assertBlocked(){
        assertEquals("BLOCKED",productStatus());assertNull(jdbc.queryForObject("select reserved_trade_id from products where id=?",Long.class,productId));
        assertEquals(0,jdbc.queryForObject("select count(*) from trades where product_id=? and status in ('PENDING','ACCEPTED')",Integer.class,productId));
        assertEquals(1,audits());
    }
    @Test void onSaleBlockClosesAllPendingAndRecordsReasonActorHistoryAndOneAudit() throws Exception{
        Long a=apply(buyer,productId),b=apply(buyer2,productId);block("  违规内容复核  ").andExpect(status().isOk());assertBlocked();
        for(Long id:List.of(a,b)){
            assertEquals("CANCELLED",tradeStatus(id));assertEquals(2,historyCount(id));
            mvc.perform(get(path(id,null)).session(buyerId.equals(jdbc.queryForObject("select buyer_id from trades where id=?",Long.class,id))?buyer:buyer2))
                .andExpect(jsonPath("$.data.trade.reasonCode").value("PRODUCT_BLOCKED")).andExpect(jsonPath("$.data.trade.reason").value("违规内容复核"))
                .andExpect(jsonPath("$.data.history[1].actorId").value(adminId));
        }
        assertEquals("违规内容复核",jdbc.queryForObject("select reason from admin_operation_logs where target_id=?",String.class,productId));
    }
    @Test void reservedBlockCancelsAcceptedAndKeepsAlreadyClosedOtherApplicationsUntouched() throws Exception{
        Long a=apply(buyer,productId),b=apply(buyer2,productId);action(seller,a,"accept").andExpect(status().isOk());
        var otherBefore=jdbc.queryForMap("select * from trades where id=?",b);block("预订期间发现违规").andExpect(status().isOk());assertBlocked();
        assertEquals("CANCELLED",tradeStatus(a));assertEquals(3,historyCount(a));assertEquals(otherBefore,jdbc.queryForMap("select * from trades where id=?",b));assertEquals(2,historyCount(b));
        record("reserved blocking closes accepted, preserves rejected",Map.of("tradeId",a));
    }
    @Test void reservedBlockAlsoClosesLegacyResidualPendingUnderSameLock() throws Exception{
        Long a=apply(buyer,productId);action(seller,a,"accept").andExpect(status().isOk());
        // Simulate a pre-linkage residual row, using a valid immutable snapshot from an earlier application.
        jdbc.update("insert into trades(product_id,buyer_id,seller_id,product_title,agreed_price,category_name,item_condition,location,product_version,buyer_note,status,reason_code,reason,created_at,updated_at) select product_id,?,seller_id,product_title,agreed_price,category_name,item_condition,location,product_version,'legacy residual','PENDING','APPLIED','历史待处理申请',created_at,updated_at from trades where id=?",buyer2Id,a);
        Long b=jdbc.queryForObject("select id from trades where buyer_id=?",Long.class,buyer2Id);
        jdbc.update("insert into trade_status_history(trade_id,from_status,to_status,actor_id,reason_code,reason,created_at) values(?,NULL,'PENDING',?,'APPLIED','历史待处理申请',CURRENT_TIMESTAMP)",b,buyer2Id);
        block("处理历史残余申请").andExpect(status().isOk());assertBlocked();assertEquals("CANCELLED",tradeStatus(b));assertEquals(2,historyCount(b));
    }
    @Test void blockedProductCannotBeRepublishedEditedDeletedCancelledOrCompleted() throws Exception{
        Long a=apply(buyer,productId);action(seller,a,"accept").andExpect(status().isOk());block("禁止任何恢复路径").andExpect(status().isOk());
        action(buyer,a,"cancel").andExpect(status().isConflict());action(buyer,a,"complete").andExpect(status().isConflict());
        for(String op:List.of("publish","off-shelf"))mvc.perform(post("/api/products/"+productId+"/"+op).session(seller).with(csrf())).andExpect(status().isConflict());
        mvc.perform(delete("/api/products/"+productId).session(seller).with(csrf())).andExpect(status().isConflict());
        var input=Map.of("title","不得恢复","description","违规保护","categoryId",categoryId,"price",25,"condition","GOOD","location","公共交接点","imageIds",List.of(uploadFile()));
        mvc.perform(put("/api/products/"+productId).session(seller).with(csrf()).contentType("application/json").content(json.writeValueAsString(input))).andExpect(status().isConflict());
        assertBlocked();assertEquals(3,historyCount(a));mvc.perform(get("/api/products/"+productId).session(buyer)).andExpect(status().isNotFound());
    }
    @Test void duplicateBlockingIsConflictAndNeverDuplicatesAuditOrHistory() throws Exception{
        Long a=apply(buyer,productId);block("首次处置").andExpect(status().isOk());var before=state();
        block("重复处置").andExpect(status().isConflict());assertEquals(before,state());assertEquals(2,historyCount(a));
    }
    @Test void draftAndOffShelfCanBeBlockedButSoldAndDeletedCannot() throws Exception{
        for(String state:List.of("DRAFT","OFF_SHELF")){
            productId=createProduct("状态规则"+state,20);jdbc.update("update products set status=? where id=?",state,productId);
            block("草稿和普通下架仍有违规处置必要").andExpect(status().isOk());assertBlocked();
        }
        productId=createProduct("已删除不再受理",20);mvc.perform(delete("/api/products/"+productId).session(seller).with(csrf())).andExpect(status().isOk());
        block("不应新增日志").andExpect(status().isNotFound());assertEquals(0,audits());
    }
    @Test void completedTradeSnapshotAndHistoryAreImmutableWhenSoldBlockIsRejected() throws Exception{
        Long a=apply(buyer,productId);action(seller,a,"accept").andExpect(status().isOk());action(buyer,a,"complete").andExpect(status().isOk());
        var before=jdbc.queryForMap("select * from trades where id=?",a);var history=jdbc.queryForList("select * from trade_status_history where trade_id=? order by id",a);
        block("已完成交易不逆转").andExpect(status().isConflict());assertEquals("SOLD",productStatus());assertEquals(before,jdbc.queryForMap("select * from trades where id=?",a));
        assertEquals(history,jdbc.queryForList("select * from trade_status_history where trade_id=? order by id",a));assertEquals(0,audits());
    }
    @Test void allBlockEntryPointsEnforceRoleReasonCsrfAndIdentity() throws Exception{
        for(var who:List.of(seller,buyer,outsider))postJson("/api/admin/products/"+productId+"/block",who,Map.of("reason","越权")).andExpect(status().isForbidden());
        for(String reason:List.of(" ","x".repeat(256)))block(reason).andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/products/"+productId+"/block").session(admin).contentType("application/json").content("{\"reason\":\"无CSRF\"}")).andExpect(status().isForbidden());
        authenticate(buyerId);assertThrows(BusinessException.class,()->products.block(productId,"绕过控制器仍拒绝"));
        authenticate(adminId);assertThrows(BusinessException.class,()->products.block(productId," "));assertEquals("ON_SALE",productStatus());assertEquals(0,audits());
    }
    @Test void sellerOffShelfClosesPendingAndRelistDoesNotResurrectOldRequests() throws Exception{
        Long a=apply(buyer,productId),b=apply(buyer2,productId);
        mvc.perform(post("/api/products/"+productId+"/off-shelf").session(seller).with(csrf())).andExpect(status().isOk());
        for(Long id:List.of(a,b)){assertEquals("CANCELLED",tradeStatus(id));assertEquals(2,historyCount(id));assertEquals("CANCELLED_BY_SELLER",jdbc.queryForObject("select reason_code from trades where id=?",String.class,id));}
        mvc.perform(post("/api/products/"+productId+"/publish").session(seller).with(csrf())).andExpect(status().isOk());
        action(seller,a,"accept").andExpect(status().isConflict());Long next=apply(buyer,productId);assertNotEquals(a,next);assertEquals("PENDING",tradeStatus(next));assertEquals(0,audits());
    }
    @Test void sellerDeletionClosesPendingPreservesSnapshotAndPrivateHistoricalAccess() throws Exception{
        Long a=apply(buyer,productId);mvc.perform(delete("/api/products/"+productId).session(seller).with(csrf())).andExpect(status().isOk());
        assertEquals("CANCELLED",tradeStatus(a));assertEquals(2,historyCount(a));
        mvc.perform(get(path(a,null)).session(buyer)).andExpect(status().isOk()).andExpect(jsonPath("$.data.trade.product.title").value("原始阅读灯")).andExpect(jsonPath("$.data.trade.productDeleted").value(true));
        mvc.perform(get("/api/admin/trades/"+a).session(admin)).andExpect(status().isOk()).andExpect(jsonPath("$.data.history.length()").value(2));
        mvc.perform(get(path(a,null)).session(outsider)).andExpect(status().isNotFound());
    }
    @Test void adminReadsAreProtectedReadOnlyAndDoNotGrantPrivateMessageAccess() throws Exception{
        Long a=apply(buyer,productId);
        for(String endpoint:List.of("/api/admin/trades","/api/admin/trades/"+a,"/api/admin/overview")){
            mvc.perform(get(endpoint)).andExpect(status().isUnauthorized());
            for(var who:List.of(seller,buyer,outsider))mvc.perform(get(endpoint).session(who)).andExpect(status().isForbidden());
            mvc.perform(get(endpoint).session(admin)).andExpect(status().isOk());
        }
        postJson("/api/admin/trades/"+a+"/complete",admin,Map.of()).andExpect(status().isNotFound());
        action(admin,a,"complete").andExpect(status().isNotFound());action(admin,a,"conversation").andExpect(status().isNotFound());
        authenticate(buyerId);assertThrows(BusinessException.class,()->service.adminList(null,null,null,null,null,"",1,20));assertThrows(BusinessException.class,()->service.adminDetail(a));
    }
    @Test void adminFiltersPaginateStableAndReturnOnlyNecessaryPeersAndHistoricalSnapshot() throws Exception{
        Long a=apply(buyer,productId),b=apply(buyer2,productId);action(seller,a,"reject").andExpect(status().isOk());
        mvc.perform(get("/api/admin/trades").session(admin).param("size","1")).andExpect(jsonPath("$.data.total").value(2)).andExpect(jsonPath("$.data.records[0].id").value(b));
        mvc.perform(get("/api/admin/trades").session(admin).param("size","1").param("page","2")).andExpect(jsonPath("$.data.records[0].id").value(a));
        mvc.perform(get("/api/admin/trades").session(admin).param("status","REJECTED").param("tradeId",a.toString()).param("productId",productId.toString()).param("buyerId",buyerId.toString()).param("sellerId",sellerId.toString()).param("keyword","阅读灯"))
            .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.records[0].buyer.email").doesNotExist()).andExpect(jsonPath("$.data.records[0].buyer.contact").doesNotExist()).andExpect(jsonPath("$.data.records[0].buyer.passwordHash").doesNotExist());
        mvc.perform(get("/api/admin/trades").session(admin).param("keyword","%_!")).andExpect(jsonPath("$.data.total").value(0));
        jdbc.update("update products set title='新标题',price=99 where id=?",productId);
        mvc.perform(get("/api/admin/trades/"+a).session(admin)).andExpect(jsonPath("$.data.trade.product.title").value("原始阅读灯")).andExpect(jsonPath("$.data.trade.product.price").value(25))
            .andExpect(jsonPath("$.data.history.length()").value(2)).andExpect(jsonPath("$.data.trade.actions.cancel").value(false));
    }
    @Test void adminQueryParametersValidateStateIdsBoundsAndKeyword() throws Exception{
        for(String param:List.of("tradeId","productId","buyerId","sellerId"))mvc.perform(get("/api/admin/trades").session(admin).param(param,"0")).andExpect(status().isBadRequest());
        for(var entry:Map.of("page","0","size","101","status","CLOSED","keyword","x".repeat(101)).entrySet())mvc.perform(get("/api/admin/trades").session(admin).param(entry.getKey(),entry.getValue())).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/trades/0").session(admin)).andExpect(status().isBadRequest());mvc.perform(get("/api/admin/trades/999999999").session(admin)).andExpect(status().isNotFound());
    }
    @Test void overviewCountsIncludeDisabledUsersAndSoftDeletedProductsButOnlyCompletedTrades() throws Exception{
        Long a=apply(buyer,productId);action(seller,a,"accept").andExpect(status().isOk());action(buyer,a,"complete").andExpect(status().isOk());
        Long p2=createProduct("取消不计成交",20),b=apply(buyer,p2);action(buyer,b,"cancel").andExpect(status().isOk());
        mvc.perform(delete("/api/products/"+p2).session(seller).with(csrf())).andExpect(status().isOk());jdbc.update("update users set enabled=0 where id=?",buyer2Id);
        mvc.perform(get("/api/admin/overview").session(admin)).andExpect(status().isOk()).andExpect(jsonPath("$.data.userCount").value(5)).andExpect(jsonPath("$.data.productCount").value(2)).andExpect(jsonPath("$.data.completedTradeCount").value(1));
    }
    @Test void adminListBatchesProductsAndUsersWithoutNPlusOneOrCollectionPagination() throws Exception{
        for(int i=0;i<5;i++)apply(buyer,createProduct("后台批量查询"+i,10+i));
        authenticate(adminId);var stats=entityManagerFactory.unwrap(org.hibernate.SessionFactory.class).getStatistics();stats.clear();
        var result=service.adminList(null,null,null,null,null,"",1,20);long statements=stats.getPrepareStatementCount();
        assertEquals(5,result.records().size());assertTrue(statements<=5,"Expected bounded SQL count, actual="+statements);
        record("admin list bounded SQL for five distinct products",Map.of("records",5,"preparedStatements",statements));
    }
    @Test void auditFailureAfterClosureFlushRollsBackProductTradesAndHistory() throws Exception{
        Long a=apply(buyer,productId);action(seller,a,"accept").andExpect(status().isOk());
        doAnswer(inv->{assertEquals("BLOCKED",productStatus());assertEquals("CANCELLED",tradeStatus(a));assertEquals(3,historyCount(a));throw new IllegalStateException("controlled audit failure after business flush");}).when(auditRepository).save(any());
        block("日志失败必须全部回滚").andExpect(status().isInternalServerError());assertEquals("RESERVED",productStatus());assertEquals("ACCEPTED",tradeStatus(a));assertEquals(2,historyCount(a));assertEquals(0,audits());
        record("audit failure full rollback",Map.of("status",500));
    }
    @Test void blockVersusAcceptUsesOneProductLockAndProducesLegalSerialOutcome() throws Exception{
        Long a=apply(buyer,productId),b=apply(buyer2,productId);
        var outcomes=race(List.of(new Job(adminId,()->{products.block(productId,"并发接受违规复核");return 200;}),new Job(sellerId,()->{service.accept(a);return 200;})));
        assertEquals(200,outcomes.get(0).status());assertTrue(Set.of(200,409).contains(outcomes.get(1).status()));assertBlocked();assertEquals("CANCELLED",tradeStatus(a));
        boolean acceptFirst=outcomes.get(1).status()==200;assertEquals(acceptFirst?3:2,historyCount(a));assertEquals(acceptFirst?"REJECTED":"CANCELLED",tradeStatus(b));assertEquals(2,historyCount(b));record("block versus accept",outcomes);
    }
    @Test void blockVersusApplyAllowsOnlyCreatedThenClosedOrRejectedBeforeCreation() throws Exception{
        var outcomes=race(List.of(new Job(adminId,()->{products.block(productId,"并发申请复核");return 200;}),new Job(buyerId,()->{service.apply(productId,"并发申请");return 201;})));
        assertEquals(200,outcomes.get(0).status());assertBlocked();int applied=outcomes.get(1).status();assertTrue(Set.of(201,409).contains(applied));
        assertEquals(applied==201?1:0,jdbc.queryForObject("select count(*) from trades where product_id=?",Integer.class,productId));assertEquals(applied==201?2:0,jdbc.queryForObject("select count(*) from trade_status_history",Integer.class));record("block versus apply",outcomes);
    }
    @Test void blockVersusCancelNeverRestoresBlockedAndReasonMatchesWinningSerialOrder() throws Exception{
        Long a=apply(buyer,productId);action(seller,a,"accept").andExpect(status().isOk());
        var outcomes=race(List.of(new Job(adminId,()->{products.block(productId,"并发取消复核");return 200;}),new Job(buyerId,()->{service.cancel(a,"先取消");return 200;})));
        assertEquals(200,outcomes.get(0).status());assertTrue(Set.of(200,409).contains(outcomes.get(1).status()));assertBlocked();assertEquals(3,historyCount(a));
        assertEquals(outcomes.get(1).status()==200?"CANCELLED_BY_BUYER":"PRODUCT_BLOCKED",jdbc.queryForObject("select reason_code from trades where id=?",String.class,a));record("block versus cancellation",outcomes);
    }
    @Test void blockVersusCompleteMayLegallyEndSoldWithoutAnAuditIfCompletionWins() throws Exception{
        Long a=apply(buyer,productId);action(seller,a,"accept").andExpect(status().isOk());
        var outcomes=race(List.of(new Job(adminId,()->{products.block(productId,"并发完成复核");return 200;}),new Job(buyerId,()->{service.complete(a);return 200;})));oneWinner(outcomes,200);
        if(outcomes.get(0).status()==200){assertBlocked();assertEquals("CANCELLED",tradeStatus(a));}else{assertEquals("SOLD",productStatus());assertEquals("COMPLETED",tradeStatus(a));assertEquals(0,audits());}
        assertEquals(3,historyCount(a));record("block versus completion: either legal serial outcome",outcomes);
    }
    @Test void blockVersusRelistCannotLoseTheBlockedProtection() throws Exception{
        mvc.perform(post("/api/products/"+productId+"/off-shelf").session(seller).with(csrf())).andExpect(status().isOk());
        var outcomes=race(List.of(new Job(adminId,()->{products.block(productId,"并发重新上架复核");return 200;}),new Job(sellerId,()->{products.action(productId,"publish");return 200;})));
        assertEquals(200,outcomes.get(0).status());assertTrue(Set.of(200,409).contains(outcomes.get(1).status()));assertBlocked();record("block versus seller relist",outcomes);
    }
    @Test void blockVersusOrdinaryOffShelfClosesAllPendingInEitherOrder() throws Exception{
        Long a=apply(buyer,productId);
        var outcomes=race(List.of(new Job(adminId,()->{products.block(productId,"并发普通下架复核");return 200;}),new Job(sellerId,()->{products.action(productId,"off-shelf");return 200;})));
        assertEquals(200,outcomes.get(0).status());assertTrue(Set.of(200,409).contains(outcomes.get(1).status()));assertBlocked();assertEquals("CANCELLED",tradeStatus(a));assertEquals(2,historyCount(a));record("block versus ordinary off shelf",outcomes);
    }
    @Test void blockVersusDeleteAllowsDeletedFirstOrBlockedFirstWithoutPartialHistory() throws Exception{
        Long a=apply(buyer,productId);
        var outcomes=race(List.of(new Job(adminId,()->{products.block(productId,"并发删除复核");return 200;}),new Job(sellerId,()->{products.action(productId,"delete");return 200;})));
        if(outcomes.get(0).status()==200){assertEquals(409,outcomes.get(1).status());assertBlocked();}
        else{assertEquals(404,outcomes.get(0).status());assertEquals(200,outcomes.get(1).status());assertEquals(1,jdbc.queryForObject("select deleted from products where id=?",Integer.class,productId));assertEquals(0,audits());}
        assertEquals("CANCELLED",tradeStatus(a));assertEquals(2,historyCount(a));record("block versus seller deletion",outcomes);
    }
    @Test void concurrentDuplicateBlockCreatesOnlyOneAuditAndOneClosure() throws Exception{
        Long a=apply(buyer,productId);
        var outcomes=race(List.of(new Job(adminId,()->{products.block(productId,"首次");return 200;}),new Job(adminId,()->{products.block(productId,"重复");return 200;})));oneWinner(outcomes,200);
        assertBlocked();assertEquals(2,historyCount(a));record("concurrent duplicate block",outcomes);
    }
    @Test void blockVersusSellerEditPreservesOriginalSnapshotAndClosesPending() throws Exception{
        Long a=apply(buyer,productId);Long file=jdbc.queryForObject("select file_id from product_images where product_id=?",Long.class,productId);
        var input=new ProductService.Input("修改后的标题","并发编辑",categoryId,new java.math.BigDecimal("35.00"),null,Product.Condition.GOOD,"公共交接点",List.of(file));
        var outcomes=race(List.of(new Job(adminId,()->{products.block(productId,"并发编辑复核");return 200;}),new Job(sellerId,()->{products.edit(productId,input);return 200;})));
        assertEquals(200,outcomes.get(0).status());assertTrue(Set.of(200,409).contains(outcomes.get(1).status()));assertBlocked();assertEquals(2,historyCount(a));assertEquals("原始阅读灯",jdbc.queryForObject("select product_title from trades where id=?",String.class,a));record("block versus seller edit",outcomes);
    }
    @Test @EnabledIfEnvironmentVariable(named="TEST_DB_DRIVER",matches="com.mysql.cj.jdbc.Driver")
    void realMysqlHistoryFailureRollsBackAnAlreadyFlushedClosureAndBlockedProduct() throws Exception{
        Long a=apply(buyer,productId),b=apply(buyer2,productId);
        jdbc.execute("ALTER TABLE trade_status_history ADD CONSTRAINT ck_admin_test_history CHECK(reason_code<>'PRODUCT_BLOCKED' OR trade_id<>"+b+")");
        try(SqlCapture capture=new SqlCapture()){
            block("第二条真实历史写入失败").andExpect(status().isConflict());assertEquals("ON_SALE",productStatus());assertEquals("PENDING",tradeStatus(a));assertEquals("PENDING",tradeStatus(b));assertEquals(1,historyCount(a));assertEquals(1,historyCount(b));assertEquals(0,audits());
            capture.assertDatabaseFaultAfterBusinessWrites("ck_admin_test_history","insert into trade_status_history");
            assertEquals(2,capture.statements().stream().filter(s->s.startsWith("insert into trade_status_history")).count());
            record("real MySQL history CHECK rollback after first closure",Map.of("constraint","ck_admin_test_history","response",409,"executedSql",capture.statements()));
        }finally{jdbc.execute("ALTER TABLE trade_status_history DROP CHECK ck_admin_test_history");}
        block("故障撤除后重试").andExpect(status().isOk());assertBlocked();
    }
    @Test @EnabledIfEnvironmentVariable(named="TEST_DB_DRIVER",matches="com.mysql.cj.jdbc.Driver")
    void realMysqlAuditFailureRollsBackFlushedReservationClosureAndHistory() throws Exception{
        Long a=apply(buyer,productId);action(seller,a,"accept").andExpect(status().isOk());
        jdbc.execute("ALTER TABLE admin_operation_logs ADD CONSTRAINT ck_admin_test_audit CHECK(action<>'BLOCK_PRODUCT')");
        try(SqlCapture capture=new SqlCapture()){
            block("真实管理日志数据库故障").andExpect(status().isConflict());assertEquals("RESERVED",productStatus());assertEquals("ACCEPTED",tradeStatus(a));assertEquals(2,historyCount(a));assertEquals(a,jdbc.queryForObject("select reserved_trade_id from products where id=?",Long.class,productId));assertEquals(0,audits());
            capture.assertDatabaseFaultAfterBusinessWrites("ck_admin_test_audit","insert into admin_operation_logs");
            record("real MySQL audit CHECK rollback after accepted closure",Map.of("constraint","ck_admin_test_audit","response",409,"executedSql",capture.statements()));
        }finally{jdbc.execute("ALTER TABLE admin_operation_logs DROP CHECK ck_admin_test_audit");}
        block("日志故障撤除后重试").andExpect(status().isOk());assertBlocked();
    }
}
