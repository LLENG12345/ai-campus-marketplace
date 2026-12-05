package com.example.marketplace_backend;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.*;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import com.example.marketplace_backend.category.*;
import com.example.marketplace_backend.product.*;
import com.example.marketplace_backend.user.*;
import com.example.marketplace_backend.admin.AdminOperationLogRepository;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.*;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties={
    "test.database.expected=round2_test",
    "spring.datasource.url=${ROUND2_TEST_DB_URL:jdbc:h2:mem:round2_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}",
    "app.files.directory=./target/round2-test-images"})
@AutoConfigureMockMvc @ActiveProfiles("test")
@org.springframework.test.context.ContextConfiguration(initializers=IsolatedDatabaseInitializer.class)
class Round2IntegrationTests {
    @Autowired MockMvc mvc;@Autowired ObjectMapper json;@Autowired DataSource dataSource;
    @Autowired UserRepository users;@Autowired CategoryRepository categories;@Autowired ProductRepository products;
    @Autowired PasswordEncoder passwords;@Autowired JdbcTemplate jdbc;
    @MockitoSpyBean AdminOperationLogRepository audit;
    MockHttpSession seller,other,admin;Long sellerId,categoryId;
    @BeforeEach void setup() throws Exception {
        reset(audit);
        try(var c=dataSource.getConnection()){assertEquals("round2_test",c.getCatalog().toLowerCase(),"Never clean a development database");}
        jdbc.update("update users set avatar_file_id=null");
        for(String table:List.of("product_images","products","uploaded_files","categories","admin_operation_logs","users"))jdbc.update("delete from "+table);
        sellerId=users.saveAndFlush(new User("seller","seller@example.test",passwords.encode("Testing42!"),"测试卖家",User.Role.USER)).getId();
        users.saveAndFlush(new User("other","other@example.test",passwords.encode("Testing42!"),"测试访客",User.Role.USER));
        users.saveAndFlush(new User("admin","admin@example.test",passwords.encode("Testing42!"),"测试管理员",User.Role.ADMIN));
        categoryId=categories.saveAndFlush(new Category("测试分类",10)).id;
        seller=login("seller");other=login("other");admin=login("admin");
    }
    MockHttpSession login(String name) throws Exception {return (MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).contentType("application/json").content(json.writeValueAsString(Map.of("username",name,"password","Testing42!")))).andExpect(status().isOk()).andReturn().getRequest().getSession(false);}
    String body(Object value) throws Exception{return json.writeValueAsString(value);}
    Long upload(MockHttpSession session) throws Exception {
        var output=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(8,8,BufferedImage.TYPE_INT_RGB),"png",output);
        String result=mvc.perform(multipart("/api/files").file(new MockMultipartFile("file","image.png","image/png",output.toByteArray())).session(session).with(csrf()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(result).get("data").get("id").asLong();
    }
    Map<String,Object> input(Long file){return new LinkedHashMap<>(Map.of("title","便携阅读灯","description","功能正常，附使用说明。","price",25,"categoryId",categoryId,"condition","GOOD","location","公共交接点","imageIds",file==null?List.of():List.of(file)));}
    Long create(Long file) throws Exception {
        String result=mvc.perform(post("/api/products").session(seller).with(csrf()).contentType("application/json").content(body(input(file))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DRAFT")).andReturn().getResponse().getContentAsString();
        return json.readTree(result).get("data").get("id").asLong();
    }
    void publish(Long id) throws Exception{mvc.perform(post("/api/products/"+id+"/publish").session(seller).with(csrf())).andExpect(status().isOk());}

    @Test void publicVisibilityAndSoftDeletionPreserveHistory() throws Exception {
        Long file=upload(seller),id=create(file);
        mvc.perform(get("/api/products/"+id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/files/"+file)).andExpect(status().isNotFound());
        publish(id);
        mvc.perform(get("/api/products")).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get("/api/products/"+id)).andExpect(status().isOk()).andExpect(jsonPath("$.data.seller.contact").doesNotExist()).andExpect(jsonPath("$.data.seller.email").doesNotExist());
        mvc.perform(get("/api/files/"+file)).andExpect(status().isOk()).andExpect(content().contentType("image/png"));
        mvc.perform(delete("/api/products/"+id).session(seller).with(csrf())).andExpect(status().isOk());
        assertTrue(products.findById(id).orElseThrow().deleted);
        mvc.perform(get("/api/products/"+id)).andExpect(status().isNotFound());
        mvc.perform(get("/api/files/"+file)).andExpect(status().isNotFound());
    }
    @Test void validatesFieldsAndRejectsIdentityOrStateInjection() throws Exception {
        var data=input(null);data.put("sellerId",999);
        mvc.perform(post("/api/products").session(seller).with(csrf()).contentType("application/json").content(body(data))).andExpect(status().isBadRequest());
        data=input(null);data.put("status","SOLD");
        mvc.perform(post("/api/products").session(seller).with(csrf()).contentType("application/json").content(body(data))).andExpect(status().isBadRequest());
        data=input(null);data.put("price",-1);
        mvc.perform(post("/api/products").session(seller).with(csrf()).contentType("application/json").content(body(data))).andExpect(status().isBadRequest());
        data=input(null);data.put("title","  ");
        mvc.perform(post("/api/products").session(seller).with(csrf()).contentType("application/json").content(body(data))).andExpect(status().isBadRequest());
        Long id=create(null);
        mvc.perform(post("/api/products/"+id+"/publish").session(seller).with(csrf())).andExpect(status().isConflict());
        mvc.perform(get("/api/products").param("page","0")).andExpect(status().isBadRequest());
    }
    @Test void enforcesOwnersAndCsrfOnProductsAndFiles() throws Exception {
        Long file=upload(seller),id=create(file);
        mvc.perform(put("/api/products/"+id).session(other).with(csrf()).contentType("application/json").content(body(input(file)))).andExpect(status().isForbidden());
        mvc.perform(post("/api/products/"+id+"/publish").session(other).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/files/"+file).session(other).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(delete("/api/files/"+file).session(seller).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post("/api/products/"+id+"/publish").session(seller)).andExpect(status().isForbidden());
        mvc.perform(post("/api/products").with(csrf()).contentType("application/json").content(body(input(null)))).andExpect(status().isUnauthorized());
    }
    @Test void offShelfAndRepublishHaveExplicitStateChecks() throws Exception {
        Long id=create(upload(seller));publish(id);
        mvc.perform(post("/api/products/"+id+"/publish").session(seller).with(csrf())).andExpect(status().isConflict());
        mvc.perform(post("/api/products/"+id+"/off-shelf").session(seller).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/products")).andExpect(jsonPath("$.data.total").value(0));publish(id);
        mvc.perform(get("/api/products")).andExpect(jsonPath("$.data.total").value(1));
    }
    @Test void categoryChangesAreAuditedAndDisabledCategoryRetainsHistoricalName() throws Exception {
        Long id=create(upload(seller));publish(id);
        var category=Map.of("name","测试分类","enabled",false,"sortOrder",10,"reason","停用测试");
        mvc.perform(put("/api/admin/categories/"+categoryId).session(other).with(csrf()).contentType("application/json").content(body(category))).andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/categories/"+categoryId).session(admin).with(csrf()).contentType("application/json").content(body(category))).andExpect(status().isOk());
        mvc.perform(get("/api/categories")).andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/api/products/"+id)).andExpect(jsonPath("$.data.categoryName").value("测试分类"));
        mvc.perform(post("/api/products").session(seller).with(csrf()).contentType("application/json").content(body(input(null)))).andExpect(status().isConflict());
        mvc.perform(post("/api/products/"+id+"/off-shelf").session(seller).with(csrf())).andExpect(status().isOk());
        mvc.perform(post("/api/products/"+id+"/publish").session(seller).with(csrf())).andExpect(status().isConflict());
        assertEquals(1,jdbc.queryForObject("select count(*) from admin_operation_logs",Integer.class));
    }
    @Test void blockedItemCannotBeRestoredOrReadPubliclyAndReasonIsRequired() throws Exception {
        Long file=upload(seller),id=create(file);publish(id);
        mvc.perform(post("/api/admin/products/"+id+"/block").session(admin).with(csrf()).contentType("application/json").content(body(Map.of("reason"," ")))).andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/products/"+id+"/block").session(admin).with(csrf()).contentType("application/json").content(body(Map.of("reason","测试违规处置")))).andExpect(status().isOk());
        mvc.perform(get("/api/products/"+id)).andExpect(status().isNotFound());mvc.perform(get("/api/files/"+file)).andExpect(status().isNotFound());
        mvc.perform(post("/api/products/"+id+"/publish").session(seller).with(csrf())).andExpect(status().isConflict());
        mvc.perform(delete("/api/products/"+id).session(seller).with(csrf())).andExpect(status().isConflict());
        mvc.perform(get("/api/admin/products").session(admin).param("status","BLOCKED")).andExpect(jsonPath("$.data.total").value(1));
        assertEquals(1,jdbc.queryForObject("select count(*) from admin_operation_logs where action='BLOCK_PRODUCT'",Integer.class));
    }
    @Test void imageOrderReplacementAndReuseAreSafe() throws Exception {
        Long first=upload(seller),second=upload(seller),id=create(first);
        var data=input(first);data.put("imageIds",List.of(second,first));
        mvc.perform(put("/api/products/"+id).session(seller).with(csrf()).contentType("application/json").content(body(data)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.images[0].id").value(second));
        mvc.perform(post("/api/products").session(seller).with(csrf()).contentType("application/json").content(body(input(first)))).andExpect(status().isConflict());
        data.put("imageIds",List.of(second,second));
        mvc.perform(put("/api/products/"+id).session(seller).with(csrf()).contentType("application/json").content(body(data))).andExpect(status().isBadRequest());
        data.put("imageIds",List.of(second));
        mvc.perform(put("/api/products/"+id).session(seller).with(csrf()).contentType("application/json").content(body(data))).andExpect(status().isOk());
        mvc.perform(delete("/api/files/"+first).session(seller).with(csrf())).andExpect(status().isOk());
        mvc.perform(get("/api/files/"+first).session(seller)).andExpect(status().isNotFound());
    }
    @Test void avatarOwnershipAndFileAccessAreChecked() throws Exception {
        Long file=upload(seller);
        mvc.perform(put("/api/users/me/avatar").session(other).with(csrf()).contentType("application/json").content(body(Map.of("fileId",file)))).andExpect(status().isForbidden());
        mvc.perform(put("/api/users/me/avatar").session(seller).with(csrf()).contentType("application/json").content(body(Map.of("fileId",file)))).andExpect(status().isOk()).andExpect(jsonPath("$.data.avatarUrl").value("/api/files/"+file));
        mvc.perform(get("/api/files/"+file)).andExpect(status().isOk());
        mvc.perform(post("/api/products").session(seller).with(csrf()).contentType("application/json").content(body(input(file)))).andExpect(status().isConflict());
        mvc.perform(put("/api/users/me/avatar").session(seller).with(csrf()).contentType("application/json").content("{\"fileId\":null}")).andExpect(status().isOk());
        mvc.perform(delete("/api/files/"+file).session(seller).with(csrf())).andExpect(status().isOk());
    }
    @Test void rejectsFakeOrOversizedImagesAndPrivateUploads() throws Exception {
        var output=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(8,8,BufferedImage.TYPE_INT_RGB),"png",output);
        mvc.perform(multipart("/api/files").file(new MockMultipartFile("file","broken.png","image/png",Arrays.copyOf(output.toByteArray(),30))).session(seller).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/files").file(new MockMultipartFile("file","fake.png","image/png","not a picture".getBytes())).session(seller).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/files").file(new MockMultipartFile("file","image.svg","image/svg+xml","<svg/>".getBytes())).session(seller).with(csrf())).andExpect(status().isBadRequest());
        mvc.perform(multipart("/api/files").file(new MockMultipartFile("file","huge.png","image/png",new byte[5*1024*1024+1])).session(seller).with(csrf())).andExpect(status().isBadRequest());
        Long file=upload(seller);mvc.perform(get("/api/files/"+file).session(other)).andExpect(status().isNotFound());
        mvc.perform(post("/api/products").session(other).with(csrf()).contentType("application/json").content(body(input(file)))).andExpect(status().isForbidden());
    }
    @Test void reservedSoldBlockedStatesPreventSellerMutation() throws Exception {
        Long file=upload(seller),id=create(file);
        for(Product.Status state:List.of(Product.Status.RESERVED,Product.Status.SOLD,Product.Status.BLOCKED)){
            var p=products.findById(id).orElseThrow();p.status=state;products.saveAndFlush(p);
            mvc.perform(put("/api/products/"+id).session(seller).with(csrf()).contentType("application/json").content(body(input(file)))).andExpect(status().isConflict());
            mvc.perform(delete("/api/products/"+id).session(seller).with(csrf())).andExpect(status().isConflict());
            mvc.perform(post("/api/products/"+id+"/off-shelf").session(seller).with(csrf())).andExpect(status().isConflict());
        }
    }
    @Test void disabledSellerProductsAndImagesAreNotPublic() throws Exception {
        Long file=upload(seller),id=create(file);publish(id);
        var user=users.findById(sellerId).orElseThrow();user.changeStatus(false);users.saveAndFlush(user);
        mvc.perform(get("/api/products")).andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get("/api/products/"+id)).andExpect(status().isNotFound());mvc.perform(get("/api/files/"+file)).andExpect(status().isNotFound());
    }
    @Test void auditFailureRollsBackCategoryAndProductChanges() throws Exception {
        Long id=create(upload(seller));publish(id);
        doThrow(new IllegalStateException("Simulated audit failure")).when(audit).save(any());
        mvc.perform(post("/api/admin/products/"+id+"/block").session(admin).with(csrf()).contentType("application/json").content(body(Map.of("reason","测试事务回滚")))).andExpect(status().isInternalServerError());
        assertEquals(Product.Status.ON_SALE,products.findById(id).orElseThrow().status);
        mvc.perform(put("/api/admin/categories/"+categoryId).session(admin).with(csrf()).contentType("application/json").content(body(Map.of("name","测试分类","enabled",false,"sortOrder",10,"reason","测试事务回滚")))).andExpect(status().isInternalServerError());
        assertTrue(categories.findById(categoryId).orElseThrow().enabled);
        assertEquals(0,jdbc.queryForObject("select count(*) from admin_operation_logs",Integer.class));
    }
}
