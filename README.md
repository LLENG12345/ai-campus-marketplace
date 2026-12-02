# AI 校园二手交易平台

软件体系结构课程项目，按 [五人五轮串行计划](docs/计划2-五人五轮开发分工.md) 开发。当前完成第一、二轮：用户认证、个人中心、商品与图片、分类、基础浏览、用户/商品/分类后台、管理日志及第二轮追加的基础文本私信。高级搜索、收藏、交易、AI、举报、系统通知按后续轮次实现。

## 技术栈

- 后端：Java 17、Spring Boot 4.2.0、Maven Wrapper、Spring Security、JPA、MySQL 8。
- 前端：Vue 3、JavaScript、Vue Router、Pinia、Axios、Element Plus、Vite。
- 身份认证：服务端 Session + HttpOnly Cookie + CSRF；密码使用 BCrypt。

## 首次运行

1. 准备 Java 17、MySQL 8，以及 Node.js `^22.18.0 || >=24.12.0`。确认 `JAVA_HOME` 指向 Java 17。
2. 创建 `marketplace_db`，先检查已有表，依次执行 `backend/database/001_users_and_admin_logs.sql`、`backend/database/002_catalog_and_files.sql`、`backend/database/003_private_messages.sql`。已完成第一轮执行 002、003；已完成原第二轮只执行 003。不要删除已有数据；Hibernate 默认 `ddl-auto=none`。
3. 将 `backend/config/application-local.properties.example` 复制为同目录的 `application-local.properties`，填写本机数据库凭证。该文件已被忽略。也可使用 `DB_HOST`、`DB_PORT`、`DB_NAME`、`DB_USERNAME`、`DB_PASSWORD` 环境变量。

两个终端分别运行：

```powershell
cd backend
.\mvnw.cmd spring-boot:run
```

```powershell
cd frontend
npm ci
npm run dev
```

访问 [首页](http://127.0.0.1:5173/)、[注册](http://127.0.0.1:5173/register)、[登录](http://127.0.0.1:5173/login)、[个人中心](http://127.0.0.1:5173/profile)、[用户管理](http://127.0.0.1:5173/admin/users)、[操作日志](http://127.0.0.1:5173/admin/operation-logs)。后端监听 `8080`，Vite 在 `5173` 代理 `/api`。浏览器统一使用同一个主机名，不要混用 localhost 与 127.0.0.1。

普通账号通过注册页面创建；首个管理员通过显式启用的环境变量初始化，无默认账号密码，具体步骤见 [第一轮交接与验收](docs/第一轮交接与验收.md)。

普通用户和管理员登录成功均进入首页，不再按角色或 redirect 参数自动回跳。从导航进入后台或[私信](http://127.0.0.1:5173/messages)，也可在商品详情卖家头像旁点击私信；会话显示最新消息前 15 字、未读红点及逐条已读回执，采用短轮询自动刷新。

## 验证

```powershell
cd backend
.\mvnw.cmd test
```

保留的 2 项基础测试连接本地配置的 MySQL，仅做连接和上下文检查；业务测试默认使用隔离 H2 `round1_test`、`round2_test`、`private_message_test`。私信测试为 `-Dtest=PrivateMessagesIntegrationTests`。无 MySQL 时可单独运行业务测试；真实 MySQL 复测与人工验收见两轮交接文档。

```powershell
cd frontend
npm run build
```

GitHub Actions 会在独立 MySQL 服务上执行测试、复跑业务测试并构建前端，不使用本地凭证。

## 文档与扩展入口

- [接口规范](docs/第一轮接口规范.md)：响应、错误码、权限、分页和请求字段。
- [数据库与认证 ADR](docs/第一轮数据库与认证ADR.md)：两张表、脚本、Session 决策与失效机制。
- [后续业务契约](docs/后续业务契约.md)：商品、交易状态及约束，仅为契约。
- [交接、人工验收与测试结果](docs/第一轮交接与验收.md)：启动、账号、复用示例、限制及验收证据。
- [工作日志](工作日志.md) 与 [总体规划](docs/项目开发规划.md)。
- [第二轮接口与数据库](docs/第二轮接口与数据库.md)：商品、分类、文件、头像、私信、ER 图和状态约束。
- [第二轮交接与验收](docs/第二轮交接与验收.md)：迁移、端口覆盖、测试及第三轮接入方式。

新增页面为 `/products`、`/products/new`、`/my/products`、`/admin/products`、`/admin/categories`。图片默认存储到被忽略的 `backend/storage/images`，可用 `FILE_STORAGE_DIR` 覆盖。后端端口冲突时设置 `SERVER_PORT=8081`，同时在前端终端设置 `API_PROXY_TARGET=http://127.0.0.1:8081` 后启动。

生产部署需由同源反向代理转发 `/api`，SPA 路由回退到 `index.html`；HTTPS 下设置 `SESSION_COOKIE_SECURE=true`。`npm run preview` 仅预览静态产物，不替代上述 API 代理。
