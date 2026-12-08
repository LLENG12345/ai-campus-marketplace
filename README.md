# AI 校园二手交易平台

按[五人五轮串行计划](docs/计划2-五人五轮开发分工.md)开发，五轮全部完成。

已包含：认证与用户/后台、商品/分类/图片、基础文本私信、搜索收藏、完整交易/快照/历史与并发一致性、管理员违规全联动、只读交易后台与概览、三项 AI（智能分类/描述生成/风险预检）及调用日志与降级、**站内通知与商品举报闭环**。P0 不依赖 AI 可独立运行；P1（三项 AI、举报、通知）已实现，AI 故障有降级路径。

## 当前文档

- [第五轮交接与验收](docs/第五轮交接与验收.md)：环境、命令、迁移、验收步骤与已知限制。
- [第五轮通知与举报](docs/第五轮通知与举报.md)：通知/举报接口、数据库、交易接入点与闭环流程。
- [第五轮架构评估汇总](docs/第五轮架构评估汇总.md)：安全/可靠性/性能/可修改性/可扩展性/可测试性/一致性证据汇总。
- [第五轮部署说明](docs/第五轮部署说明.md)：独立配置演练、建库、启动与验收清单。
- 前四轮文档：第四轮 AI（[架构与接口](docs/第四轮AI架构与接口.md)、[测试与效果](docs/第四轮测试与效果评估.md)、[交接](docs/第四轮交接与验收.md)、[ADR-006](docs/ADR-006-AI供应商抽象与降级.md)）；第三轮 P0（[最终验收](docs/第三轮最终验收报告.md)、[完整接口](docs/第三轮完整接口.md)、[数据库/ER/状态/时序](docs/第三轮数据库与状态图.md)、[ADR-005](docs/ADR-005-交易事务与并发.md)、[架构评估](docs/第三轮架构质量评估.md)）；第一、二轮交接与接口文档保留为历史。
- [工作日志](工作日志.md)。

## 运行

Java 17、Node 满足 `package.json` 要求、MySQL 8。首次在专用数据库按顺序执行 `backend/database/001`～`010`；已有库只追加缺失迁移（第五轮新增 009 通知、010 举报）。配置 `DB_HOST/DB_PORT/DB_NAME/DB_USERNAME/DB_PASSWORD`，或复制 `backend/config/application-local.properties.example` 填本机私有值（真实配置被忽略）。默认 `ddl-auto=none`，新库经 JPA `validate` 启动。

后端从 `backend` 执行 `mvnw.cmd spring-boot:run`（Linux 用 `sh mvnw`），前端从 `frontend` 执行 `npm ci`、`npm run dev`。默认后端 8080、前端 5173，可用 `SERVER_PORT`、`API_PROXY_TARGET` 覆盖。图片目录 `FILE_STORAGE_DIR` 需持久化；管理员受控初始化见交接文档，无默认密码。AI 缺省关闭（`app.ai.enabled=false`），开启需 `app.ai.enabled=true` 与 `app.ai.api-key`。

用户页：首页、`/products`、`/products/new`、`/products/{id}`、`/my/products`、`/my/favorites`、`/my/purchases`、`/my/sales`、`/trades/{id}`、`/messages`、`/notifications`、`/profile`；后台：`/admin/overview`、`/admin/users`、`/admin/products`、`/admin/trades`、`/admin/categories`、`/admin/operation-logs`、`/admin/ai-logs`、`/admin/reports`。

## 验证

H2 全量回归 **161 项通过，0 失败 / 0 错误，12 跳过**；真实 MySQL 8.0 全量回归 **161 项通过，0 失败 / 0 错误，1 跳过**（仅 DeepSeek 真实调用）；前端 `npm run build` 通过（保留 Element Plus 大包提示）。浏览器端到端与性能测量见各轮交接文档；远端 CI/部署未执行。

业务测试仅允许精确命名的独立测试库，测试会清理测试数据；禁止指向业务库（MySQL 用 `TEST_DDL_AUTO=none`，H2 依 test profile 建内存库）。旧开发库手工状态夹具保留，另有只读检测 SQL 与维护建议；交接演示使用已验收的全新数据库，不伪造历史。
