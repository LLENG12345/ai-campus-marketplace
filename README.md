# AI 校园二手交易平台

按[五人五轮串行计划](docs/计划2-五人五轮开发分工.md)开发。当前第三轮C完整业务与本地P0技术验收通过，准备正式交接审核；未提交或推送，组内签收及Git操作待人工确认，不自动启动第四轮。

已包含认证、商品/分类/图片、搜索收藏、基础文本私信、完整交易/快照/历史、并发一致性、管理员违规全联动、只读交易后台、三项真实概览及个人入口。AI、举报、系统通知尚未实现。

## 当前文档

- [统一最终验收报告](docs/第三轮最终验收报告.md)：本次全部结果、证据与技术交接结论。
- [第三轮交接与验收](docs/第三轮交接与验收.md)：环境、配置、账号、启动、测试与AI接入约束。
- [完整接口](docs/第三轮完整接口.md)、[数据库/ER/状态/5类时序](docs/第三轮数据库与状态图.md)、[事务并发ADR](docs/ADR-005-交易事务与并发.md)。
- [架构与权限评估](docs/第三轮架构质量评估.md)、[当前搜索性能](docs/第三轮搜索性能评估.md)、[历史数据说明](docs/历史数据一致性与修复建议.md)。
- [Git交付准备](docs/第三轮Git交付准备.md)、[工作日志](工作日志.md)。旧批次文档保留为历史，不代表当前限制。

## 运行

Java17，Node满足package.json要求（本次24.21.0/npm11.19.0），MySQL8.4为本次实际环境。首次在专用数据库顺序执行backend/database/001～007，已有库只追加缺失迁移；001～006恢复为原交付版本，新增007修复私信幂等约束并添加交易状态索引。配置DB_HOST/DB_PORT/DB_NAME/DB_USERNAME/DB_PASSWORD，或复制backend/config/application-local.properties.example填本机私有值，真实配置被忽略。默认ddl-auto=none；新库实际通过validate。

后端从backend运行mvnw.cmd spring-boot:run（Linux用sh mvnw），前端从frontend执行npm ci、npm run dev。默认后端8080、前端5173，可用SERVER_PORT和API_PROXY_TARGET覆盖。图片目录FILE_STORAGE_DIR需持久化；启动和受控管理员初始化详见交接文档，无默认密码。

普通/管理员登录成功均进入首页，管理员从导航进入/admin/overview。用户页包括/products、/my/products、/my/favorites、/my/purchases、/my/sales、/trades/{id}、/messages及/profile；后台保留用户/分类/商品/日志并增加交易。

## 最终验证

真实MySQL117项全部通过；H2回归113通过、4项MySQL专属明确跳过且已在MySQL通过。17组独立连接并发、3处真实数据库CHECK回滚、完整四账号页面及直接SQL一致性复核通过。两处前端乱序缺陷已复现修复并回归，前端构建通过（原大包警告保留）。搜索5万商品480次计时请求、并发1/4、错误率0，当前值与局限见性能文档。

业务测试仅允许精确命名的独立测试库，测试会清理测试数据；禁止指向业务库，MySQL使用TEST_DDL_AUTO=none，H2依test profile创建内存库。保留2项基础只读MySQL检查。运行backend/mvnw test、frontend/npm run build；真实MySQL配置、浏览器及性能工具复现详见交接文档。远端CI和部署未执行。

旧开发库6条第一批手工状态夹具原样保留，已提供只读检测SQL和人工维护/回滚建议。交接演示使用已验收的全新数据库，不伪造历史或把旧库称为零异常。
