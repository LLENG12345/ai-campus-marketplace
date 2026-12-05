package com.example.marketplace_backend;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.sql.Connection;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import com.example.marketplace_backend.auth.PlatformUser;
import com.example.marketplace_backend.common.BusinessException;
import com.example.marketplace_backend.file.FileService;
import com.example.marketplace_backend.message.PrivateMessageService;
import com.example.marketplace_backend.user.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.*;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={
    "test.database.expected=round3_test",
    "spring.datasource.url=${ROUND3_TEST_DB_URL:jdbc:h2:mem:round3_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}",
    "app.files.directory=./target/review-fix-test-images",
    "app.files.max-per-user=3", "app.files.max-bytes-per-user=1000",
    "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.example.marketplace_backend.ReviewFixIntegrationTests$SqlSchedule"
})
@ActiveProfiles("test")
@ContextConfiguration(initializers=IsolatedDatabaseInitializer.class)
class ReviewFixIntegrationTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired UserRepository users;
    @Autowired FileService files;
    @Autowired PrivateMessageService messages;
    @Autowired PlatformTransactionManager transactions;
    User low, high;
    boolean mysql;
    static final List<Map<String,Object>> EVIDENCE=new CopyOnWriteArrayList<>();

    public static class SqlSchedule implements org.hibernate.resource.jdbc.spi.StatementInspector {
        static volatile CountDownLatch sendAtUser, openAtConversation;
        static final AtomicBoolean firstShare=new AtomicBoolean();
        static volatile Consumer<String> observe;
        @Override public String inspect(String statement) {
            if (observe != null) observe.accept(statement.toLowerCase(Locale.ROOT));
            if(sendAtUser==null)return statement;
            String sql=statement.toLowerCase(Locale.ROOT);
            if(Thread.currentThread().getName().equals("review-send") && sql.contains("from users ")
                    && sql.contains("for share") && firstShare.compareAndSet(false,true)) {
                sendAtUser.countDown();await(openAtConversation);
            }
            if(Thread.currentThread().getName().equals("review-open") && sql.contains("from private_conversations ")
                    && sql.contains("for update")) openAtConversation.countDown();
            return statement;
        }
    }

    @BeforeEach void setup() throws Exception {
        try(var c=dataSource.getConnection()) {
            assertEquals("round3_test",c.getCatalog().toLowerCase(Locale.ROOT),"Never clear business data");
            mysql=c.getMetaData().getDatabaseProductName().equals("MySQL");
        }
        SqlSchedule.sendAtUser=null;SqlSchedule.openAtConversation=null;
        jdbc.update("update users set avatar_file_id=null");jdbc.update("update products set reserved_trade_id=null");
        for(String table:List.of("trade_status_history","trades","favorites","private_messages","private_conversations",
                "product_images","products","uploaded_files","categories","admin_operation_logs","users"))jdbc.update("delete from "+table);
        low=users.saveAndFlush(new User("fix_low","fix_low@example.test","!not-a-login-password","低编号",User.Role.USER));
        high=users.saveAndFlush(new User("fix_high","fix_high@example.test","!not-a-login-password","高编号",User.Role.USER));
    }
    @AfterEach void clear() {
        SecurityContextHolder.clearContext();
        SqlSchedule.sendAtUser=null;SqlSchedule.openAtConversation=null;SqlSchedule.observe=null;
    }
    @AfterAll static void evidence() throws Exception {
        Files.writeString(Path.of("target/review-fix-evidence.json"),new ObjectMapper().writeValueAsString(Map.of("cases",EVIDENCE)));
    }
    static void await(CountDownLatch latch) {
        try {assertTrue(latch.await(15,TimeUnit.SECONDS),"Controlled start timed out");}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
    }
    void auth(User user) {
        var p=new PlatformUser(user);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(p,"",p.getAuthorities()));
    }
    <T> T as(User user,Callable<T> operation) throws Exception {
        auth(user);try{return operation.call();}finally{SecurityContextHolder.clearContext();}
    }
    <T> List<T> parallel(List<Callable<T>> operations) throws Exception {
        var pool=Executors.newFixedThreadPool(operations.size());var ready=new CountDownLatch(operations.size());var start=new CountDownLatch(1);
        try {
            List<Future<T>> futures=new ArrayList<>();
            for(var operation:operations)futures.add(pool.submit(()->{ready.countDown();await(start);return operation.call();}));
            await(ready);start.countDown();List<T> result=new ArrayList<>();for(var f:futures)result.add(f.get(35,TimeUnit.SECONDS));return result;
        }finally{start.countDown();pool.shutdownNow();}
    }
    Map<String,Object> connection() throws Exception {
        Connection c=DataSourceUtils.getConnection(dataSource);
        try {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());assertFalse(c.getAutoCommit());
            long id;
            try(var s=c.createStatement();var r=s.executeQuery(mysql?"select connection_id()":"select session_id()")){assertTrue(r.next());id=r.getLong(1);}
            return Map.of("id",id,"isolation",c.getTransactionIsolation(),"autoCommit",c.getAutoCommit(),"transactionActive",true);
        }finally{DataSourceUtils.releaseConnection(c,dataSource);}
    }
    <T> T tx(User user,Callable<T> operation) throws Exception {
        return tx(user,TransactionDefinition.ISOLATION_READ_COMMITTED,operation);
    }
    <T> T tx(User user,int isolation,Callable<T> operation) throws Exception {
        var template = new TransactionTemplate(transactions);
        template.setIsolationLevel(isolation);
        return as(user,()->template.execute(s->{
            try{return operation.call();}catch(RuntimeException|Error e){throw e;}catch(Exception e){throw new IllegalStateException(e);}
        }));
    }
    long conversation() throws Exception {return as(high,()->messages.openWithPeer(low.getId()).id());}
    void distinctConnections(Collection<Map<String,Object>> records) {
        assertEquals(2,records.stream().map(m->m.get("id")).distinct().count(),"Independent transactions must use distinct connections");
    }
    byte[] png(boolean large) throws Exception {
        var image=new BufferedImage(large?12:8,large?12:8,BufferedImage.TYPE_INT_RGB);
        if(large){var random=new Random(42);for(int y=0;y<12;y++)for(int x=0;x<12;x++)image.setRGB(x,y,random.nextInt(0x1000000));}
        var bytes=new ByteArrayOutputStream();assertTrue(ImageIO.write(image,"png",bytes));return bytes.toByteArray();
    }
    MockMultipartFile image(byte[] bytes) {return new MockMultipartFile("file","fixture.png","image/png",bytes);}
    void quotaRace(boolean bytesLimit) throws Exception {
        byte[] small=png(false),incoming=png(bytesLimit);
        int initial=bytesLimit?1:2;
        for(int i=0;i<initial;i++)as(low,()->files.upload(image(small)));
        if(bytesLimit){assertTrue(small.length+incoming.length<=1000);assertTrue(small.length+2*incoming.length>1000);}
        else assertTrue(2*small.length+2*incoming.length<=1000);
        var afterPrecheck=new CountDownLatch(2);var connections=new CopyOnWriteArrayList<Map<String,Object>>();
        var atUserLock = new CountDownLatch(2);
        SqlSchedule.observe = statement -> {
            if (statement.contains("from users ") && statement.contains("for update")) {
                try { connections.add(connection()); } catch(Exception e) { throw new IllegalStateException(e); }
                atUserLock.countDown();
                await(atUserLock);
            }
        };
        Callable<Integer> upload=()->as(low,()->{
            var input=new MockMultipartFile("file","fixture.png","image/png",incoming){
                @Override public InputStream getInputStream() throws IOException {
                    assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                    assertFalse(TransactionSynchronizationManager.hasResource(dataSource));
                    afterPrecheck.countDown();await(afterPrecheck);return super.getInputStream();
                }
            };
            try{files.upload(input);return 200;}catch(BusinessException e){assertEquals(413,e.getStatus().value());return 413;}
        });
        var result=parallel(List.of(upload,upload));distinctConnections(connections);
        assertEquals(List.of(200,413),result.stream().sorted().toList());
        assertTrue(connections.stream().allMatch(m->m.get("isolation").equals(Connection.TRANSACTION_READ_COMMITTED)));
        long count=jdbc.queryForObject("select count(*) from uploaded_files where owner_id=? and deleted=false",Long.class,low.getId());
        long bytes=jdbc.queryForObject("select sum(byte_size) from uploaded_files where owner_id=? and deleted=false",Long.class,low.getId());
        assertEquals(initial+1,count);assertTrue(count<=3);assertTrue(bytes<=1000);
        EVIDENCE.add(Map.of("case",bytesLimit?"concurrent byte quota":"concurrent count quota","engine",mysql?"MySQL":"H2",
                "connections",connections,"outcomes",result,"finalCount",count,"finalBytes",bytes));
    }
    @Test void concurrentUploadsEnforceCountQuotaAfterWaitingForUserLock() throws Exception {quotaRace(false);}
    @Test void concurrentUploadsEnforceByteQuotaAfterWaitingForUserLock() throws Exception {quotaRace(true);}

    @Test void concurrentDuplicateSendIsIdempotentAndPeerCanUseSameClientId() throws Exception {
        long id=conversation();var ready=new CountDownLatch(2);var connections=new CopyOnWriteArrayList<Map<String,Object>>();
        Callable<Long> send=()->tx(high,()->{connections.add(connection());ready.countDown();await(ready);return messages.send(id,"同一消息","retry-key").id();});
        var ids=parallel(List.of(send,send));distinctConnections(connections);assertEquals(ids.get(0),ids.get(1));
        long peerMessage=as(low,()->messages.send(id,"另一方消息","retry-key").id());assertNotEquals(ids.get(0),peerMessage);
        assertThrows(BusinessException.class,()->as(high,()->messages.send(id,"冲突内容","retry-key")));
        assertEquals(2,jdbc.queryForObject("select count(*) from private_messages where conversation_id=?",Integer.class,id));
        EVIDENCE.add(Map.of("case","sender scoped concurrent idempotency","engine",mysql?"MySQL":"H2","connections",connections,"duplicateResultIds",ids,"finalCount",2));
    }

    @Test void concurrentFirstOpenAndBidirectionalSendsPreserveSingleConversation() throws Exception {
        var ready=new CountDownLatch(2);var connections=new CopyOnWriteArrayList<Map<String,Object>>();
        Callable<Long> a=()->tx(low,()->{connections.add(connection());ready.countDown();await(ready);return messages.openWithPeer(high.getId()).id();});
        Callable<Long> b=()->tx(high,()->{connections.add(connection());ready.countDown();await(ready);return messages.openWithPeer(low.getId()).id();});
        var ids=parallel(List.of(a,b));distinctConnections(connections);assertEquals(ids.get(0),ids.get(1));
        assertEquals(1,jdbc.queryForObject("select count(*) from private_conversations",Integer.class));
        long id=ids.get(0);
        parallel(List.of(()->as(low,()->messages.send(id,"低到高","direction-key").id()),()->as(high,()->messages.send(id,"高到低","direction-key").id())));
        assertEquals(2,jdbc.queryForObject("select count(*) from private_messages where conversation_id=?",Integer.class,id));
        EVIDENCE.add(Map.of("case","first open and bidirectional send","engine",mysql?"MySQL":"H2","connections",connections,"conversationIds",ids,"finalMessageCount",2));
    }

    @Test void retryAfterEarlierReadUsesLatestMessageAndRespectsCallerRollback() throws Exception {
        long id = conversation();
        var earlierRead = new CountDownLatch(1);
        var otherCommitted = new CountDownLatch(1);
        var connections = new CopyOnWriteArrayList<Map<String,Object>>();
        var ids = parallel(List.of(
            () -> tx(high, () -> {
                connections.add(connection());
                assertEquals(0, messageCount(id));
                earlierRead.countDown();
                await(otherCommitted);
                return messages.send(id, "相同内容", "outer-retry-key").id();
            }),
            () -> {
                await(earlierRead);
                long saved = tx(high, () -> {
                    connections.add(connection());
                    return messages.send(id, "相同内容", "outer-retry-key").id();
                });
                otherCommitted.countDown();
                return saved;
            }
        ));
        distinctConnections(connections);
        assertEquals(ids.get(0), ids.get(1));
        assertEquals(1, messageCount(id));
        assertThrows(IllegalTransactionStateException.class,
                () -> tx(high, TransactionDefinition.ISOLATION_REPEATABLE_READ, () -> {
                    assertEquals(1, messageCount(id));
                    return messages.send(id, "相同内容", "outer-retry-key");
                }));
        assertThrows(IllegalStateException.class, () -> tx(high, () -> {
            messages.send(id, "应随外层事务回滚", "rollback-key");
            assertEquals(2, messageCount(id));
            throw new IllegalStateException("Rollback the caller");
        }));
        assertEquals(1, messageCount(id));
        assertEquals(ids.get(0), jdbc.queryForObject(
                "select last_message_id from private_conversations where id=?", Long.class, id));
        EVIDENCE.add(Map.of("case","message retry after caller read and transactional rollback",
                "engine",mysql?"MySQL":"H2","connections",connections,"ids",ids,
                "incompatibleRrRejected",true,"finalCount",1));
    }

    private int messageCount(long conversationId) {
        return jdbc.queryForObject("select count(*) from private_messages where conversation_id=?",
                Integer.class, conversationId);
    }

    @Test void mysqlOpenAndSendUseConsistentUserThenConversationLocks() throws Exception {
        Assumptions.assumeTrue(mysql,"MySQL FOR SHARE lock interleaving");long id=conversation();
        SqlSchedule.sendAtUser=new CountDownLatch(1);SqlSchedule.openAtConversation=new CountDownLatch(1);SqlSchedule.firstShare.set(false);
        var connections=new CopyOnWriteArrayList<Map<String,Object>>();
        parallel(List.of(
            ()->{Thread.currentThread().setName("review-send");return tx(high,()->{connections.add(connection());return messages.send(id,"并发打开期间发送","open-send-key").id();});},
            ()->{Thread.currentThread().setName("review-open");await(SqlSchedule.sendAtUser);return tx(high,()->{connections.add(connection());return messages.openWithPeer(low.getId()).id();});}
        ));
        distinctConnections(connections);assertTrue(SqlSchedule.firstShare.get());assertEquals(0,SqlSchedule.openAtConversation.getCount());
        assertEquals(1,jdbc.queryForObject("select count(*) from private_messages where conversation_id=?",Integer.class,id));
        EVIDENCE.add(Map.of("case","controlled open versus send lock order","engine","MySQL","connections",connections,"finalMessageCount",1,"bothSucceeded",true));
    }

    void migrate() throws Exception {
        try(var c=dataSource.getConnection()){ScriptUtils.executeSqlScript(c,new FileSystemResource("database/007_message_idempotency_and_trade_status_index.sql"));}
    }
    @Test void mysqlUpgradeFromOldUniqueKeyPreservesMessagesAndIsRepeatable() throws Exception {
        Assumptions.assumeTrue(mysql,"Real MySQL upgrade DDL");long id=conversation();long oldId=as(low,()->messages.send(id,"升级前历史","upgrade-key").id());
        jdbc.execute("ALTER TABLE private_messages DROP INDEX uk_private_message_client, ADD CONSTRAINT uk_private_message_client UNIQUE(conversation_id,client_id)");
        try {
            migrate();migrate();
            assertEquals("conversation_id,sender_id,client_id",jdbc.queryForObject("select group_concat(column_name order by seq_in_index) from information_schema.statistics where table_schema=database() and table_name='private_messages' and index_name='uk_private_message_client'",String.class));
            assertEquals("升级前历史",jdbc.queryForObject("select content from private_messages where id=?",String.class,oldId));
            as(high,()->messages.send(id,"升级后另一方","upgrade-key"));
            assertEquals(2,jdbc.queryForObject("select count(*) from private_messages where conversation_id=?",Integer.class,id));
            String plan=jdbc.queryForList("explain select count(*) from trades where status='COMPLETED'").toString();
            assertTrue(plan.contains("idx_trade_status"));
            EVIDENCE.add(Map.of("case","007 old schema upgrade preserves history and can replay","engine","MySQL","historicalMessageId",oldId,"finalMessageCount",2,"explainCompletedCount",plan));
        }finally{migrate();}
    }
}
