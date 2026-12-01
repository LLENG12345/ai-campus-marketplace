# 第一轮数据库与认证 ADR

## 初始化和数据边界

保留现有 `application.properties` 的环境变量、本地配置导入及 `ddl-auto=none`；不在应用启动时自动建表或执行 SQL。当前脚本只有 `backend/database/001_users_and_admin_logs.sql`，后续轮次从 `002_...sql` 继续。

先连接目标数据库并检查：

```sql
SELECT DATABASE(), VERSION();
SHOW TABLES;
-- 若已经存在同名表，分别 SHOW CREATE TABLE users / admin_operation_logs 核对字段。
```

首次安装由数据库管理员创建库：

```sql
CREATE DATABASE marketplace_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

在 `backend/` 打开终端，运行 `mysql --default-character-set=utf8mb4 -u root -p marketplace_db`，在客户端执行：

```sql
SOURCE database/001_users_and_admin_logs.sql;
SHOW TABLES;
```

脚本使用 `CREATE TABLE IF NOT EXISTS`，可重复执行，不含 DROP、TRUNCATE、用户凭证或已有账号更新。已有表结构不一致时应先审查增量迁移；`IF NOT EXISTS` 不负责修复旧结构，禁止用删表替代迁移。字符集为 utf8mb4，账号唯一比较不区分大小写；用户名限制 ASCII，邮箱归一化为小写。数据库用户只需目标库的必要权限。

## users

| 字段 | MySQL 类型 | 约束及用途 |
| --- | --- | --- |
| id | BIGINT | 自增主键 |
| username | VARCHAR(32) | 非空、唯一，登录标识 |
| email | VARCHAR(254) | 非空、唯一 |
| password_hash | VARCHAR(100) | 非空，仅保存 BCrypt 哈希 |
| nickname | VARCHAR(40) | 非空 |
| school / contact | VARCHAR(100) | 非空，默认空串；联系方式不对其他普通用户公开 |
| role | VARCHAR(16) | USER / ADMIN，默认 USER，CHECK 约束 |
| enabled | BOOLEAN | 默认 true |
| session_version | BIGINT | 默认 0；禁用或改密码时递增，使各设备旧会话失效 |
| created_at / updated_at | TIMESTAMP(6) | 非空，由 JPA 生命周期设置；created_at 不更新 |

`session_version` 是本轮会话撤销所需字段。它不是资料修改时间，修改昵称不会迫使其他设备退出。普通注册固定 USER；请求 DTO 不接受 role/enabled。

## admin_operation_logs

| 字段 | MySQL 类型 | 约束及用途 |
| --- | --- | --- |
| id | BIGINT | 自增主键 |
| admin_id | BIGINT | 非空，外键 users.id，不级联删除 |
| action | VARCHAR(40) | 非空，如 DISABLE_USER |
| target_type | VARCHAR(40) | 非空，如 USER；后续可用 PRODUCT / CATEGORY / REPORT |
| target_id | BIGINT | 非空，业务对象 ID |
| reason | VARCHAR(255) | 非空，必填原因 |
| created_at | TIMESTAMP(6) | 非空，写入时的 UTC 时间 |

索引：`(created_at,id)` 支持按时间追溯；`(target_type,target_id)` 支持后续按对象追溯。target_id 不建用户外键，因为同一张日志表要记录不同业务实体。只提供新增服务和分页查询，没有日志修改删除 API。

状态更新通过用户行的悲观写锁串行处理，禁用/恢复与日志在一个事务内完成，避免重复状态操作和日志不一致。密码与资料更新同样锁定用户行，避免覆盖同时发生的会话版本更新。

## ADR-001：认证与基础架构

状态：采用，2026-12-01。

**选择 Session 而非 JWT。** 当前是同源代理的课程单体应用，需要退出、禁用与改密码后明确撤销身份。Session 由服务端掌握，框架直接提供会话与固定攻击防护；JWT 的刷新令牌、撤销列表与多端状态管理会增加当前不需要的代码。Cookie 为 HttpOnly、SameSite=Lax，30 分钟无操作过期；HTTPS 部署必须设置 Secure。

**选择 Spring Security。** 使用 DaoAuthenticationProvider、BCryptPasswordEncoder、SecurityContextRepository、ChangeSessionIdAuthenticationStrategy、CsrfAuthenticationStrategy 与框架 logout，复用成熟能力。JSON 登录 Controller 只负责调用认证管理器、执行 Session 策略并显式保存 SecurityContext；不自行解析 Cookie、不把角色放在客户端作为授权依据。

CSRF 使用 Session 仓库和默认掩码令牌，请求通过 `/auth/csrf` 获取，无需让 JavaScript 读取会话 Cookie。所有写接口包括注册/登录/退出都保留 CSRF，API 不开放跨域放行。开发用 Vite 代理，部署用同源反向代理。

**身份失效。** Session 中的 PlatformUser 保存 userId 与 sessionVersion，安全过滤器在每次请求读取数据库并验证 enabled/version。禁用和改密码递增版本，因此恢复后仍然拒绝旧版本身份；失效时销毁当前 Session 并返回 JSON 401。无需维护全设备会话注册表或引入 Redis。前端收到 401 清空内存身份，受保护页面回到登录页；403 提示权限或令牌错误，不自动重试写操作。

**模块化单体与分层。** auth/user/admin/common/config 位于同一个 Spring Boot 应用，Controller 校验边界并调用具体 Service，Repository 处理持久化。单一实现不增加 Service 接口层。后续模块直接使用公共 DTO、CurrentUser 与 AdminLogService，业务事务由实际业务 Service 持有。

**优点与局限。** 实现短、可撤销、适合五人顺序接手；代价是每次已登录请求增加一次用户查询，Session 仅存在单进程内存、重启需重新登录。当前不实现多实例共享会话，也不增加 Redis、微服务或复杂 RBAC。如未来需要横向部署，可评估 Spring Session；如接入移动端或第三方 API，再单独评估令牌方案。本轮没有登录频率限制、邮箱验证和密码找回，面向课程本地演示；这些需在公开运营前按实际需求补齐。
