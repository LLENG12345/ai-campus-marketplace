package com.example.marketplace_backend;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import javax.sql.DataSource;
import com.example.marketplace_backend.admin.AdminUserService;
import com.example.marketplace_backend.auth.PlatformUser;
import com.example.marketplace_backend.category.*;
import com.example.marketplace_backend.common.BusinessException;
import com.example.marketplace_backend.favorite.FavoriteService;
import com.example.marketplace_backend.file.FileService;
import com.example.marketplace_backend.message.PrivateMessageService;
import com.example.marketplace_backend.product.*;
import com.example.marketplace_backend.trade.TradeService;
import com.example.marketplace_backend.user.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
    "test.database.expected=round3_test",
    "spring.datasource.url=${ROUND3_TEST_DB_URL:jdbc:h2:mem:round3_test;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE}",
    "app.files.directory=./target/deadlock-regression-test-images",
    "spring.jpa.properties.hibernate.session_factory.statement_inspector=com.example.marketplace_backend.DeadlockRegressionIntegrationTests$LockTrace"
})
@ActiveProfiles("test")
@ContextConfiguration(initializers = IsolatedDatabaseInitializer.class)
class DeadlockRegressionIntegrationTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;
    @Autowired UserRepository users;
    @Autowired CategoryRepository categories;
    @Autowired FileService files;
    @Autowired ProductService products;
    @Autowired FavoriteService favorites;
    @Autowired PrivateMessageService messages;
    @Autowired TradeService trades;
    @Autowired AdminUserService adminUsers;
    @Autowired UserService profiles;
    @Autowired PlatformTransactionManager transactions;

    User admin, u1, u2, u3, u4;
    Long categoryId;
    boolean mysql;

    public static class LockTrace implements org.hibernate.resource.jdbc.spi.StatementInspector {
        static volatile boolean recording;
        static final List<String> STATEMENTS = new CopyOnWriteArrayList<>();
        static volatile String barrierPrefix;
        static volatile CountDownLatch barrier;
        static volatile Consumer<String> schedule;

        static void reset() {
            recording = false;
            STATEMENTS.clear();
            barrierPrefix = null;
            barrier = null;
            schedule = null;
        }

        static void startRecording() {
            STATEMENTS.clear();
            recording = true;
        }

        static void armInsertBarrier(String table, int parties) {
            barrierPrefix = "insert into " + table.toLowerCase(Locale.ROOT);
            barrier = new CountDownLatch(parties);
        }

        @Override
        public String inspect(String statement) {
            String normalized = statement.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
            if (recording) {
                STATEMENTS.add(normalized);
            }
            var callback = schedule;
            if (callback != null) callback.accept(normalized);
            String target = barrierPrefix;
            CountDownLatch latch = barrier;
            if (target != null && latch != null && normalized.startsWith(target)) {
                latch.countDown();
                await(latch);
            }
            return statement;
        }
    }

    @BeforeEach
    void setup() throws Exception {
        try (var c = dataSource.getConnection()) {
            assertEquals("round3_test", c.getCatalog().toLowerCase(Locale.ROOT), "Never clear business data");
            mysql = c.getMetaData().getDatabaseProductName().equals("MySQL");
        }
        LockTrace.reset();
        jdbc.update("update users set avatar_file_id=null");
        jdbc.update("update products set reserved_trade_id=null");
        for (String table : List.of("trade_status_history", "trades", "favorites", "private_messages",
                "private_conversations", "product_images", "products", "uploaded_files",
                "categories", "admin_operation_logs", "users")) {
            jdbc.update("delete from " + table);
        }
        // Admin gets the lowest ID so adminId < targetId exercises ascending user-lock ordering.
        admin = users.saveAndFlush(new User("dl_admin", "dl_admin@example.test", "!not-a-login-password", "管理员", User.Role.ADMIN));
        u1 = users.saveAndFlush(new User("dl_u1", "dl_u1@example.test", "!not-a-login-password", "用户1", User.Role.USER));
        u2 = users.saveAndFlush(new User("dl_u2", "dl_u2@example.test", "!not-a-login-password", "用户2", User.Role.USER));
        u3 = users.saveAndFlush(new User("dl_u3", "dl_u3@example.test", "!not-a-login-password", "用户3", User.Role.USER));
        u4 = users.saveAndFlush(new User("dl_u4", "dl_u4@example.test", "!not-a-login-password", "用户4", User.Role.USER));
        categoryId = categories.saveAndFlush(new Category("死锁回归分类", 10)).id;
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        LockTrace.reset();
    }

    static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(15, TimeUnit.SECONDS), "Concurrent barrier timed out (possible deadlock)");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private <T> T as(User user, Callable<T> action) throws Exception {
        var principal = new PlatformUser(user);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, "", principal.getAuthorities()));
        try {
            return action.call();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private <T> List<T> parallel(List<Callable<T>> tasks) throws Exception {
        var pool = Executors.newFixedThreadPool(tasks.size());
        var ready = new CountDownLatch(tasks.size());
        var start = new CountDownLatch(1);
        try {
            List<Future<T>> futures = new ArrayList<>();
            for (var task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    await(start);
                    return task.call();
                }));
            }
            await(ready);
            start.countDown();
            List<T> results = new ArrayList<>();
            for (var future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            start.countDown();
            pool.shutdownNow();
        }
    }

    private Long publishProduct(User seller, String title) throws Exception {
        Long fileId = upload(seller);
        Long productId = as(seller, () -> products.create(productInput(title, fileId)).id());
        as(seller, () -> products.action(productId, "publish"));
        return productId;
    }

    private Long upload(User seller) throws Exception {
        var bytes = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB), "png", bytes));
        return as(seller, () -> files.upload(
                new MockMultipartFile("file", "p.png", "image/png", bytes.toByteArray())).id());
    }

    private ProductService.Input productInput(String title, Long fileId) {
        return new ProductService.Input(
                title, "并发回归测试商品", categoryId, new BigDecimal("88.00"), new BigDecimal("120.00"),
                Product.Condition.LIKE_NEW, "东区宿舍", List.of(fileId));
    }

    private static boolean hasLockingSelectOn(String table) {
        return LockTrace.STATEMENTS.stream().anyMatch(sql ->
                sql.startsWith("select ") && sql.contains(" from " + table + " ")
                        && (sql.contains(" for update") || sql.contains(" for share")));
    }

    // H2Dialect emulates PESSIMISTIC_READ as "for update", while MySQL emits "for share".
    private boolean isSharedLock(String sql) {
        return mysql ? sql.contains(" for share") : (sql.contains(" for share") || sql.contains(" for update"));
    }

    @Test
    void concurrentSendsInUnrelatedConversationsAvoidGapLockDeadlock() throws Exception {
        long c1 = as(u1, () -> messages.openWithPeer(u2.getId()).id());
        long c2 = as(u3, () -> messages.openWithPeer(u4.getId()).id());

        LockTrace.startRecording();
        LockTrace.armInsertBarrier("private_messages", 2);
        List<Long> ids = parallel(List.of(
                () -> as(u1, () -> messages.send(c1, "会话1首条消息", "c1-k1").id()),
                () -> as(u3, () -> messages.send(c2, "会话2首条消息", "c2-k1").id())
        ));
        assertEquals(2, new HashSet<>(ids).size());
        assertEquals(2, jdbc.queryForObject("select count(*) from private_messages", Integer.class));
        assertFalse(hasLockingSelectOn("private_messages"),
                "Pre-insert idempotency lookup must not acquire a gap lock on private_messages");

        // Same-conversation duplicate send outside an outer transaction remains idempotent.
        LockTrace.reset();
        List<Long> dupIds = parallel(List.of(
                () -> as(u1, () -> messages.send(c1, "幂等消息", "dup-no-outer-tx").id()),
                () -> as(u1, () -> messages.send(c1, "幂等消息", "dup-no-outer-tx").id())
        ));
        assertEquals(dupIds.get(0), dupIds.get(1));
    }

    @Test
    void concurrentFavoritesByDistinctUsersAvoidGapLockDeadlock() throws Exception {
        Long p1 = publishProduct(u1, "并发收藏商品一");
        Long p2 = publishProduct(u4, "并发收藏商品二");

        // Disjoint sellers allow both threads to reach the insert barrier simultaneously on both H2 and MySQL.
        LockTrace.startRecording();
        LockTrace.armInsertBarrier("favorites", 2);
        List<FavoriteService.State> states = parallel(List.of(
                () -> as(u2, () -> favorites.add(p1)),
                () -> as(u3, () -> favorites.add(p2))
        ));
        assertTrue(states.stream().allMatch(FavoriteService.State::favorited));
        assertEquals(2, jdbc.queryForObject("select count(*) from favorites", Integer.class));
        assertFalse(hasLockingSelectOn("favorites"),
                "Pre-insert favorite lookup must not acquire a gap lock on favorites");

        // On real MySQL (true FOR SHARE support), two distinct users can also favorite the exact same product simultaneously.
        if (mysql) {
            LockTrace.reset();
            LockTrace.startRecording();
            LockTrace.armInsertBarrier("favorites", 2);
            List<FavoriteService.State> sameProduct = parallel(List.of(
                    () -> as(u3, () -> favorites.add(p1)),
                    () -> as(u4, () -> favorites.add(p1))
            ));
            assertTrue(sameProduct.stream().allMatch(FavoriteService.State::favorited));
            assertEquals(3, jdbc.queryForObject("select count(*) from favorites where product_id=?", Integer.class, p1));
        }

        // Same-user concurrent favorite stays idempotent.
        LockTrace.reset();
        List<FavoriteService.State> sameUser = parallel(List.of(
                () -> as(admin, () -> favorites.add(p1)),
                () -> as(admin, () -> favorites.add(p1))
        ));
        assertTrue(sameUser.stream().allMatch(FavoriteService.State::favorited));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from favorites where user_id=? and product_id=?", Integer.class, admin.getId(), p1));
    }

    @Test
    void concurrentFirstOpenByUnrelatedPairsAvoidsGapLockAndLocksBothUsersFirst() throws Exception {
        LockTrace.startRecording();
        LockTrace.armInsertBarrier("private_conversations", 2);
        List<Long> ids = parallel(List.of(
                () -> as(u1, () -> messages.openWithPeer(u2.getId()).id()),
                () -> as(u3, () -> messages.openWithPeer(u4.getId()).id())
        ));
        assertEquals(2, new HashSet<>(ids).size());
        assertEquals(2, jdbc.queryForObject("select count(*) from private_conversations", Integer.class));
        assertFalse(hasLockingSelectOn("private_conversations"),
                "First conversation creation must not gap-lock uk_private_conversation_pair");

        // Verify single-thread openWithPeer (me < peer) locks both users before touching private_conversations.
        LockTrace.reset();
        LockTrace.startRecording();
        as(u1, () -> messages.openWithPeer(u3.getId()).id());
        int firstUserLockIdx = -1, secondUserLockIdx = -1, convSelectIdx = -1;
        for (int i = 0; i < LockTrace.STATEMENTS.size(); i++) {
            String sql = LockTrace.STATEMENTS.get(i);
            if (firstUserLockIdx < 0 && sql.contains(" from users ") && sql.contains(" for update")) {
                firstUserLockIdx = i;
            } else if (firstUserLockIdx >= 0 && secondUserLockIdx < 0 && sql.contains(" from users ") && isSharedLock(sql)) {
                secondUserLockIdx = i;
            }
            if (convSelectIdx < 0 && sql.contains(" from private_conversations ")) {
                convSelectIdx = i;
            }
        }
        assertTrue(firstUserLockIdx >= 0 && secondUserLockIdx > firstUserLockIdx && convSelectIdx > secondUserLockIdx,
                "openWithPeer must acquire users(low) [X] then users(high) [S] before querying private_conversations: "
                        + LockTrace.STATEMENTS);
    }

    @Test
    void concurrentTradeAppliesOnDistinctProductsAvoidGapLockDeadlock() throws Exception {
        // Use distinct sellers (u1, u4) so H2's FOR UPDATE emulation for findForShare does not serialize both threads.
        Long p1 = publishProduct(u1, "商品一");
        Long p2 = publishProduct(u4, "商品二");

        LockTrace.startRecording();
        LockTrace.armInsertBarrier("trades", 2);
        List<TradeService.View> views = parallel(List.of(
                () -> as(u2, () -> trades.apply(p1, "想买商品一")),
                () -> as(u3, () -> trades.apply(p2, "想买商品二"))
        ));
        assertEquals(2, views.size());
        assertEquals(2, jdbc.queryForObject("select count(*) from trades", Integer.class));
        assertFalse(hasLockingSelectOn("trades"),
                "activeForBuyer must not acquire a gap lock on trades before insert");

        // Same buyer concurrently applying twice to the same product still enforces single active application.
        LockTrace.reset();
        List<Integer> statuses = parallel(List.of(
                () -> {
                    try { as(u3, () -> trades.apply(p1, "重复1")); return 200; }
                    catch (BusinessException ex) { return ex.getStatus().value(); }
                },
                () -> {
                    try { as(u3, () -> trades.apply(p1, "重复2")); return 200; }
                    catch (BusinessException ex) { return ex.getStatus().value(); }
                }
        ));
        assertEquals(List.of(200, 409), statuses.stream().sorted().toList());
    }

    @Test
    void adminStatusChangeLocksUsersInAscendingOrderAndDoesNotDeadlockWithOpenWithPeer() throws Exception {
        assertTrue(admin.getId() < u2.getId());

        LockTrace.startRecording();
        as(admin, () -> { adminUsers.changeStatus(u2.getId(), false, "违规停用"); return null; });
        int adminShareIdx = -1, targetUpdateIdx = -1, logInsertIdx = -1;
        for (int i = 0; i < LockTrace.STATEMENTS.size(); i++) {
            String sql = LockTrace.STATEMENTS.get(i);
            if (adminShareIdx < 0 && sql.contains(" from users ") && isSharedLock(sql)) {
                adminShareIdx = i;
            } else if (adminShareIdx >= 0 && targetUpdateIdx < 0 && sql.contains(" from users ") && sql.contains(" for update")) {
                targetUpdateIdx = i;
            }
            if (logInsertIdx < 0 && sql.startsWith("insert into admin_operation_logs")) {
                logInsertIdx = i;
            }
        }
        assertTrue(adminShareIdx >= 0 && targetUpdateIdx > adminShareIdx && logInsertIdx > targetUpdateIdx,
                "AdminUserService.changeStatus must lock admin [S] before target [X] when adminId < targetId: "
                        + LockTrace.STATEMENTS);

        // Concurrent admin enable + admin opening conversation with target must never AB-BA deadlock.
        LockTrace.reset();
        List<String> outcomes = parallel(List.of(
                () -> { as(admin, () -> { adminUsers.changeStatus(u2.getId(), true, "恢复正常"); return null; }); return "enabled"; },
                () -> {
                    try { as(admin, () -> messages.openWithPeer(u2.getId())); return "opened"; }
                    catch (BusinessException ex) { return "conflict:" + ex.getStatus().value(); }
                }
        ));
        assertTrue(outcomes.contains("enabled"));
    }

    @Test
    void tradeConversationConcurrentOpenAndBuyerCancelAscendingUserLock() throws Exception {
        assertTrue(u1.getId() < u2.getId());
        Long p1 = publishProduct(u1, "线下交易商品");
        Long tradeId = as(u2, () -> trades.apply(p1, "明天自提").id());
        as(u1, () -> trades.accept(tradeId));

        // Concurrent trade conversation open by seller and buyer produces exactly one conversation.
        List<Long> convIds = parallel(List.of(
                () -> as(u1, () -> trades.conversation(tradeId).id()),
                () -> as(u2, () -> trades.conversation(tradeId).id())
        ));
        assertEquals(convIds.get(0), convIds.get(1));
        assertEquals(1, jdbc.queryForObject("select count(*) from private_conversations", Integer.class));

        // Buyer (u2 > u1) cancelling ACCEPTED trade must lock both users in ascending order before releaseForTrade.
        LockTrace.startRecording();
        var cancelled = as(u2, () -> trades.cancel(tradeId, "时间冲突"));
        assertEquals("CANCELLED", cancelled.status().name());
        assertEquals("ON_SALE", cancelled.productStatus().name());
        long userLockCount = LockTrace.STATEMENTS.stream()
                .filter(sql -> sql.contains(" from users ") && isSharedLock(sql))
                .count();
        assertTrue(userLockCount >= 2,
                "Expected both users locked in ascending order before releaseForTrade: " + LockTrace.STATEMENTS);
    }

    @Test
    void mysqlAcceptAndContactOnCompetingApplicationBothCommit() throws Exception {
        Assumptions.assumeTrue(mysql, "MySQL trade shared locks");
        long product = publishProduct(u1, "接受与联系竞争");
        long chosen = as(u2, () -> trades.apply(product, "申请一").id());
        long other = as(u3, () -> trades.apply(product, "申请二").id());
        var contactHasTrade = new CountDownLatch(1);
        var acceptAtOtherTrade = new CountDownLatch(1);
        var connections = new ConcurrentHashMap<String, Long>();
        LockTrace.schedule = sql -> {
            String worker = Thread.currentThread().getName();
            if (worker.equals("contact") && sql.contains("from users ") && sql.contains("for update")) {
                connections.put(worker, mysqlConnectionId());
                contactHasTrade.countDown();
                await(acceptAtOtherTrade);
            }
            if (worker.equals("accept") && sql.contains("from trades ") && sql.contains("order by")
                    && sql.contains("for update")) {
                connections.put(worker, mysqlConnectionId());
                acceptAtOtherTrade.countDown();
            }
        };
        parallel(List.of(
                () -> {Thread.currentThread().setName("contact");return as(u3, () -> trades.conversation(other).id());},
                () -> {Thread.currentThread().setName("accept");await(contactHasTrade);return as(u1, () -> trades.accept(chosen).id());}
        ));
        assertEquals(2, new HashSet<>(connections.values()).size());
        assertEquals(chosen, jdbc.queryForObject("select reserved_trade_id from products where id=?",Long.class,product));
        assertEquals(List.of("ACCEPTED", "REJECTED"),
                jdbc.queryForList("select status from trades where product_id=? order by id",String.class,product));
        assertEquals(1, jdbc.queryForObject("select count(*) from private_conversations", Integer.class));
        assertEquals(4, jdbc.queryForObject("select count(*) from trade_status_history where trade_id in (?,?)",
                Integer.class,chosen,other));
    }

    @Test
    void mysqlCancelTakesCategoryBeforeUsersWhileProductCreateAndProfileUpdateRun() throws Exception {
        Assumptions.assumeTrue(mysql, "MySQL FK shared locks and record queueing");
        long product = publishProduct(u1, "取消与发布竞争");
        long spare = upload(u1);
        long accepted = as(u2, () -> trades.apply(product, "线下交付").id());
        as(u1, () -> trades.accept(accepted));
        var beforeSecondUser = new CountDownLatch(1);
        var otherWorkersAtSql = new CountDownLatch(2);
        var cancelStatements = new CopyOnWriteArrayList<String>();
        var connections = new ConcurrentHashMap<String, Long>();
        LockTrace.schedule = sql -> {
            String worker = Thread.currentThread().getName();
            if (worker.equals("cancel")) {
                cancelStatements.add(sql);
                if (sql.contains("from users ") && sql.contains("for share")
                        && cancelStatements.stream().filter(s -> s.contains("from users ") && s.contains("for share")).count() == 2) {
                    connections.put(worker, mysqlConnectionId());
                    beforeSecondUser.countDown();
                    await(otherWorkersAtSql);
                }
            } else if ((worker.equals("profile") && sql.contains("from users ") && sql.contains("for update"))
                    || (worker.equals("create") && sql.contains("from categories ") && sql.contains("for update"))) {
                connections.put(worker, mysqlConnectionId());
                otherWorkersAtSql.countDown();
            }
        };
        parallel(List.of(
                () -> {Thread.currentThread().setName("cancel");return as(u2, () -> trades.cancel(accepted,"时间冲突"));},
                () -> {Thread.currentThread().setName("profile");await(beforeSecondUser);
                    return as(u1, () -> profiles.update(u1.getId(),new UserRequests.Profile("并发资料更新",null,null)));},
                () -> {Thread.currentThread().setName("create");await(beforeSecondUser);
                    return as(u1, () -> products.create(productInput("分类内新商品",spare)));}));
        int category = findLock(cancelStatements,"categories"), user = findLock(cancelStatements,"users");
        assertTrue(category >= 0 && category < user, "Cancellation must lock its category before users");
        assertEquals(3, new HashSet<>(connections.values()).size());
        assertEquals("CANCELLED",jdbc.queryForObject("select status from trades where id=?", String.class,accepted));
        assertEquals("ON_SALE",jdbc.queryForObject("select status from products where id=?", String.class,product));
        assertNull(jdbc.queryForObject("select reserved_trade_id from products where id=?", Long.class,product));
        assertEquals(2,jdbc.queryForObject("select count(*) from products where seller_id=?",Integer.class,u1.getId()));
        assertEquals("并发资料更新",jdbc.queryForObject("select nickname from users where id=?",String.class,u1.getId()));
    }

    @Test
    void mysqlEmptyUnfavoriteDoesNotBlockAnotherUserBeforeCommit() throws Exception {
        Assumptions.assumeTrue(mysql, "MySQL unique-index gap locks");
        long product = publishProduct(u1, "收藏空删隔离");
        var removed = new CountDownLatch(1);
        var inserted = new CountDownLatch(1);
        var connections = new ConcurrentHashMap<String, Long>();
        LockTrace.schedule = sql -> {
            if (Thread.currentThread().getName().equals("favorite-add") && sql.startsWith("insert into favorites")) {
                connections.put("favorite-add", mysqlConnectionId());
            }
        };
        parallel(List.of(
                () -> as(u2, () -> new TransactionTemplate(transactions).execute(tx -> {
                    connections.put("favorite-remove", mysqlConnectionId());
                    var result = favorites.remove(product);
                    removed.countDown();
                    await(inserted);
                    return result;
                })),
                () -> {
                    Thread.currentThread().setName("favorite-add");
                    await(removed);
                    try {return as(u3, () -> favorites.add(product));} finally {inserted.countDown();}
                }));
        assertEquals(2, new HashSet<>(connections.values()).size());
        assertEquals(List.of(u3.getId()),jdbc.queryForList(
                "select user_id from favorites where product_id=?",Long.class,product));
        assertFalse(as(u3, () -> favorites.remove(product)).favorited());
        assertEquals(0,jdbc.queryForObject("select count(*) from favorites where product_id=?",Integer.class,product));
    }

    private long mysqlConnectionId() {
        var connection = DataSourceUtils.getConnection(dataSource);
        try (var statement = connection.createStatement(); var result = statement.executeQuery("select connection_id()")) {
            assertFalse(connection.getAutoCommit());
            assertTrue(result.next());
            return result.getLong(1);
        } catch (java.sql.SQLException ex) {
            throw new IllegalStateException(ex);
        } finally {
            DataSourceUtils.releaseConnection(connection,dataSource);
        }
    }

    private static int findLock(List<String> statements,String table) {
        for (int i=0;i<statements.size();i++) {
            String sql=statements.get(i);
            if (sql.contains("from " + table + " ") && sql.contains("for share")) return i;
        }
        return -1;
    }
}
