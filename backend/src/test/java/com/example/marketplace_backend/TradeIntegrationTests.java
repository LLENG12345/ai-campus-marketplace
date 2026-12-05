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
    "spring.jpa.properties.hibernate.query.fail_on_pagination_over_collection_fetch=true"
})
@AutoConfigureMockMvc @ActiveProfiles("test")
@ContextConfiguration(initializers=IsolatedDatabaseInitializer.class)
class TradeIntegrationTests {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource; @Autowired UserRepository users; @Autowired CategoryRepository categories;
    @Autowired ProductService products; @Autowired TradeService service; @Autowired PasswordEncoder passwords;
    @Autowired PlatformTransactionManager transactionManager;
    @MockitoSpyBean TradeStatusHistoryRepository historyRepository;
    MockHttpSession seller,buyer,buyer2,outsider,admin;
    Long sellerId,buyerId,buyer2Id,adminId,categoryId,productId;
    boolean mysql;
    static String engine;
    static ObjectMapper evidenceJson;
    static final List<Map<String,Object>> EVIDENCE=new CopyOnWriteArrayList<>();

    @BeforeEach void setup() throws Exception {
        reset(historyRepository);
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
        Files.writeString(Path.of("target/trade-concurrency-evidence.json"),evidenceJson.writeValueAsString(Map.of("engine",engine,"cases",EVIDENCE)));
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

    @Test void normalApplicationAcceptCompleteCreatesJointHistory() throws Exception{
        Long id=apply(buyer,productId);assertEquals("ON_SALE",productStatus());
        action(seller,id,"accept").andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ACCEPTED"));
        assertEquals("RESERVED",productStatus());assertEquals(id,jdbc.queryForObject("select reserved_trade_id from products where id=?",Long.class,productId));
        action(buyer,id,"complete").andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("COMPLETED"));
        assertEquals("SOLD",productStatus());assertNull(jdbc.queryForObject("select reserved_trade_id from products where id=?",Long.class,productId));
        mvc.perform(get(path(id,null)).session(buyer)).andExpect(status().isOk()).andExpect(jsonPath("$.data.history.length()").value(3))
                .andExpect(jsonPath("$.data.history[0].fromStatus").isEmpty()).andExpect(jsonPath("$.data.history[2].toStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.data.trade.acceptedAt").isNotEmpty()).andExpect(jsonPath("$.data.trade.completedAt").isNotEmpty());
        record("normal lifecycle",Map.of("tradeId",id));
    }
    @Test void rejectsSelfPurchaseUnavailableProductsAndDisabledSeller() throws Exception{
        postJson("/api/products/"+productId+"/trades",seller,Map.of()).andExpect(status().isBadRequest());
        for(String state:List.of("DRAFT","OFF_SHELF","RESERVED","SOLD","BLOCKED")){
            jdbc.update("update products set status=? where id=?",state,productId);
            postJson("/api/products/"+productId+"/trades",buyer,Map.of()).andExpect(status().isConflict());
        }
        jdbc.update("update products set status='ON_SALE',deleted=1 where id=?",productId);
        postJson("/api/products/"+productId+"/trades",buyer,Map.of()).andExpect(status().isConflict());
        jdbc.update("update products set deleted=0 where id=?",productId);jdbc.update("update users set enabled=0 where id=?",sellerId);
        postJson("/api/products/"+productId+"/trades",buyer,Map.of()).andExpect(status().isConflict());
        postJson("/api/products/"+Long.MAX_VALUE+"/trades",buyer,Map.of()).andExpect(status().isNotFound());
        assertEquals(0,jdbc.queryForObject("select count(*) from trades",Integer.class));
    }
    @Test void duplicateApplicationConflictsUntilPreviousApplicationTerminates() throws Exception{
        Long id=apply(buyer,productId);
        postJson("/api/products/"+productId+"/trades",buyer,Map.of()).andExpect(status().isConflict());
        action(buyer,id,"cancel").andExpect(status().isOk());Long next=apply(buyer,productId);assertNotEquals(id,next);
        action(seller,next,"accept").andExpect(status().isOk());
        postJson("/api/products/"+productId+"/trades",buyer,Map.of()).andExpect(status().isConflict());
    }
    @Test void closingOtherPendingApplicationsIsPermanentAfterReservationCancellation() throws Exception{
        Long first=apply(buyer,productId),second=apply(buyer2,productId);
        action(seller,first,"accept").andExpect(status().isOk());assertEquals("REJECTED",tradeStatus(second));
        assertEquals("OTHER_APPLICATION_ACCEPTED",jdbc.queryForObject("select reason_code from trades where id=?",String.class,second));assertEquals(2,historyCount(second));
        action(buyer,first,"cancel").andExpect(status().isOk());assertEquals("ON_SALE",productStatus());
        assertEquals("REJECTED",tradeStatus(second));action(seller,second,"accept").andExpect(status().isConflict());
        Long next=apply(buyer2,productId);action(seller,next,"accept").andExpect(status().isOk());
    }
    @Test void onlyPartiesReadTradesAndRoleSpecificActionsAreEnforced() throws Exception{
        Long id=apply(buyer,productId);
        for(var session:List.of(outsider,admin,buyer2)){
            mvc.perform(get(path(id,null)).session(session)).andExpect(status().isNotFound());
            for(String action:List.of("accept","reject","cancel","complete","conversation"))action(session,id,action).andExpect(status().isNotFound());
        }
        action(buyer,id,"accept").andExpect(status().isForbidden());action(buyer,id,"reject").andExpect(status().isForbidden());
        action(seller,id,"cancel").andExpect(status().isForbidden());action(seller,id,"complete").andExpect(status().isForbidden());
        action(seller,id,"accept").andExpect(status().isOk());action(seller,id,"complete").andExpect(status().isForbidden());
        mvc.perform(get(path(id,null)).session(seller)).andExpect(status().isOk());
    }
    @Test void terminalTransitionsAndDuplicateActionsUniformlyConflict() throws Exception{
        Long id=apply(buyer,productId);action(buyer,id,"complete").andExpect(status().isConflict());
        action(seller,id,"accept").andExpect(status().isOk());action(seller,id,"accept").andExpect(status().isConflict());
        action(seller,id,"reject").andExpect(status().isConflict());action(buyer,id,"complete").andExpect(status().isOk());
        action(buyer,id,"complete").andExpect(status().isConflict());action(buyer,id,"cancel").andExpect(status().isConflict());
        assertEquals(3,historyCount(id));
    }
    @Test void sellerOffShelfClosesPendingSoLaterRejectAndCancelCannotRepeatHistory() throws Exception{
        Long a=apply(buyer,productId),b=apply(buyer2,productId);
        mvc.perform(post("/api/products/"+productId+"/off-shelf").session(seller).with(csrf())).andExpect(status().isOk());
        action(seller,a,"reject").andExpect(status().isConflict());action(buyer2,b,"cancel").andExpect(status().isConflict());
        assertEquals("CANCELLED",tradeStatus(a));assertEquals("CANCELLED",tradeStatus(b));assertEquals(2,historyCount(a));assertEquals(2,historyCount(b));
        assertEquals("OFF_SHELF",productStatus());action(buyer2,b,"cancel").andExpect(status().isConflict());
    }
    @Test void eitherPartyCanCancelAcceptedTradeAndReleaseOnlyItsReservation() throws Exception{
        for(var who:List.of(buyer,seller)){
            Long id=apply(buyer,productId);action(seller,id,"accept").andExpect(status().isOk());
            action(who,id,"cancel").andExpect(status().isOk());assertEquals("ON_SALE",productStatus());
            assertNull(jdbc.queryForObject("select reserved_trade_id from products where id=?",Long.class,productId));assertEquals(3,historyCount(id));
        }
    }
    @Test void cancellationDoesNotRepublishDisabledCategoryOrSeller() throws Exception{
        Long id=apply(buyer,productId);action(seller,id,"accept").andExpect(status().isOk());
        jdbc.update("update categories set enabled=0 where id=?",categoryId);
        action(buyer,id,"cancel").andExpect(status().isOk());assertEquals("OFF_SHELF",productStatus());
        jdbc.update("update categories set enabled=1 where id=?",categoryId);mvc.perform(post("/api/products/"+productId+"/publish").session(seller).with(csrf())).andExpect(status().isOk());
        Long next=apply(buyer,productId);action(seller,next,"accept").andExpect(status().isOk());jdbc.update("update users set enabled=0 where id=?",sellerId);
        action(buyer,next,"cancel").andExpect(status().isOk());assertEquals("OFF_SHELF",productStatus());
    }
    @Test void blockedProductCancellationNeverRestoresPublicVisibility() throws Exception{
        Long id=apply(buyer,productId);action(seller,id,"accept").andExpect(status().isOk());
        jdbc.update("update products set status='BLOCKED' where id=?",productId);
        action(buyer,id,"complete").andExpect(status().isConflict());action(buyer,id,"cancel").andExpect(status().isOk());
        assertEquals("BLOCKED",productStatus());assertEquals("CANCELLED",tradeStatus(id));
        mvc.perform(get("/api/products/"+productId).session(buyer)).andExpect(status().isNotFound());record("blocked cancellation protection",Map.of("tradeId",id));
    }
    @Test void staleReservationCannotReleaseOrCompleteAnotherTradeOwnership() throws Exception{
        Long a=apply(buyer,productId),b=apply(buyer2,productId);action(seller,a,"accept").andExpect(status().isOk());
        jdbc.update("update products set reserved_trade_id=? where id=?",b,productId);
        try{action(buyer,a,"cancel").andExpect(status().isConflict());action(buyer,a,"complete").andExpect(status().isConflict());
        assertEquals("ACCEPTED",tradeStatus(a));assertEquals(b,jdbc.queryForObject("select reserved_trade_id from products where id=?",Long.class,productId));}finally{jdbc.update("update products set reserved_trade_id=? where id=?",a,productId);}
    }
    @Test void pendingSnapshotSurvivesProductEditAndSoftDeletion() throws Exception{
        Long id=apply(buyer,productId);action(buyer,id,"cancel").andExpect(status().isOk());
        jdbc.update("update products set title='后来修改标题',price=99 where id=?",productId);
        mvc.perform(delete("/api/products/"+productId).session(seller).with(csrf())).andExpect(status().isOk());
        mvc.perform(get(path(id,null)).session(buyer)).andExpect(status().isOk()).andExpect(jsonPath("$.data.trade.product.title").value("原始阅读灯"))
                .andExpect(jsonPath("$.data.trade.product.price").value(25)).andExpect(jsonPath("$.data.trade.productDeleted").value(true)).andExpect(jsonPath("$.data.history.length()").value(2));
    }
    @Test void priceOrContentChangeRequiresRenewedBuyerApplication() throws Exception{
        Long id=apply(buyer,productId);jdbc.update("update products set price=99,version=version+1 where id=?",productId);
        action(seller,id,"accept").andExpect(status().isConflict());assertEquals("PENDING",tradeStatus(id));assertEquals("ON_SALE",productStatus());
        mvc.perform(get(path(id,null)).session(seller)).andExpect(jsonPath("$.data.trade.productChanged").value(true)).andExpect(jsonPath("$.data.trade.actions.accept").value(false));
        action(buyer,id,"cancel").andExpect(status().isOk());Long next=apply(buyer,productId);action(seller,next,"accept").andExpect(status().isOk());
    }
    @Test void imageOnlyEditAlsoInvalidatesTheBuyersOriginalApplication() throws Exception{
        Long id=apply(buyer,productId),file=uploadFile();
        var input=Map.of("title","原始阅读灯","description","交易快照与并发测试","categoryId",categoryId,"price",25,"condition","GOOD","location","公共交接点","imageIds",List.of(file));
        mvc.perform(put("/api/products/"+productId).session(seller).with(csrf()).contentType("application/json").content(json.writeValueAsString(input))).andExpect(status().isOk());
        action(seller,id,"accept").andExpect(status().isConflict());assertEquals("PENDING",tradeStatus(id));
        mvc.perform(get(path(id,null)).session(buyer)).andExpect(jsonPath("$.data.trade.productChanged").value(true));
    }
    @Test void reservedAndSoldProductEntrypointsCannotBypassTradeState() throws Exception{
        Long id=apply(buyer,productId);action(seller,id,"accept").andExpect(status().isOk());
        Long file=jdbc.queryForObject("select file_id from product_images where product_id=?",Long.class,productId);
        var input=Map.of("title","试图编辑交易中商品","description","不应写入","categoryId",categoryId,"price",25,"condition","GOOD","location","公共交接点","imageIds",List.of(file));
        mvc.perform(put("/api/products/"+productId).session(seller).with(csrf()).contentType("application/json").content(json.writeValueAsString(input))).andExpect(status().isConflict());
        for(String action:List.of("publish","off-shelf"))mvc.perform(post("/api/products/"+productId+"/"+action).session(seller).with(csrf())).andExpect(status().isConflict());
        mvc.perform(delete("/api/products/"+productId).session(seller).with(csrf())).andExpect(status().isConflict());
        action(buyer,id,"complete").andExpect(status().isOk());mvc.perform(delete("/api/products/"+productId).session(seller).with(csrf())).andExpect(status().isConflict());
        mvc.perform(put("/api/products/"+productId).session(seller).with(csrf()).contentType("application/json").content(json.writeValueAsString(input))).andExpect(status().isConflict());
    }
    @Test void ownListsFilterPaginateAndDoNotLeakOtherUsersOrPrivateContacts() throws Exception{
        Long first=apply(buyer,productId),second=apply(buyer2,productId);action(seller,first,"reject").andExpect(status().isOk());
        mvc.perform(get("/api/users/me/purchases").session(buyer)).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get("/api/users/me/sales").session(seller).param("size","1")).andExpect(jsonPath("$.data.total").value(2)).andExpect(jsonPath("$.data.records[0].id").value(second));
        mvc.perform(get("/api/users/me/sales").session(seller).param("status","PENDING").param("productId",productId.toString()))
                .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.records[0].buyer.email").doesNotExist()).andExpect(jsonPath("$.data.records[0].buyer.contact").doesNotExist());
        for(var who:List.of(outsider,admin))mvc.perform(get("/api/users/me/sales").session(who).param("sellerId",sellerId.toString())).andExpect(jsonPath("$.data.total").value(0));
    }
    @Test void requestsValidateIdentityInjectionNotesReasonsIdsAndPagination() throws Exception{
        for(var payload:List.of(Map.of("buyerId",buyer2Id),Map.of("status","ACCEPTED"),Map.of("buyerNote","x".repeat(501))))postJson("/api/products/"+productId+"/trades",buyer,payload).andExpect(status().isBadRequest());
        Long id=apply(buyer,productId);
        postJson(path(id,"cancel"),buyer,Map.of("reason"," ")).andExpect(status().isBadRequest());postJson(path(id,"reject"),seller,Map.of("reason","x".repeat(256))).andExpect(status().isBadRequest());
        for(String value:List.of("0","-1","abc"))mvc.perform(get("/api/trades/"+value).session(buyer)).andExpect(status().isBadRequest());
        for(String path:List.of("/api/users/me/purchases","/api/users/me/sales")){
            mvc.perform(get(path).session(buyer).param("size","101")).andExpect(status().isBadRequest());mvc.perform(get(path).session(buyer).param("page","0")).andExpect(status().isBadRequest());
            mvc.perform(get(path).session(buyer).param("status","CLOSED")).andExpect(status().isBadRequest());mvc.perform(get(path).session(buyer).param("productId","0")).andExpect(status().isBadRequest());
        }
    }
    @Test void unauthenticatedCsrfAndDisabledSessionRequestsAreRejected() throws Exception{
        mvc.perform(post("/api/products/"+productId+"/trades").with(csrf()).contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/products/"+productId+"/trades").session(buyer).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        Long id=apply(buyer,productId);mvc.perform(post(path(id,"accept")).session(seller)).andExpect(status().isForbidden());
        mvc.perform(get(path(id,null))).andExpect(status().isUnauthorized());jdbc.update("update users set enabled=0 where id=?",buyerId);
        action(buyer,id,"cancel").andExpect(status().isUnauthorized());assertEquals("PENDING",tradeStatus(id));
    }
    @Test void tradeConversationReusesExistingMessagesAfterProductIsNoLongerPublic() throws Exception{
        Long id=apply(buyer,productId);action(seller,id,"accept").andExpect(status().isOk());
        Long first=data(action(buyer,id,"conversation").andExpect(status().isOk())).get("id").asLong();
        Long second=data(action(seller,id,"conversation").andExpect(status().isOk())).get("id").asLong();assertEquals(first,second);
        action(buyer,id,"complete").andExpect(status().isOk());assertEquals(first,data(action(buyer,id,"conversation").andExpect(status().isOk())).get("id").asLong());
        postJson("/api/private-messages/conversations/"+first+"/messages",buyer,Map.of("content","交易页复用私信", "clientId",UUID.randomUUID().toString())).andExpect(status().isOk());
        assertEquals(1,jdbc.queryForObject("select count(*) from private_conversations",Integer.class));
    }
    @Test void historyFailureRollsBackChosenOtherApplicationsAndProduct() throws Exception{
        Long first=apply(buyer,productId),second=apply(buyer2,productId);AtomicInteger writes=new AtomicInteger();
        doAnswer(invocation->{
            writes.incrementAndGet();
            assertEquals("RESERVED",productStatus(),"Chosen reservation must already have reached the database");
            assertEquals("ACCEPTED",tradeStatus(first),"Chosen acceptance must already have reached the database");
            throw new IllegalStateException("controlled history failure after chosen acceptance flush");
        }).when(historyRepository).saveAndFlush(org.mockito.ArgumentMatchers.argThat(h->h.getReasonCode()==Trade.Reason.OTHER_APPLICATION_ACCEPTED));
        action(seller,first,"accept").andExpect(status().isInternalServerError());
        assertEquals(1,writes.get());
        assertEquals("ON_SALE",productStatus());assertEquals("PENDING",tradeStatus(first));assertEquals("PENDING",tradeStatus(second));
        assertEquals(1,historyCount(first));assertEquals(1,historyCount(second));record("history failure full rollback",Map.of("failedHistoryWrite",2));
    }
    @Test void internalBlockCoordinationHookIsAtomicAndDoesNotPublish() throws Exception{
        Long id=apply(buyer,productId);action(seller,id,"accept").andExpect(status().isOk());authenticate(adminId);
        new TransactionTemplate(transactionManager).executeWithoutResult(tx->{Product p=products.lockForTrade(productId);p.status=Product.Status.BLOCKED;service.closeForBlockedProduct(productId,"下一批接入点隔离验收");});
        assertEquals("BLOCKED",productStatus());assertEquals("CANCELLED",tradeStatus(id));assertEquals(3,historyCount(id));
        assertNull(jdbc.queryForObject("select reserved_trade_id from products where id=?",Long.class,productId));
    }
    @Test void internalHookRequiresCallerTransactionAdminAndBlockedProduct() throws Exception{
        Long id=apply(buyer,productId);authenticate(adminId);
        assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,()->service.closeForBlockedProduct(productId,"测试"));
        assertThrows(BusinessException.class,()->new TransactionTemplate(transactionManager).executeWithoutResult(tx->service.closeForBlockedProduct(productId,"测试")));
        authenticate(buyerId);assertThrows(BusinessException.class,()->new TransactionTemplate(transactionManager).executeWithoutResult(tx->{Product p=products.lockForTrade(productId);p.status=Product.Status.BLOCKED;service.closeForBlockedProduct(productId,"越权");}));
        assertEquals("ON_SALE",productStatus());assertEquals("PENDING",tradeStatus(id));
    }
    @Test void concurrentDuplicateApplicationsUseIndependentTransactionsAndOneRow() throws Exception{
        List<Job> jobs=new ArrayList<>();for(int i=0;i<6;i++)jobs.add(new Job(buyerId,()->{service.apply(productId,"并发重复申请");return 201;}));
        var results=race(jobs);oneWinner(results,201);
        assertEquals(1,jdbc.queryForObject("select count(*) from trades",Integer.class));assertEquals(1,jdbc.queryForObject("select count(*) from trade_status_history",Integer.class));
        assertEquals("ON_SALE",productStatus());record("concurrent duplicate application",results);
    }
    @Test void differentBuyersCanApplyConcurrentlyWithoutReservingProduct() throws Exception{
        var results=race(List.of(new Job(buyerId,()->{service.apply(productId,"买家一");return 201;}),new Job(buyer2Id,()->{service.apply(productId,"买家二");return 201;})));
        assertTrue(results.stream().allMatch(o->o.status()==201));assertEquals("ON_SALE",productStatus());
        assertEquals(2,jdbc.queryForObject("select count(*) from trades where status='PENDING'",Integer.class));record("two buyers apply concurrently",results);
    }
    @Test void concurrentAcceptOfTwoBuyersHasExactlyOneWinnerAndClosesOther() throws Exception{
        Long a=apply(buyer,productId),b=apply(buyer2,productId);
        var results=race(List.of(new Job(sellerId,()->{service.accept(a);return 200;}),new Job(sellerId,()->{service.accept(b);return 200;})));oneWinner(results,200);
        assertEquals(1,jdbc.queryForObject("select count(*) from trades where status='ACCEPTED'",Integer.class));
        assertEquals(1,jdbc.queryForObject("select count(*) from trades where status='REJECTED' and reason_code='OTHER_APPLICATION_ACCEPTED'",Integer.class));
        Long chosen=jdbc.queryForObject("select id from trades where status='ACCEPTED'",Long.class);
        assertEquals(chosen,jdbc.queryForObject("select reserved_trade_id from products where id=?",Long.class,productId));assertEquals("RESERVED",productStatus());
        assertEquals(4,jdbc.queryForObject("select count(*) from trade_status_history",Integer.class));record("two buyers concurrent accept",results);
    }
    @Test void concurrentDuplicateAcceptDoesNotRepeatHistory() throws Exception{
        Long id=apply(buyer,productId);
        var results=race(List.of(new Job(sellerId,()->{service.accept(id);return 200;}),new Job(sellerId,()->{service.accept(id);return 200;})));oneWinner(results,200);
        assertEquals(2,historyCount(id));assertEquals("RESERVED",productStatus());record("duplicate accept",results);
    }
    @Test void concurrentDuplicateCancellationReleasesOnlyOnce() throws Exception{
        Long id=apply(buyer,productId);action(seller,id,"accept").andExpect(status().isOk());
        var results=race(List.of(new Job(buyerId,()->{service.cancel(id,"买家取消");return 200;}),new Job(sellerId,()->{service.cancel(id,"卖家取消");return 200;})));oneWinner(results,200);
        assertEquals("CANCELLED",tradeStatus(id));assertEquals("ON_SALE",productStatus());assertEquals(3,historyCount(id));record("concurrent cancellation by both parties",results);
    }
    @Test void concurrentDuplicateCompletionSellsOnceAndRecordsOneCompletion() throws Exception{
        Long id=apply(buyer,productId);action(seller,id,"accept").andExpect(status().isOk());
        var results=race(List.of(new Job(buyerId,()->{service.complete(id);return 200;}),new Job(buyerId,()->{service.complete(id);return 200;})));oneWinner(results,200);
        assertEquals("COMPLETED",tradeStatus(id));assertEquals("SOLD",productStatus());assertEquals(3,historyCount(id));record("duplicate completion",results);
    }
    @Test void concurrentCancelVersusCompleteEndsInOneConsistentTerminalState() throws Exception{
        Long id=apply(buyer,productId);action(seller,id,"accept").andExpect(status().isOk());
        var results=race(List.of(new Job(sellerId,()->{service.cancel(id,"取消与完成竞争");return 200;}),new Job(buyerId,()->{service.complete(id);return 200;})));oneWinner(results,200);
        String terminal=tradeStatus(id);assertTrue(Set.of("COMPLETED","CANCELLED").contains(terminal));
        assertEquals(terminal.equals("COMPLETED")?"SOLD":"ON_SALE",productStatus());assertEquals(3,historyCount(id));
        assertNull(jdbc.queryForObject("select reserved_trade_id from products where id=?",Long.class,productId));record("cancel versus complete",results);
    }
    @Test void concurrentSellerOffShelfVersusAcceptRespectsOneProductLock() throws Exception{
        Long id=apply(buyer,productId);
        var results=race(List.of(new Job(sellerId,()->{products.action(productId,"off-shelf");return 200;}),new Job(sellerId,()->{service.accept(id);return 200;})));oneWinner(results,200);
        if(productStatus().equals("OFF_SHELF")){assertEquals("CANCELLED",tradeStatus(id));assertEquals(2,historyCount(id));}
        else{assertEquals("RESERVED",productStatus());assertEquals("ACCEPTED",tradeStatus(id));assertEquals(2,historyCount(id));}
        record("off shelf versus accept",results);
    }
    @Test @EnabledIfEnvironmentVariable(named="TEST_DB_DRIVER",matches="com.mysql.cj.jdbc.Driver")
    void realMysqlCheckFailureAfterReservedAndAcceptedRollsBackEverything() throws Exception{
        assertTrue(mysql);Long a=apply(buyer,productId),b=apply(buyer2,productId);
        jdbc.execute("ALTER TABLE trade_status_history ADD CONSTRAINT ck_trade_test_fail_other CHECK(reason_code<>'OTHER_APPLICATION_ACCEPTED')");
        var logger=(ch.qos.logback.classic.Logger)org.slf4j.LoggerFactory.getLogger("org.hibernate.SQL");
        var previousLevel=logger.getLevel();logger.setLevel(ch.qos.logback.classic.Level.DEBUG);
        var capture=new ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent>();capture.start();logger.addAppender(capture);
        try{
            action(seller,a,"accept").andExpect(status().isConflict());
            List<String> sql=capture.list.stream().map(e->e.getFormattedMessage().toLowerCase(Locale.ROOT)).toList();
            int lastHistory=-1,productUpdate=-1,tradeUpdate=-1;
            for(int i=0;i<sql.size();i++){
                if(sql.get(i).startsWith("insert into trade_status_history"))lastHistory=i;
                if(sql.get(i).startsWith("update products"))productUpdate=i;
                if(sql.get(i).startsWith("update trades"))tradeUpdate=i;
            }
            assertTrue(productUpdate>=0&&tradeUpdate>=0&&productUpdate<lastHistory&&tradeUpdate<lastHistory,
                    "Actual product/trade UPDATE statements must precede the database-rejected history INSERT");
            assertEquals("ON_SALE",productStatus());assertEquals("PENDING",tradeStatus(a));assertEquals("PENDING",tradeStatus(b));assertEquals(1,historyCount(a));assertEquals(1,historyCount(b));
            assertNull(jdbc.queryForObject("select reserved_trade_id from products where id=?",Long.class,productId));
            record("real MySQL CHECK rollback after persisted reservation/acceptance",Map.of("constraint","ck_trade_test_fail_other","response",409,"executedSql",sql));
        }finally{jdbc.execute("ALTER TABLE trade_status_history DROP CHECK ck_trade_test_fail_other");logger.detachAppender(capture);logger.setLevel(previousLevel);capture.stop();}
        action(seller,a,"accept").andExpect(status().isOk()); // Retry only after removal of the controlled fault.
    }
    @Test @EnabledIfEnvironmentVariable(named="TEST_DB_DRIVER",matches="com.mysql.cj.jdbc.Driver")
    void mysqlGeneratedGuardsAndForeignKeysRejectDirectBypass() throws Exception{
        assertTrue(mysql);Long a=apply(buyer,productId),b=apply(buyer2,productId);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("INSERT INTO trades(product_id,buyer_id,seller_id,product_title,agreed_price,category_name,item_condition,location,product_version,buyer_note,status,reason_code,reason,created_at,updated_at) "
                +"SELECT product_id,buyer_id,seller_id,product_title,agreed_price,category_name,item_condition,location,product_version,buyer_note,status,reason_code,reason,created_at,updated_at FROM trades WHERE id=?",a));
        action(seller,a,"accept").andExpect(status().isOk());
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("UPDATE trades SET status='ACCEPTED',accepted_at=CURRENT_TIMESTAMP,ended_at=NULL WHERE id=?",b));
        Long anotherProduct=createProduct("其他商品",30),foreignTrade=apply(buyer,anotherProduct);
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("UPDATE products SET reserved_trade_id=? WHERE id=?",foreignTrade,productId));
        var failure=assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.update("INSERT INTO trade_status_history(trade_id,from_status,to_status,actor_id,reason_code,reason,created_at) VALUES (?,NULL,'COMPLETED',?,'COMPLETED_BY_BUYER','非法初始历史',CURRENT_TIMESTAMP)",a,buyerId));
        assertInstanceOf(java.sql.SQLException.class,failure.getCause());assertEquals(3819,((java.sql.SQLException)failure.getCause()).getErrorCode());
        assertTrue(failure.getMessage().contains("ck_trade_history_start"));
        assertEquals("ACCEPTED",tradeStatus(a));assertEquals("REJECTED",tradeStatus(b));record("MySQL uniqueness and reservation ownership constraints",Map.of("guardsRejected",4));
    }
}
