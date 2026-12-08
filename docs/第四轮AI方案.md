# 第四轮（D）AI 能力开发方案

日期：2026-12-05。依据《计划2-五人五轮开发分工》第六节、《项目开发规划》5.2～5.5 与第三轮交接文档。

**状态：方案，尚未实施。**本文只确定范围、接口、数据结构和验收口径，不含代码改动；本地分支 `feature/round4-ai` 尚未提交、未推送远端。

已按用户确认的两项前提拟定：
1. 模型供应商使用 **DeepSeek**（OpenAI 兼容协议），真实调用需要本机配置密钥。
2. 风险等级为 HIGH 时采用**软拦截**：发布前二次确认，允许用户继续，不阻止。

---

## 一、范围与边界

### 1. 本轮必做

| 工作项 | 内容 |
| --- | --- |
| 统一 AI 客户端 | 后端配置 baseUrl / model / key；接口抽象 + DeepSeek 适配；三项功能共用一套调用、解析、异常与日志 |
| 错误与调用保护 | 超时、限流、余额不足、结构非法、缺少配置、上游不可用的统一分类；输入长度与调用频率限制；不无限重试 |
| 智能分类 | 依据标题与描述推荐有效分类 + 理由；用户可采纳或手改；不创建、不推荐不存在或停用的分类 |
| 描述辅助 | 生成、重新生成、润色；不虚构质保、凭证、配件；结果须用户确认 |
| 风险提示 | 低/中/高 + 原因 + 修改建议 + 修改后重检；结果绑内容指纹 |
| 发布页集成 | 三项能力接入 ProductEditorView，含加载、错误、重试、结果确认、保留原输入 |
| 管理员复核 | 风险结果查询与复核入口，复用既有违规下架与操作日志 |
| 调用日志 | `ai_call_logs` 记录类型、耗时、成功失败；后台分页查询；普通用户不可访问 |
| 降级 | AI 不可用时手工发布、搜索、收藏、交易全部照常，既有 P0 回归通过 |

### 2. 本轮不做

- 举报、站内通知（第五轮 E）。
- 规划中的 P2、P3（AI 自然语言搜索、图片识别、价格建议、对话助手）。
- 不改变商品与交易状态机，不新增旁路的状态写操作。
- 不做多实例共享的分布式限流，不做模型响应的流式输出。

### 3. 完成定义

三项 AI 在真实发布流程可用且经用户确认；关闭 AI 后 P0 全链路可跑通；管理端可查风险与调用记录；真实调用与否如实标注。

---

## 二、现状核对（方案依据的既有事实）

| 事实 | 影响 |
| --- | --- |
| Spring Boot 4.2.0、Java 17，依赖仅 security / validation / data-jpa / webmvc / h2(test) / mysql | 用 JDK 自带 `java.net.http.HttpClient` + 既有 Jackson，**不新增 Maven 依赖** |
| `spring.jackson.deserialization.fail-on-unknown-properties=true` | 模型输出必须用独立 `ObjectMapper` 解析，不能复用 MVC 的配置 |
| 后端包 admin/auth/category/common/config/favorite/file/message/product/trade/user | 新增 `ai` 模块；不修改既有包职责 |
| 数据库脚本已到 `007_message_idempotency_and_trade_status_index.sql` | 新增 `008_ai_call_logs.sql`，沿用有序增量 |
| `ProductService.block(id, reason)`（admin-only）内部完成状态机、占用清理、历史与审计 | 风险复核**只能**调用它，不新增下架路径 |
| `CategoryService.list(false)` 返回当前有效分类 | AI 分类候选的唯一来源 |
| `RateLimitFilter` 按 60 秒滑窗对 login/register/upload/message 限流 | AI 三个端点加规则即可，不另造限流设施 |
| `ProductEditorView.vue` 表单字段 title/description/categoryId/condition/price/originalPrice/location/images，`request` 计数器用于路由代际保护 | AI 面板插在保存按钮区之前；AI 请求需要独立的代际标记，不能复用 `request` |
| `frontend/src/api/http.js` 全局 `timeout: 15000`，自动 CSRF，统一 `error.userMessage` | AI 请求需单独提高超时，其余复用现有拦截器 |
| 测试：H2(MODE=MySQL, create-drop) 与真实 MySQL 双跑，第三轮 137/137 | AI 测试保持同样的双跑口径；故障注入用 JDK 自带 `com.sun.net.httpserver.HttpServer`，不引入 WireMock |

---

## 三、总体结构

```
frontend
  ProductEditorView ── AiAssistPanel（分类/描述） ─ AiRiskCard（风险）
        │                       │
        └───────────────────────┴── src/api/ai.js ── POST /api/ai/*
                                    │
backend  AiController ── AiService（校验/限流/编排/结果校验）
                              │
                              ├── LlmClient（接口）
                              │     ├── DeepSeekClient（HttpClient 实现）
                              │     └── MockLlmClient（dev/test，可注入故障）
                              ├── PromptRegistry（resources/prompts/*.txt）
                              ├── AiCallLogService（REQUIRES_NEW 落库）
                              └── 校验：有效分类集、长度、内容指纹
admin    AdminAiController ── 风险查询 / 调用日志 / 复核
```

原则：AI 只产出建议与结构化字段，不写业务状态；发布、下架、封禁仍走 `ProductService` 与 `AdminLogService`。

包结构（按规划 8.3）：

```
com.example.marketplace_backend.ai
├── AiProperties.java            app.ai.*
├── AiController.java            /api/ai/*
├── AiService.java               编排与结果校验
├── AiCallLog.java / Repository / AiCallLogService.java
├── client/LlmClient.java        ChatRequest / ChatResult / LlmException
├── client/DeepSeekClient.java
├── client/MockLlmClient.java    profile=local/test 或 app.ai.provider=mock
├── prompt/PromptRegistry.java   + resources/prompts/{classify,describe,risk}.txt
├── dto/AiDtos.java              请求与响应记录
└── admin/AdminAiController.java + AdminAiRiskService.java
```

---

## 四、关键决策

| # | 决策 | 理由 |
| --- | --- | --- |
| D1 | 以 OpenAI 兼容协议对接 DeepSeek（`POST /chat/completions`），baseUrl、model、key 全部可配 | 供应商可替换；未来换通义 / 本地推理只改配置与一个实现类 |
| D2 | 密钥只放 `backend/config/application-local.properties`（已被忽略）或环境变量；前端、日志、Git 均不出现 | 与第三轮"凭证走本机私有配置"的交接约定一致 |
| D3 | 强制 JSON 输出（DeepSeek 支持 `response_format: {"type":"json_object"}`，且提示词中必须出现 "json" 字样） | 结构化解析稳定；比从自然语言里抠字段可靠 |
| D4 | 解析失败只做**一次**带错误信息的重问，再失败返回 502 | 有限重试，避免放大故障与费用 |
| D5 | connect 3s / read 20s；仅 429 与 5xx 重试一次（300ms 退避）；单次总耗时 ≤ 25s | 超过即无使用价值，快速失败让用户回到手工填写 |
| D6 | AI 方法一律不加 `@Transactional`；调用日志用 `REQUIRES_NEW` 独立提交 | 20 秒 HTTP 调用若占事务，会拖住连接池与商品行锁——本项目最易忽略的事故点 |
| D7 | 风险结果绑定 `content_hash = SHA-256(规范化标题 + "\n" + 描述)` | 满足"结果关联检测时内容版本"；旧结果不能用于新内容 |
| D8 | 分类只能取 `CategoryService.list(false)` 的 ID；返回集合外的 ID 一律丢弃并降级为无推荐 | 规划明确不创建、不推荐不存在或停用的分类 |
| D9 | `app.ai.enabled=false` 时 `/api/ai/status` 返回 `enabled:false`，前端隐藏 AI 面板，端点返回 503 | 让"关闭 AI 后 P0 照常"可演示、可验收 |
| D10 | HIGH 风险采用软拦截：`保存并上架` 前二次确认，确认后继续 | 用户已确认；AI 不得成为封禁或发布的唯一依据 |
| D11 | 日志只存结构化结果（分类、等级、原因、哈希、耗时、状态），不存原始 Prompt、密钥与完整描述 | 隐私与安全；排障信息足够 |

---

## 五、DeepSeek 接入细节

### 1. 配置项

```properties
app.ai.enabled=${AI_ENABLED:false}
app.ai.base-url=${AI_BASE_URL:https://api.deepseek.com}
app.ai.model=${AI_MODEL:deepseek-chat}
app.ai.api-key=${AI_API_KEY:}
app.ai.timeout.connect-ms=${AI_CONNECT_TIMEOUT_MS:3000}
app.ai.timeout.read-ms=${AI_READ_TIMEOUT_MS:20000}
app.ai.max-input-chars=${AI_MAX_INPUT_CHARS:2000}
app.ai.rate-limit.per-minute=${AI_RATE_LIMIT_PER_MINUTE:10}
```

`backend/config/application-local.properties.example` 增补占位项（不含真实值）：

```properties
app.ai.enabled=true
app.ai.base-url=https://api.deepseek.com
app.ai.model=deepseek-chat
app.ai.api-key=在此填写本机密钥
```

**当前状态：本机未检测到 `DEEPSEEK_API_KEY`，`backend/config/application-local.properties` 尚不存在。**真实调用验收前需由用户填入，缺失时只能以 mock + "真实调用待验收"交付。

### 2. 请求与参数

- 端点：`POST {baseUrl}/chat/completions`，`Authorization: Bearer <key>`，`Content-Type: application/json`。
- `messages`：system 放角色与输出约束，user 放业务数据；三项功能各自的 Prompt 独立维护。
- `response_format: {"type":"json_object"}`；提示词内显式出现 "JSON" 并给出字段示例。
- 采样：分类与风险 `temperature=0.2`、`max_tokens=300`；描述 `temperature=0.7`、`max_tokens=500`。
- 不使用 `deepseek-reasoner`：其输出含推理过程，结构化解析成本更高；如后续启用需单独适配。

### 3. 上游错误映射

| 上游 | 我们的响应 | 前端表现 |
| --- | --- | --- |
| 连接超时 / 读超时 / `TimeoutException` | 504 `AI_TIMEOUT` | "AI 响应超时，可继续手工填写" |
| 429 | 429 `AI_RATE_LIMITED`（透传 `Retry-After`） | "AI 调用过于频繁，请稍后重试" |
| 401 / 403 | 503 `AI_CONFIG_INVALID`，仅记日志不透露密钥 | "AI 服务未正确配置" |
| 402（余额不足） | 503 `AI_UNAVAILABLE` | 同上，不暴露账户信息 |
| 5xx / 503 | 503 `AI_UNAVAILABLE`（重试一次后放弃） | 同上 |
| 200 但 JSON 非法 / 字段缺失 | 重问一次；仍失败返回 502 `AI_BAD_RESPONSE` | "AI 返回内容无法识别，请手工填写" |
| 未配置 key 或 `enabled=false` | 503 `AI_DISABLED` | 面板隐藏或提示"AI 功能未开启" |

业务侧统一用 `BusinessException(HttpStatus, message)`，沿用现有 `ApiResponse` 结构，无需改动全局异常处理。

### 4. 输入与频率保护

- 标题 ≤ 100 字（与表单一致），描述送模型前截断至 2000 字并标注"已截断"。
- 单用户每分钟 10 次（三个端点共享桶），规则加入 `RateLimitFilter`；超限返回 429。
- 同一用户同内容的重复请求在 30 秒内直接复用最近一次成功结果，不重复计费；风险检查按 `productId` 区分缓存命中，跨商品复用结论时补写绑定当前商品的审计日志（2026-12-08 复审修正）。

---

## 六、接口契约

均要求登录；`/api/admin/**` 由现有安全配置自动要求 ADMIN。

| 方法 | 路径 | 请求 | 响应 |
| --- | --- | --- | --- |
| GET | `/api/ai/status` | — | `{enabled, provider, model}`（无密钥） |
| POST | `/api/ai/classify` | `{title, description}` | `{categoryId, categoryName, reason, alternatives:[{id,name}], contentHash, callId}` |
| POST | `/api/ai/describe` | `{mode:"GENERATE"\|"POLISH", title, condition, price, originalPrice?, location?, description?}` | `{description, notes:[], callId}` |
| POST | `/api/ai/risk-check` | `{title, description, productId?}` | `{level:"LOW"\|"MEDIUM"\|"HIGH", reasons:[], suggestions:[], contentHash, checkedAt, callId}` |
| GET | `/api/admin/ai/logs` | `?type=&status=&page=&size=` | 分页 `{id,type,userId,productId,model,latencyMs,status,errorCode,riskLevel,createdAt}` |
| GET | `/api/admin/ai/risks` | `?level=HIGH&stale=false&page=&size=` | 分页 `{productId,title,level,reasons,contentHash,currentHash,stale,checkedAt}` |

约定：
- `contentHash` 为小写十六进制 SHA-256；规范化规则为 `strip()` 后把连续空白折叠成单个空格。
- 分类响应中的 `categoryId` 一定属于当时有效分类集合；不合法则整个响应降级为 `categoryId=null` + 空理由，由前端提示手工选择。
- `stale` 由后台按商品当前内容的哈希与记录哈希比对得出，不由前端判断。

---

## 七、数据库增量：`008_ai_call_logs.sql`

```sql
CREATE TABLE ai_call_logs (
  id           BIGINT       NOT NULL AUTO_INCREMENT,
  call_type    VARCHAR(20)  NOT NULL COMMENT 'CLASSIFY/DESCRIBE/RISK',
  user_id      BIGINT       NOT NULL,
  product_id   BIGINT       NULL COMMENT '发布前检测为空',
  model        VARCHAR(80)  NULL,
  status       VARCHAR(20)  NOT NULL COMMENT 'SUCCESS/FAILED/INVALID',
  error_code   VARCHAR(40)  NULL,
  risk_level   VARCHAR(10)  NULL COMMENT 'LOW/MEDIUM/HIGH',
  content_hash CHAR(64)     NULL,
  latency_ms   INT          NOT NULL,
  result_json  TEXT         NULL COMMENT '仅结构化结果，不含原始描述',
  created_at   DATETIME(6)  NOT NULL,
  PRIMARY KEY (id),
  KEY idx_ai_logs_user_time (user_id, created_at),
  KEY idx_ai_logs_type_time (call_type, created_at),
  KEY idx_ai_logs_risk (call_type, risk_level, content_hash)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

- 用 `TEXT` 而非 MySQL `JSON` 类型：H2 侧由 JPA 实体 `create-drop` 建表，`JSON` 列在双跑中兼容性差。
- 实体字段与脚本保持一致；MySQL 侧以 `ddl-auto=validate` 启动验证。
- 执行顺序：001→008；已有部署只执行 008。

---

## 八、前端集成

### 1. 发布页（`frontend/src/views/ProductEditorView.vue`）

在"商品描述"与"交接地点"之间、保存按钮之前插入 AI 区域，结构与现有表单风格一致（Element Plus）：

- **智能分类**：标题 ≥ 4 字可点；请求中禁用按钮；返回后展示"推荐：{分类}（{理由}）"+ `采用` / `忽略`；`采用` 只写 `form.categoryId`，用户之后手改不回滚。
- **描述**：`AI 生成`（用已填字段）与 `AI 润色`（用当前描述）两个入口；结果先进预览，`采用` 才覆盖 textarea，`重新生成` 再请求；原文不因 AI 失败或取消而丢失。
- **风险**：独立卡片显示等级色块、原因列表、修改建议；内容一改即标"内容已变更，需重新检测"（比较 `contentHash`）；`HIGH` 时点击"保存并上架"弹 `ElMessageBox.confirm`，确认后继续，取消则停在表单。
- **降级**：任何 AI 失败只在该区域提示，不阻塞表单；`status.enabled === false` 时整块隐藏。
- **并发**：使用独立的 `aiEpoch`（不得复用 `request`），路由切换、重新请求、表单重置时递增，回包 epoch 不符直接丢弃；`saving`/`uploading` 期间禁用 AI 按钮。

### 2. 请求层（`frontend/src/api/ai.js`）

```js
export const aiApi = {
  status: () => http.get('/ai/status', { silent: true }),
  classify: (payload) => http.post('/ai/classify', payload, { timeout: 30000 }),
  describe: (payload) => http.post('/ai/describe', payload, { timeout: 30000 }),
  riskCheck: (payload) => http.post('/ai/risk-check', payload, { timeout: 30000 }),
}
```

AI 请求使用 `silent: true`：错误由面板就地展示，不弹全局提示，避免与表单校验冲突。

### 3. 后台

- `AdminProductsView.vue`：新增"AI 风险"列（最近一次风险等级）、`HIGH` 筛选；行内"复核"打开抽屉，展示原因、建议、`stale` 标记；复核必须填写原因，确认后调用既有 `POST /api/admin/products/{id}/block`。
- 新增 `AdminAiLogsView.vue`，路由 `/admin/ai-logs`，分页 + 类型/状态筛选，只读。
- 后台不得读取其他用户的私信；日志不含原始描述。

---

## 九、测试与评估

### 1. 自动化测试（H2 与真实 MySQL 双跑）

| 类别 | 用例 |
| --- | --- |
| 契约 | 未登录 401；普通用户访问 `/api/admin/ai/**` 403；请求体超长 400；未知字段 400 |
| 分类 | 仅返回有效分类；停用分类被过滤；集合外 ID 降级为空；无标题 400 |
| 描述 | 生成与润色两种模式；不得包含未提供的质保/凭证/配件（规则断言 + Prompt 约束） |
| 风险 | 等级枚举合法；内容哈希稳定（空白差异不改变哈希）；修改后哈希变化；重检产生新记录 |
| 日志 | 成功与失败都落库；普通用户不可查询；后台分页与筛选正确 |
| 降级 | `enabled=false` 时三个端点 503；`/api/ai/status` 返回 enabled=false |
| 故障注入 | 假上游模拟：超时、429、500、非 JSON、半截 JSON、空 choices、缺少配置；断言错误码正确且业务不受影响 |
| 回归 | 全量 Round1/2/3、Trade、AdminTrade、Deadlock、PrivateMessages、ReviewFix；前端 `npm run build` |

### 2. 效果评估

- 人工标注样例 25 条：分类 10、描述 5、风险 10（含 2 条疑似违禁、2 条诱导站外付款、1 条隐私泄露）。
- 记录分类准确率、描述虚构率（人工判定）、风险误报与漏报、平均耗时、成功率。
- 结果写入《第四轮测试与效果评估》，并据此调整 Prompt；不使用模拟客户端的结果冒充真实评估。

### 3. 降级验收

关闭 `app.ai.enabled`，按第三轮 `frontend/tools/verify-p0.cjs` 流程跑通注册→发布→搜索→收藏→申请→接受→完成，确认 AI 完全缺席时 P0 无回归。

---

## 十、任务拆解与排期

| 阶段 | 内容 | 工时 | 完成标志 |
| --- | --- | --- | --- |
| P0 骨架 | `AiProperties`、`LlmClient` 接口、`AiCallLog` 实体与仓储、008 脚本、`MockLlmClient`、`/api/ai/status` | 4h | 应用可启动；H2/MySQL 建表与校验通过 |
| P1 客户端 | `DeepSeekClient`（HttpClient、超时、错误映射、一次修复重问）、`PromptRegistry` 与三个 Prompt | 5h | 假上游 7 类故障被正确分类 |
| P2 分类 | 有效 ID 过滤、理由、候选返回 | 3h | 无效/停用分类不可能出现在响应中 |
| P3 描述 | 生成/润色、防虚构约束与断言 | 3h | 未提供信息不会被编造 |
| P4 风险 | 检测、内容哈希、落库、重检 | 4h | 改一字符后旧结果立即 stale |
| P5 前端 | 发布页三件套、降级 UI、`aiEpoch` 守卫、软拦截确认 | 6h | 三项能力在真实发布流程可用 |
| P6 后台 | 风险列/筛选/复核抽屉、AI 日志页、权限测试 | 4h | 复核走完整 `block` 且审计可查 |
| P7 验证 | 故障矩阵、P0 全回归、前端构建 | 4h | AI 全挂时 P0 链路 100% 通过 |
| P8 交付 | 样例集评估、四篇文档、交接 E | 4h | 准确率与耗时数字有出处 |

合计约 37 小时（约 4.5 人日）。依赖：P1→P2/P3/P4→P5；P4→P6；P7、P8 收尾。

### 本轮交付文档

1. 《第四轮AI架构与接口》——模块结构、接口、配置样例、Prompt 说明。
2. 《ADR-006-AI供应商抽象与降级》——供应商替换方法与降级决策。
3. 《第四轮测试与效果评估》——故障矩阵、样例集、准确率与耗时。
4. 《第四轮交接与验收》——给 E 的入口、约束与已知限制。

---

## 十一、验收标准

- [ ] 三项 AI 在真实发布页可用，结果经用户确认后才进入表单。
- [ ] 分类只落在有效分类集合内，停用分类不出现。
- [ ] 描述不虚构质保、凭证、配件等未提供信息。
- [ ] 风险结果与内容版本绑定；内容变更后旧结论标记 stale 且不被用于新品。
- [ ] HIGH 风险发布前二次确认，确认后可继续，AI 不阻止发布。
- [ ] 管理员可查风险、执行复核，处置走完整 `ProductService.block` 并落审计。
- [ ] 普通用户访问 AI 日志或风险列表返回 403。
- [ ] 关闭 AI 后发布、搜索、收藏、申请、接受、完成全部照常。
- [ ] `ai_call_logs` 可追踪类型、耗时、成败，不含密钥与原始描述。
- [ ] 真实调用是否完成如实标注；无密钥时写"真实调用待验收"并给出配置方法。

---

## 十二、风险与已知坑

1. **严禁在事务中发起 AI 调用**：连接池与商品行锁会被 20 秒调用占住，交易接口随之排队。
2. **Jackson 严格模式**：`fail-on-unknown-properties=true` 会让模型多给的字段直接 400，必须使用独立 `ObjectMapper`。
3. **前端 15 秒全局超时**：不覆盖会先于后端断开，表现为"AI 总是超时"。
4. **勿复用 `ProductEditorView` 的 `request` 计数器**：它是路由代际守卫，混用会导致切商品后旧建议写入新表单。
5. **复核不得走旁路**：不能手工置 `BLOCKED`、不能伪造 `SecurityContext`、不能只调交易内部钩子。
6. **008 脚本仅服务 MySQL**：H2 侧依赖实体 `create-drop`，字段类型需两边兼容。
7. **分类时序竞态**：推荐后、提交前分类可能被停用；AI 返回时过滤一次，`ProductService` 提交时再校验一次。
8. **费用与滥用**：无密钥时 mock 不产生费用；接入真实密钥后应保持限流与 30 秒去重，避免演示时重复计费。
9. **真实凭证缺失**：截至本文，本机未检测到 `DEEPSEEK_API_KEY`，`backend/config/application-local.properties` 不存在；未配置前不得宣称 P1 完成。

---

## 十三、待确认与下一步

1. 用户在本机填入 DeepSeek 密钥（`backend/config/application-local.properties` 或环境变量 `AI_API_KEY`），用于真实调用验收。
2. 本方案确认后，按 P0→P8 顺序实施；每阶段完成即更新本文状态与测试证据。
3. 全部完成并经用户确认后再讨论提交与推送，本轮不自动提交远端。
