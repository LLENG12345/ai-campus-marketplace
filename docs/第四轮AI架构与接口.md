# 第四轮 AI 能力：架构与接口

日期：2026-12-05。状态：后端、前端、数据库迁移与自动化测试均已实现；H2 与真实 MySQL 结果见《第四轮测试与效果评估》。

## 1. 范围与边界

第四轮在既有二手交易系统内新增三类 AI 能力，全部是**辅助建议**，不改变任何业务不变量：

| 能力 | 入口 | 作用 | AI 失效时 |
| --- | --- | --- | --- |
| 智能分类 | 发布/编辑商品 | 从**服务端有效分类**中推荐一个，可带最多 2 个备选 | 返回 `categoryId=null` + 原因，用户手动选择 |
| 描述生成/润色 | 发布/编辑商品 | 生成或润色商品描述，先预览、用户确认后才写入表单 | 面板报错，用户照常手填 |
| 风险预检 | 发布前、管理端复核 | 给出 LOW/MEDIUM/HIGH + 理由/建议 | 面板隐藏或提示失败，**不阻断**发布 |

设计红线：

- 不新增登录/权限模型，沿用 Session + CSRF；`/api/ai/**` 需要登录，`/api/admin/ai/**` 需要 ADMIN。
- 密钥只出现在后端本地配置或环境变量，永不进入接口响应、日志、前端包和 Git。
- AI 结果不直接落库、不直接改商品；分类采用写 `form.categoryId`，描述采用写 `form.description`，风险只做提示。
- **HIGH 风险为软拦截**：保存/上架前二次确认，用户可坚持上架；是否阻止由后续管理端人工复核决定。上架**新建**商品时前端先创建草稿，再带 `productId` 调用风险预检，使 HIGH 日志能关联商品进入管理端复核列表；取消确认时草稿保留、不上架。

## 2. 代码结构

```
backend/src/main/java/com/example/marketplace_backend/ai/
  AiProperties.java            # app.ai.* 配置绑定
  AiController.java            # /api/ai/{status,classify,describe,risk-check}
  AiService.java               # 编排：校验 → 缓存 → 提示词 → 调用 → 解析 → 记日志
  AiCallLog.java               # ai_call_logs 实体
  AiCallLogRepository.java
  AiCallLogService.java        # REQUIRES_NEW 日志、30 秒成功缓存、管理端分页
  AiContentHash.java           # SHA-256 规范化内容哈希
  AiErrors.java                # 错误码与上游异常 → BusinessException 映射
  client/LlmClient.java        # 供应商无关接口（Message/Completion）
  client/DeepSeekClient.java   # OpenAI 兼容 /chat/completions（deepseek-chat）
  client/MockLlmClient.java    # provider=mock 时的可脚本化假客户端（测试专用）
  client/LlmException.java     # TIMEOUT/RATE_LIMITED/CONFIG_INVALID/UNAVAILABLE/BAD_RESPONSE
  prompt/PromptRegistry.java   # 加载 classpath:prompts/{classify,describe,risk}.txt
  dto/AiDtos.java              # 全部请求/响应 DTO
  admin/AdminAiController.java # /api/admin/ai/{logs,risks}
  admin/AdminAiRiskService.java# 每商品最新 HIGH + stale 判定 + 内存分页
resources/prompts/classify.txt | describe.txt | risk.txt
backend/database/008_ai_call_logs.sql
frontend/src/api/ai.js
frontend/src/components/ProductAiAssistant.vue
frontend/src/views/AdminAiLogsView.vue
```

`LlmClient` 是唯一供应商边界：`DeepSeekClient`（`app.ai.provider=deepseek`，缺省）与 `MockLlmClient`（`app.ai.provider=mock`）二选一注入。详见 ADR-006。

## 3. 配置

`application.properties` 只放安全默认值，密钥走本地配置/环境变量：

```properties
app.ai.enabled=${APP_AI_ENABLED:false}
app.ai.provider=${APP_AI_PROVIDER:deepseek}
app.ai.base-url=${APP_AI_BASE_URL:https://api.deepseek.com}
app.ai.model=${APP_AI_MODEL:deepseek-chat}
app.ai.api-key=${APP_AI_API_KEY:}
app.ai.timeout.connect-ms=${APP_AI_CONNECT_TIMEOUT_MS:3000}
app.ai.timeout.read-ms=${APP_AI_READ_TIMEOUT_MS:20000}
app.ai.max-input-chars=${APP_AI_MAX_INPUT_CHARS:2000}
app.ai.rate-limit.per-minute=${APP_AI_RATE_LIMIT_PER_MINUTE:10}
```

开发机在 `backend/config/application-local.properties`（已 gitignore）填写：

```properties
app.ai.enabled=true
app.ai.base-url=https://api.deepseek.com
app.ai.model=deepseek-chat
app.ai.api-key=sk-...
```

`backend/config/application-local.properties.example` 提供无密钥模板。`enabled=false` 或密钥为空时：`GET /api/ai/status` 返回 `enabled:false`，其余 AI 端点 503，前端 AI 面板整块不渲染。

## 4. 接口

统一响应包装 `ApiResponse{code,message,data}`；错误沿用全局异常处理。请求体字段均有 Bean Validation，`fail-on-unknown-properties=true`。

### 4.1 GET /api/ai/status

```json
{ "code": 0, "message": "ok", "data": { "enabled": true, "provider": "deepseek", "model": "deepseek-chat" } }
```

仅当 `enabled && api-key 非空` 时为 `true`；不含 baseUrl/密钥。

### 4.2 POST /api/ai/classify

请求（title ≤100，description ≤5000，均必填）：

```json
{ "title": "九成新机械键盘", "description": "自用一年，青轴，送拔键器" }
```

响应 data：

```json
{
  "categoryId": 3,
  "categoryName": "数码",
  "reason": "机械键盘属于数码外设",
  "alternatives": [ { "categoryId": 8, "categoryName": "其他", "reason": "也可归入其他" } ],
  "contentHash": "9f2c…64 位 hex",
  "callId": 1024
}
```

- 候选集合**只来自** `CategoryService.list(false)`（启用中的分类），提示词里给出 `id|name` 列表。
- 模型返回的 ID 不在集合内时，一律降级 `categoryId=null`、`categoryName=null`，`reason` 说明原因，不报错。
- 备选最多 2 个，且同样只保留集合内 ID。
- `callId` 为 `ai_call_logs.id`；复用 30 秒缓存时返回原日志 id（风险检查同商品复用返回原 id；跨商品复用结论时补写一条绑定当前商品的日志，返回新 id）。

### 4.3 POST /api/ai/describe

请求：

```json
{
  "mode": "GENERATE",
  "title": "九成新机械键盘",
  "condition": "GOOD",
  "price": 120.00,
  "originalPrice": 399.00,
  "location": "图书馆东门",
  "description": ""
}
```

- `mode=GENERATE|POLISH`；POLISH 必须带 `description`（否则 400「润色模式需要已有描述」）。
- `refresh` 可选，默认 `false`：为 `true` 时跳过 30 秒内容缓存强制重新调用模型（前端「重新生成」按钮传 `true`，普通生成/润色传 `false`）。
- `condition` 取值与商品枚举一致：`NEW|LIKE_NEW|GOOD|FAIR|POOR`（前端显示中文）。
- 响应 data：`{ "description": "…", "notes": "突出成色与校内自提", "callId": 1031 }`。
- 输出长度上限 2000 字符（前端仍按商品描述 5000 校验）。`notes` 是一句短提示（≤200 字符），说明生成时侧重或省略的信息，提醒用户预览补充。

### 4.4 POST /api/ai/risk-check

请求：

```json
{ "title": "代写课程论文", "description": "包过，先付定金", "productId": 42 }
```

- `productId` 可选；传了就校验商品存在（404）且属于当前用户（403「只能检查自己的商品」），用于发布前检查。
- 30 秒缓存两级命中：先按“用户 + 内容哈希 + `productId`”精确命中（同一商品重复检测返回原 `callId`、不写日志）；精确命中失败但同用户同内容刚检测过时，复用检测结论并为当前商品补写一条 `product_id` 为当前商品、`latency_ms=0` 的 SUCCESS 日志，保证管理端复核列表能按商品追溯到本次检测。
- 响应 data：

```json
{
  "level": "HIGH",
  "reasons": ["涉嫌学术不端", "要求预付定金"],
  "suggestions": ["改为出售学习资料或辅导服务", "使用平台担保交易"],
  "contentHash": "…",
  "checkedAt": "2026-12-05T11:22:33Z",
  "callId": 1040
}
```

- `level ∈ {LOW,MEDIUM,HIGH}`；`reasons/suggestions` 各 ≤3 条、每条 ≤200 字符；HIGH 且模型没给理由时补默认理由。

### 4.5 管理端

`GET /api/admin/ai/logs?type=CLASSIFY|DESCRIBE|RISK_CHECK&status=SUCCESS|FAILED|INVALID&page=1&size=20`

- `PageResponse<LogView>`；`resultJson` 截断到 2000 字符返回；不含原始 Prompt 与完整用户输入。
- 未知 `status` → 400；`page<1`/`size` 越界按既有分页规则 400。

`GET /api/admin/ai/risks?level=HIGH&stale=false&page=1&size=20`

- 默认 `level=HIGH`；`stale` 可省略（全部）。
- 每个商品只返回**最新一条**该等级记录；`stale=true` 表示商品已删除，或当前标题+描述哈希与检测时不同（内容已变，需重检）。
- 内存分页（单次最多扫描 1000 条最新风险日志）。

## 5. 错误码与 HTTP 映射

业务错误消息直接给用户看，前端 `http.js` 会透出 `message`。

| 场景 | HTTP | 业务消息（要点） |
| --- | --- | --- |
| AI 未启用/未配密钥 | 503 | AI 功能未启用或未配置密钥，请联系管理员 |
| 上游超时 | 504 | AI 服务响应超时，请稍后重试 |
| 上游 429 | 429 | AI 服务繁忙，请稍后重试；响应带 `Retry-After`（取上游值，缺省 30） |
| 上游 401/403 | 503 | AI 服务鉴权失败，请联系管理员检查密钥 |
| 上游 402/5xx 或网络错误 | 503 | AI 服务暂时不可用，请稍后重试 |
| 上游两次输出都不是合法 JSON | 502 | AI 返回内容无法解析，请稍后重试 |
| 用户侧限流 | 429 | 操作过于频繁，请稍后重试；`Retry-After: 60` |
| 参数校验 | 400 | 字段级中文提示 |
| 风险检查他人商品 / 不存在 | 403 / 404 | 只能检查自己的商品 / 商品不存在 |

`AiErrors.code(kind)` 写入日志 `error_code`：`AI_DISABLED`、`AI_TIMEOUT`、`AI_RATE_LIMITED`、`AI_CONFIG_INVALID`、`AI_UNAVAILABLE`、`AI_BAD_RESPONSE`。

## 6. 限流、缓存与超时

- **限流**：三个业务端点共享“单用户 10 次/分钟”滑窗，复用既有 `RateLimitFilter`（bucket=`ai`，按 `principal.id` 计）；超限 429 + `Retry-After: 60`，且在进入业务逻辑前拦截（不写日志）。
- **缓存**：同一用户 + 同一能力 + 同一 `contentHash`，30 秒内复用最近一次 SUCCESS 结果，不发第二次上游请求。风险检查额外按 `productId` 分层（见 4.4），避免手工预检的空商品记录吞掉发布时的商品关联。哈希输入：
  - classify：规范化(title + "\n" + description)
  - risk-check：同 classify
  - describe：实际发送给模型的提示词（`system` + `user` 文本）规范化哈希，而不是原始入参——GENERATE 的提示词不含 `description`，POLISH 用截断后的描述，避免“提示词相同却重复付费调用”；`refresh=true` 时跳过缓存。
- **分类缓存复验**：classify 命中 30 秒缓存时，仍用当前启用分类列表校验 `categoryId`/备选，分类已被停用则视为未命中并重新调用模型，不会把停用分类返回给前端。
- **规范化**：`strip` → 连续空白（含全角空格）折叠为单空格 → 小写 → SHA-256 小写 hex。
- **超时**：connect 3s、read 20s，单次上游调用最多一次重试（仅 429/5xx，间隔 300ms）；JSON 非法时的“纠错重问”不计入网络重试。
- **输入截断**：标题 ≤100 字（校验），描述送模型前截断到 `max-input-chars=2000`，并在提示词中注明“内容过长，已截断”。

## 7. 日志与隐私

`ai_call_logs`（迁移 `backend/database/008_ai_call_logs.sql`）：

| 列 | 说明 |
| --- | --- |
| call_type | CLASSIFY / DESCRIBE / RISK_CHECK |
| user_id, product_id | 调用者；风险检查可关联商品 |
| model | 实际模型名 |
| status | SUCCESS / FAILED / INVALID |
| error_code | 见上表 |
| risk_level | 仅风险检查写 LOW/MEDIUM/HIGH |
| content_hash | 64 位 hex，用于缓存与 stale 判定 |
| latency_ms | 上游耗时 |
| result_json | 归一化后的结果（不含原始提示词） |
| created_at | 微秒精度 |

写入使用 `REQUIRES_NEW` 且**失败不影响主请求**（`recordQuietly`）：AI 主流程成功但日志失败时接口仍返回结果，只打 warn。日志不保存原始 Prompt、密钥、完整用户输入。

## 8. 前端交互

- `src/api/ai.js`：`aiApi.status()`（silent，页面加载探测）、`classify/describe/riskCheck`（`timeout: 30000`）；`adminAiApi.logs/risks`。
- `ProductAiAssistant.vue`：状态 `enabled/enabled === true` 才渲染；三个区块各自 loading/error；分类与描述都先预览、再“采用”；采用通过 `update:categoryId` / `update:description` 回写父表单。
- 风险预检用规范化后的内容快照判断是否过期：用户改标题/描述后，已展示的风险卡片标记“内容已变更，建议重新检测”。
- 编辑器 `save(publish=true)` 时：若 AI 可用，先 `ensureRisk()`；`HIGH` 则 `ElMessageBox.confirm` 二次确认后方可继续，取消则中止保存。`saving/uploading/loading` 时禁用 AI 按钮。
- 路由代际：AI 面板自带 `aiEpoch`，不复用编辑器的 `request` 代际，避免互相作废请求。
- 管理端商品页：AI 风险列（高/待重检）、复核抽屉（默认仅看未变更的高风险，必须填原因才能调用既有违规下架接口）、AI 日志页 `/admin/ai-logs`。

## 9. 启用步骤

1. 执行 `backend/database/008_ai_call_logs.sql`（MySQL；H2 测试库由 JPA `create-drop` 自动建表）。
2. 在 `backend/config/application-local.properties` 填入 `app.ai.enabled=true` 与 `app.ai.api-key`（或设置 `APP_AI_ENABLED/APP_AI_API_KEY` 环境变量）。
3. 启动后端，`GET /api/ai/status` 应返回 `enabled:true`。
4. 前端 `npm run build` 后由后端静态托管或独立部署；无需任何前端环境变量。
5. 回滚：将 `app.ai.enabled=false` 并重启即可关闭全部 AI 入口（前端自动隐藏面板，管理端日志/复核接口仍可查历史）。
