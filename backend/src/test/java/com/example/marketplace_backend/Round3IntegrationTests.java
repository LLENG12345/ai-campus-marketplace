package com.example.marketplace_backend;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import jakarta.persistence.EntityManagerFactory;
import com.example.marketplace_backend.category.*;
import com.example.marketplace_backend.product.*;
import com.example.marketplace_backend.user.*;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.*;
import org.springframework.test.web.servlet.*;
import tools.jackson.databind.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={
    "test.database.expected=round3_test",
    "spring.datasource.url=${ROUND3_TEST_DB_URL:jdbc:h2:mem:round3_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}",
    "app.files.directory=./target/round3-test-images",
    "spring.jpa.properties.hibernate.generate_statistics=true",
    "spring.jpa.properties.hibernate.query.fail_on_pagination_over_collection_fetch=true",
    "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.example.marketplace_backend.Round3IntegrationTests$SqlCapture"
})
@AutoConfigureMockMvc @ActiveProfiles("test")
@ContextConfiguration(initializers=IsolatedDatabaseInitializer.class)
class Round3IntegrationTests {
    @Autowired MockMvc mvc; @Autowired ObjectMapper json; @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource; @Autowired UserRepository users;
    @Autowired CategoryRepository categories; @Autowired ProductRepository products;
    @Autowired PasswordEncoder passwords; @Autowired EntityManagerFactory emf;
    Long sellerId,buyerId,categoryId,otherCategory; MockHttpSession seller,buyer,other,admin;
    public static class SqlCapture implements org.hibernate.resource.jdbc.spi.StatementInspector {
        static final List<String> statements=new CopyOnWriteArrayList<>();
        @Override public String inspect(String sql){statements.add(sql);return sql;}
    }
    @BeforeEach void setup() throws Exception {
        try(var c=dataSource.getConnection()){assertEquals("round3_test",c.getCatalog().toLowerCase(),"Never clean a business database");}
        jdbc.update("update users set avatar_file_id=null");
        jdbc.update("update products set reserved_trade_id=null");
        for(String table:List.of("trade_status_history","trades","favorites","private_messages","private_conversations","product_images","products","uploaded_files","categories","admin_operation_logs","users"))
            jdbc.update("delete from "+table);
        String hash=passwords.encode("Testing42!");
        sellerId=user("seller",hash,User.Role.USER); buyerId=user("buyer",hash,User.Role.USER);
        user("other",hash,User.Role.USER);user("admin",hash,User.Role.ADMIN);
        categoryId=categories.saveAndFlush(new Category("教材书籍",10)).id;
        otherCategory=categories.saveAndFlush(new Category("生活用品",20)).id;
        seller=login("seller");buyer=login("buyer");other=login("other");admin=login("admin");
    }
    Long user(String name,String hash,User.Role role){return users.saveAndFlush(new User(name,name+"@example.test",hash,"公开昵称",role)).getId();}
    MockHttpSession login(String name) throws Exception {
        return (MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json")
                .content(json.writeValueAsString(Map.of("username",name,"password","Testing42!"))))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }
    Product product(String title,String description,String price,Long category,Product.Condition condition){
        Product p=new Product();p.sellerId=sellerId;p.categoryId=category;p.title=title;p.description=description;
        p.price=new BigDecimal(price);p.condition=condition;p.location="不应泄露的非公开地点";p.status=Product.Status.ON_SALE;
        return products.saveAndFlush(p);
    }
    Product item(){return product("阅读灯","支持充电","25.00",categoryId,Product.Condition.GOOD);}
    String favorite(Long id){return "/api/products/"+id+"/favorite";}
    ResultActions add(MockHttpSession session,Long id) throws Exception{return mvc.perform(put(favorite(id)).session(session).with(csrf()));}
    ResultActions remove(MockHttpSession session,Long id) throws Exception{return mvc.perform(delete(favorite(id)).session(session).with(csrf()));}
    JsonNode data(ResultActions result) throws Exception{return json.readTree(result.andReturn().getResponse().getContentAsString()).get("data");}
    void setStatus(Long id,Product.Status status){jdbc.update("update products set status=? where id=?",status.name(),id);}
    void count(long expected){assertEquals(expected,jdbc.queryForObject("select count(*) from favorites",Long.class));}
    Long upload() throws Exception {
        var bytes=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(8,8,BufferedImage.TYPE_INT_RGB),"png",bytes);
        return data(mvc.perform(multipart("/api/files").file(new MockMultipartFile("file","test.png","image/png",bytes.toByteArray()))
                .session(seller).with(csrf())).andExpect(status().isOk())).get("id").asLong();
    }
    void total(String key,String value,int expected) throws Exception{
        mvc.perform(get("/api/products").param(key,value)).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(expected));
    }

    @Test void keywordMatchesTitleOrDescriptionAndEscapesWildcards() throws Exception{
        product("阅读灯100%_!","portable CHARGER","25",categoryId,Product.Condition.GOOD);
        product("台灯","说明含阅读灯配件","30",categoryId,Product.Condition.NEW);
        product("其他","无匹配","0",otherCategory,Product.Condition.USED);
        total("keyword","阅读灯",2);total("keyword","charger",1);total("keyword","  CHARGER  ",1);
        for(String literal:List.of("%","_","!","%_!"))total("keyword",literal,1);
        total("keyword","不存在",0);total("keyword","   ",3);
    }
    @Test void combinesInclusivePricesCategoryConditionAndKeyword() throws Exception{
        product("阅读灯","正常","10.00",categoryId,Product.Condition.GOOD);
        product("灯","阅读灯描述","30.00",categoryId,Product.Condition.GOOD);
        product("阅读灯","正常","30.01",categoryId,Product.Condition.GOOD);
        product("阅读灯","正常","15",otherCategory,Product.Condition.GOOD);
        product("阅读灯","正常","15",categoryId,Product.Condition.NEW);
        mvc.perform(get("/api/products").param("keyword","阅读灯").param("categoryId",categoryId.toString())
                .param("minPrice","10.00").param("maxPrice","30.00").param("condition","GOOD").param("sort","PRICE_ASC"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records[0].price").value(10.00)).andExpect(jsonPath("$.data.records[1].price").value(30.00));
        total("minPrice","30.01",1);total("maxPrice","0",0);total("categoryId",Long.MAX_VALUE+"",0);
    }
    @Test void allSortOrdersHaveDeterministicTiesAndRealPagination() throws Exception{
        List<Long> ids=new ArrayList<>();
        for(int i=0;i<4;i++)ids.add(item().id);
        jdbc.update("update products set created_at=?",java.sql.Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
        for(String order:List.of("LATEST","PRICE_ASC","PRICE_DESC")){
            List<Long> actual=new ArrayList<>();
            for(int page=1;page<=2;page++){
                var records=data(mvc.perform(get("/api/products").param("sort",order).param("page",page+"").param("size","2"))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(4))).get("records");
                records.forEach(p->actual.add(p.get("id").asLong()));
            }
            var expected=new ArrayList<>(ids);if(!order.equals("PRICE_ASC"))Collections.reverse(expected);
            assertEquals(expected,actual);
        }
        jdbc.update("update products set created_at=? where id=?",java.sql.Timestamp.from(Instant.parse("2027-01-01T00:00:00Z")),ids.get(0));
        mvc.perform(get("/api/products")).andExpect(jsonPath("$.data.records[0].id").value(ids.get(0)));
    }
    @Test void rejectsInvalidSearchParametersAndOversizedOffsets() throws Exception{
        var invalid=Map.ofEntries(Map.entry("categoryId",List.of("0","-1","abc")),Map.entry("keyword",List.of("x".repeat(101))),
                Map.entry("minPrice",List.of("-0.01","1.001","100000000","NaN")),Map.entry("maxPrice",List.of("-1","99999999.999")),
                Map.entry("condition",List.of("OLD","GOOD,NEW")),Map.entry("sort",List.of("price","id desc")),
                Map.entry("page",List.of("0","-1","2147483647")),Map.entry("size",List.of("0","101")));
        for(var entry:invalid.entrySet())for(String value:entry.getValue())mvc.perform(get("/api/products").param(entry.getKey(),value)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/products").param("minPrice","2").param("maxPrice","1")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/products").param("keyword","x".repeat(100)).param("maxPrice","99999999.99")).andExpect(status().isOk());
    }
    @Test void filteringNeverBroadensVisibilityOrSellerPrivacy() throws Exception{
        var visible=item();
        for(Product.Status state:Product.Status.values())if(state!=Product.Status.ON_SALE){var p=item();setStatus(p.id,state);}
        var deleted=item();jdbc.update("update products set deleted=1 where id=?",deleted.id);
        var disabled=users.saveAndFlush(new User("disabled","disabled@example.test",passwords.encode("Testing42!"),"禁用卖家",User.Role.USER));
        disabled.changeStatus(false);users.saveAndFlush(disabled);
        var hidden=item();hidden.sellerId=disabled.getId();products.saveAndFlush(hidden);
        for(MockHttpSession session:List.of(buyer,admin,seller))
            mvc.perform(get("/api/products").session(session).param("keyword","阅读灯").param("sort","PRICE_DESC"))
                    .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.records[0].id").value(visible.id))
                    .andExpect(jsonPath("$.data.records[0].seller.email").doesNotExist())
                    .andExpect(jsonPath("$.data.records[0].seller.contact").doesNotExist());
    }
    @Test void favoritesRequireAuthenticationAndCsrf() throws Exception{
        Long id=item().id;
        mvc.perform(get(favorite(id))).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me/favorites")).andExpect(status().isUnauthorized());
        mvc.perform(put(favorite(id)).with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(put(favorite(id)).session(buyer)).andExpect(status().isForbidden());
        mvc.perform(delete(favorite(id)).session(buyer)).andExpect(status().isForbidden());count(0);
    }
    @Test void repeatAddAndRemoveAreIdempotentAndStateIsIncludedInCatalog() throws Exception{
        Long id=item().id;
        mvc.perform(get(favorite(id)).session(buyer)).andExpect(jsonPath("$.data.favorited").value(false));
        add(buyer,id).andExpect(status().isOk());
        var before=data(mvc.perform(get("/api/users/me/favorites").session(buyer))).get("records").get(0).get("favoritedAt").asText();
        add(buyer,id).andExpect(status().isOk());count(1);
        assertEquals(before,data(mvc.perform(get("/api/users/me/favorites").session(buyer))).get("records").get(0).get("favoritedAt").asText());
        mvc.perform(get("/api/products").session(buyer)).andExpect(jsonPath("$.data.records[0].favorited").value(true));
        mvc.perform(get("/api/products/"+id).session(buyer)).andExpect(jsonPath("$.data.favorited").value(true));
        mvc.perform(get("/api/products")).andExpect(jsonPath("$.data.records[0].favorited").value(false));
        remove(buyer,id).andExpect(status().isOk());remove(buyer,id).andExpect(status().isOk());count(0);
        add(buyer,id).andExpect(status().isOk());count(1);
    }
    @Test void favoritesAreStrictlyScopedToTheCurrentUserIncludingAdmins() throws Exception{
        Long id=item().id;add(buyer,id).andExpect(status().isOk());
        for(var session:List.of(other,admin)){
            mvc.perform(get(favorite(id)).session(session)).andExpect(jsonPath("$.data.favorited").value(false));
            mvc.perform(get("/api/users/me/favorites").session(session).param("userId",buyerId.toString())).andExpect(jsonPath("$.data.total").value(0));
            remove(session,id).andExpect(status().isOk());count(1);
        }
        add(other,id).andExpect(status().isOk());count(2);
        remove(buyer,id).andExpect(status().isOk());count(1);
        mvc.perform(get(favorite(id)).session(other)).andExpect(jsonPath("$.data.favorited").value(true));
    }
    @Test void cannotAddUnavailableProductsEvenWithOwnerOrAdminPrivileges() throws Exception{
        for(Product.Status state:Product.Status.values())if(state!=Product.Status.ON_SALE){
            Long id=item().id;setStatus(id,state);
            for(var session:List.of(buyer,seller,admin))add(session,id).andExpect(status().isNotFound());
        }
        var deleted=item();jdbc.update("update products set deleted=1 where id=?",deleted.id);add(buyer,deleted.id).andExpect(status().isNotFound());
        Long id=item().id;jdbc.update("update users set enabled=0 where id=?",sellerId);add(buyer,id).andExpect(status().isNotFound());
        add(buyer,Long.MAX_VALUE).andExpect(status().isNotFound());count(0);
    }
    @Test void retainsOffShelfSoldReservedSummaryWithoutPrivateDetailsOrImages() throws Exception{
        Long file=upload(),id=item().id;
        jdbc.update("insert into product_images(product_id,file_id,sort_order) values(?,?,0)",id,file);
        add(buyer,id).andExpect(status().isOk());
        for(Product.Status state:List.of(Product.Status.OFF_SHELF,Product.Status.RESERVED,Product.Status.SOLD)){
            setStatus(id,state);
            mvc.perform(get("/api/users/me/favorites").session(buyer)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.records[0].availability").value(state.name()))
                    .andExpect(jsonPath("$.data.records[0].detailAccessible").value(false))
                    .andExpect(jsonPath("$.data.records[0].product.title").value("阅读灯"))
                    .andExpect(jsonPath("$.data.records[0].product.images").isEmpty())
                    .andExpect(jsonPath("$.data.records[0].product.description").value(""))
                    .andExpect(jsonPath("$.data.records[0].product.location").value(""));
            mvc.perform(get("/api/products/"+id).session(buyer)).andExpect(status().isNotFound());
            mvc.perform(get("/api/files/"+file).session(buyer)).andExpect(status().isNotFound());
        }
        remove(buyer,id).andExpect(status().isOk());count(0);
    }
    @Test void blockedDeletedDraftAndDisabledSellerContentIsRedactedForEveryCollector() throws Exception{
        Long file=upload(),id=item().id;
        jdbc.update("insert into product_images(product_id,file_id,sort_order) values(?,?,0)",id,file);
        for(var session:List.of(buyer,seller,admin))add(session,id).andExpect(status().isOk());
        for(String hidden:List.of("BLOCKED","DRAFT","DELETED","DISABLED")){
            jdbc.update("update products set status='ON_SALE',deleted=0 where id=?",id);jdbc.update("update users set enabled=1 where id=?",sellerId);
            switch(hidden){case "DELETED"->jdbc.update("update products set deleted=1 where id=?",id);case "DISABLED"->jdbc.update("update users set enabled=0 where id=?",sellerId);default->setStatus(id,Product.Status.valueOf(hidden));}
            for(var session:List.of(buyer,admin))mvc.perform(get("/api/users/me/favorites").session(session))
                    .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.records[0].availability").value("UNAVAILABLE"))
                    .andExpect(jsonPath("$.data.records[0].product").isEmpty());
            mvc.perform(get("/api/files/"+file).session(buyer)).andExpect(status().isNotFound());
        }
        remove(buyer,id).andExpect(status().isOk());
        assertEquals(2,jdbc.queryForObject("select count(*) from favorites",Integer.class));
    }
    @Test void myFavoritesPaginationIncludesUnavailableRowsAndStableOrder() throws Exception{
        List<Long> ids=new ArrayList<>();
        for(int i=0;i<5;i++){Long id=item().id;ids.add(id);add(buyer,id).andExpect(status().isOk());if(i%2==0)setStatus(id,Product.Status.BLOCKED);}
        Collections.reverse(ids);List<Long> actual=new ArrayList<>();
        for(int page=1;page<=3;page++){
            var records=data(mvc.perform(get("/api/users/me/favorites").session(buyer).param("page",page+"").param("size","2"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(5))).get("records");
            records.forEach(v->actual.add(v.get("productId").asLong()));
        }
        assertEquals(ids,actual);
    }
    @Test void validatesFavoriteIdsAndPaginationWithoutProbingOtherResources() throws Exception{
        for(String id:List.of("0","-1","abc")){
            mvc.perform(get("/api/products/"+id+"/favorite").session(buyer)).andExpect(status().isBadRequest());
            mvc.perform(put("/api/products/"+id+"/favorite").session(buyer).with(csrf())).andExpect(status().isBadRequest());
            mvc.perform(delete("/api/products/"+id+"/favorite").session(buyer).with(csrf())).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/users/me/favorites").session(buyer).param("size","101")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/users/me/favorites").session(buyer).param("page","0")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/users/me/favorites").session(buyer).param("page","2147483647")).andExpect(status().isBadRequest());
        mvc.perform(get(favorite(Long.MAX_VALUE)).session(buyer)).andExpect(jsonPath("$.data.favorited").value(false));
        remove(buyer,Long.MAX_VALUE).andExpect(status().isOk());count(0);
    }
    List<Integer> together(List<Callable<Integer>> jobs) throws Exception{
        var pool=Executors.newFixedThreadPool(jobs.size());var ready=new CountDownLatch(jobs.size());var start=new CountDownLatch(1);
        try{
            List<Future<Integer>> futures=new ArrayList<>();
            for(var job:jobs)futures.add(pool.submit(()->{ready.countDown();assertTrue(start.await(10,TimeUnit.SECONDS));return job.call();}));
            assertTrue(ready.await(10,TimeUnit.SECONDS));start.countDown();List<Integer> result=new ArrayList<>();
            for(var future:futures)result.add(future.get(30,TimeUnit.SECONDS));return result;
        }finally{start.countDown();pool.shutdownNow();}
    }
    @Test void concurrentDuplicateFavoritesAllSucceedAndPersistOneRow() throws Exception{
        Long id=item().id;List<Callable<Integer>> jobs=new ArrayList<>();
        for(int i=0;i<6;i++){var session=login("buyer");jobs.add(()->add(session,id).andReturn().getResponse().getStatus());}
        assertEquals(Collections.nCopies(6,200),together(jobs));count(1);
    }
    @Test void concurrentAddAndRemoveStayConsistentAndRetryable() throws Exception{
        Long id=item().id;List<Callable<Integer>> jobs=new ArrayList<>();
        for(int i=0;i<6;i++){var session=login("buyer");boolean adding=i%2==0;jobs.add(()->(adding?add(session,id):remove(session,id)).andReturn().getResponse().getStatus());}
        assertEquals(Collections.nCopies(6,200),together(jobs));
        assertTrue(jdbc.queryForObject("select count(*) from favorites",Long.class)<=1);
        add(buyer,id).andExpect(status().isOk());count(1);remove(buyer,id).andExpect(status().isOk());count(0);
    }
    @Test void concurrentOffShelfAndFavoriteRespectProductLockAndVisibility() throws Exception{
        Long id=item().id;
        var results=together(List.of(()->add(buyer,id).andReturn().getResponse().getStatus(),
                ()->mvc.perform(post("/api/products/"+id+"/off-shelf").session(seller).with(csrf())).andReturn().getResponse().getStatus()));
        assertTrue(Set.of(200,404).contains(results.get(0)));assertEquals(200,results.get(1));
        mvc.perform(get("/api/products")).andExpect(jsonPath("$.data.total").value(0));
        var records=data(mvc.perform(get("/api/users/me/favorites").session(buyer))).get("records");
        if(!records.isEmpty()){assertEquals("OFF_SHELF",records.get(0).get("availability").asText());assertFalse(records.get(0).get("detailAccessible").asBoolean());}
    }
    @Test void databaseUniqueConstraintProtectsAgainstBypass() throws Exception{
        Long id=item().id;add(buyer,id).andExpect(status().isOk());
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,()->jdbc.update("insert into favorites(user_id,product_id,created_at) values(?,?,CURRENT_TIMESTAMP)",buyerId,id));count(1);
    }
    @Test void boundedQueriesAvoidNPlusOneAndKeepDatabasePagination() throws Exception{
        for(int i=0;i<25;i++){
            Long id=item().id;jdbc.update("insert into favorites(user_id,product_id,created_at) values(?,?,CURRENT_TIMESTAMP)",buyerId,id);
        }
        var stats=emf.unwrap(SessionFactory.class).getStatistics();
        List<String> evidence=new ArrayList<>();
        for(int size:List.of(1,20)){
            stats.clear();SqlCapture.statements.clear();
            mvc.perform(get("/api/products").param("size",size+"")).andExpect(status().isOk()).andExpect(jsonPath("$.data.records.length()").value(size));
            assertEquals(5,stats.getPrepareStatementCount());evidence.add("public size="+size+" queries="+stats.getPrepareStatementCount());
            evidence.addAll(SqlCapture.statements);
            stats.clear();SqlCapture.statements.clear();
            mvc.perform(get("/api/users/me/favorites").session(buyer).param("size",size+"")).andExpect(status().isOk()).andExpect(jsonPath("$.data.records.length()").value(size));
            assertEquals(7,stats.getPrepareStatementCount());evidence.add("favorites size="+size+" queries="+stats.getPrepareStatementCount());evidence.addAll(SqlCapture.statements);
        }
        Files.write(Path.of("target/round3-sql.txt"),evidence);
    }
}
