# ADR-006：AI 供应商抽象、结构化输出与降级策略

日期：2026-12-05。状态：已实施（后端 + 前端 + 测试）。本文记录第四轮 AI 能力的架构决策与取舍，接口细节见《第四轮AI架构与接口》。

## 背景

需求要求在现有 Spring Boot 单体中接入 DeepSeek，提供分类/描述/风险三项辅助能力。约束：

- 不引入新的运行时中间件（Redis、消息队列、独立 AI 服务）——单体、MySQL、Session 架构保持不变。
- AI 不可用、超时、限流、返回脏数据时必须**降级而非破坏**发布流程。
- 密钥只能存在于后端，不能进仓库、前端包或日志。
- 同类能力可替换供应商（如未来接阿里通义、OpenAI），不能把 HTTP 细节散落在业务代码里。

## 决策

### 1. 自研薄客户端，不引 SDK

`LlmClient` 只有两个 record 和一个方法：

```java
record Message(String role, String content)
record Completion(String content, String model)
Completion complete(List<Message> messages, double temperature, int maxTokens)
```

实现 `DeepSeekClient` 用 JDK 自带 `java.net.http.HttpClient` 直接 POST `{base-url}/chat/completions`（OpenAI 兼容协议）。理由：

- 第四轮只需要“一次对话 + JSON 输出”，官方 SDK 的流式/函数调用/会话管理都用不上，反而增加依赖与升级面（本项目依赖 Spring Boot 4.2 + Jackson 3，SDK 兼容性未验证）。
- 超时、重试、错误分类必须完全可控；SDK 往往把 429/5xx 包成自己的异常，反而要再解析一层。
- 供应商边界收敛在 3 个文件里，替换成本是新增一个 `LlmClient` 实现 + 一个 `provider` 值。

代价：需自己维护请求/响应字段（`choices[0].message.content`）与 `Retry-After` 解析；未来接流式输出时要扩展接口。当前视为可接受。

### 2. 强制 `response_format=json_object` + 提示词契约 + 一次纠错

- 请求体固定带 `"response_format": {"type": "json_object"}`，且 system prompt 明确出现 “JSON” 字样（DeepSeek/OpenAI 的 JSON 模式要求）。
- 解析失败（语法错误、顶层不是对象、字段类型不符）时，**不直接报错**，而是追加一条 user 纠错消息（“上一次输出无法解析，只返回一个合法 JSON 对象…”）重问一次。
- 两次仍不可解析 → 502 `AI_BAD_RESPONSE`，日志 `INVALID`。

理由：JSON 模式仍需提示词配合；重问一次能消化大部分格式抖动，成本上限可控（最多 2 次上游调用）。不选“正则修补/截取子串”这类容错，因为会把语义错误悄悄写进业务数据。

### 3. 失败语义：错误码化 + 日志可审计

`LlmException.Kind` 五类，映射到固定 HTTP：

| Kind | 触发 | HTTP |
| --- | --- | --- |
| TIMEOUT | `HttpTimeoutException`（含连接超时） | 504 |
| RATE_LIMITED | 429 | 429（透传 Retry-After） |
| CONFIG_INVALID | 401/403 | 503 |
| UNAVAILABLE | 402、5xx、网络 IO | 503 |
| BAD_RESPONSE | 200 但内容缺失/空/不可解析两次 | 502 |

- 仅对 429/5xx 做一次网络重试（300ms 间隔）；4xx（除 429）不重试，避免把配额错误放大。
- 业务侧统一 `BusinessException(HttpStatus, message)`，消息面向用户；`error_code` 只进日志。
- `enabled=false` 或密钥为空走 `AI_DISABLED`，在调用客户端前短路。

### 4. AI 编排不占业务事务，日志独立事务

`AiService` 的三个业务方法**不加 `@Transactional`**：HTTP 调用可能持续数秒，不应持有数据库连接/行锁。日志写入 `AiCallLogService.record` 用 `REQUIRES_NEW`，并用 `recordQuietly` 吞掉日志异常——**日志失败不能把已经成功的 AI 结果变成失败**。

这与第三轮“历史与业务同事务”的取舍不同，原因不同：交易历史是业务事实，必须原子；AI 日志是审计旁路，允许丢失。

### 5. 关闭开关与 Mock 实现

`app.ai.enabled` 是总开关：关闭时 status 返回 `enabled:false`，三个端点 503，前端面板隐藏。测试通过 `app.ai.provider=mock` 切换到 `MockLlmClient`（可脚本化成功/失败/脏 JSON），从而在不联网、不花钱的前提下覆盖全部错误矩阵。

选择 `@ConditionalOnProperty` 双 bean 而不是 Mockito mock 整个 `LlmClient`：需要验证提示词内容、重试次数、消息序列等**真实客户端行为**，bean 级替身比方法级 mock 更接近生产。

### 6. 30 秒结果缓存（按内容哈希）

同一用户、同一能力、同一 `contentHash` 的请求在 30 秒内复用最近 SUCCESS 结果。目的：

- 用户反复点击（生成→不满意→再生成，或风险重检）不重复计费；
- 分类/风险的输入是确定性文本，短窗口内结果稳定，复用合理；
- 描述生成同样受益，但 30 秒后允许重新生成以获得不同文案。

实现用数据库查询最近一条同哈希 SUCCESS 日志（`findTop1…CreatedAtAfterOrderByIdDesc`），不引缓存中间件；日志表因此同时承担审计与短期缓存的职责。

**2026-12-08 复审修正**：风险检查缓存键补上 `productId` 维度。原实现只按“用户+内容哈希”命中，导致手工预检（无商品）后发布复核（有商品）复用空关联记录，管理端复核列表漏商品。现在同商品重复检测直接复用原日志；同内容跨商品复用结论但补写一条绑定当前商品、`latency_ms=0` 的日志，保证审计与复核列表可按商品追溯。

### 7. 风控为软拦截

HIGH 风险只在编辑器“保存并上架”时二次确认，管理端提供“高风险复核”抽屉人工处置。理由：

- 模型误判会直接伤害正常卖家，硬拦截不可接受；
- 真正的处置权应留在管理员（沿用既有 `POST /api/admin/products/{id}/block`，有审计日志）；
- 风险结果与内容哈希绑定，内容一改即视为过期，避免用旧结论处置新内容。

### 8. 分类结果只信任服务端集合

提示词给出启用分类清单，但**解析时再次校验** ID ∈ `CategoryService.list(false)`；不在集合内一律降级为 `null` 并让用户手选。不选“模型给什么存什么”，因为停用/不存在的分类会破坏发布校验与外键。

## 备选方案与否决理由

| 方案 | 否决理由 |
| --- | --- |
| 引入 LangChain4j / Spring AI | 依赖重、版本与 Spring Boot 4.2/Jackson 3 的兼容性未知；本轮只需单轮 JSON 调用 |
| 前端直连 DeepSeek | 密钥必然暴露；也无法统一限流/日志/降级 |
| 异步队列 + 回调 | 前端需要即时建议，异步会显著增加交互复杂度；当前 QPS 很低 |
| 用 `response_format=json_schema` 严格模式 | DeepSeek 当前对严格 schema 支持有限，JSON mode + 应用层校验更稳 |
| AI 结果直接写库 | 需要人工可撤销、可预览；直接写库会让错误结果成为业务数据 |
| HIGH 硬拦截 | 误判伤害正常用户；软拦截 + 人工复核更符合二手平台实际 |

## 后果

正面：

- 供应商可替换、错误可解释、日志可审计、关闭可一键。
- 测试不依赖外网，17 个 AI 用例覆盖成功/降级/限流/越权/缓存。
- AI 故障时商品发布流程完全可用（面板隐藏或提示）。

负面/已知限制：

- 提示词与解析逻辑耦合在 `AiService`，新增能力需改代码（未做提示词热更新/配置化）。
- 30 秒缓存依赖数据库，极端并发下可能重复调用（可接受，后续可加唯一约束优化）。
- 内存分页的风险复核接口单次最多扫描 1000 条日志，风险量极大时需改为 SQL 聚合。
- 上游 JSON 模式并非强 schema，字段语义错误（如编造价格）仍需用户预览把关；提示词已要求“不编造”，但不能保证。
