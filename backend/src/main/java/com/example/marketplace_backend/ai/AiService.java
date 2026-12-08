package com.example.marketplace_backend.ai;

import java.time.Instant;
import java.util.*;
import com.example.marketplace_backend.ai.client.*;
import com.example.marketplace_backend.ai.dto.AiDtos;
import com.example.marketplace_backend.ai.prompt.PromptRegistry;
import com.example.marketplace_backend.auth.CurrentUser;
import com.example.marketplace_backend.category.CategoryService;
import com.example.marketplace_backend.common.BusinessException;
import com.example.marketplace_backend.product.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * 第四轮 AI 业务：分类建议、描述生成/润色、内容风险预检。
 *
 * <p>约束（见 docs/第四轮AI方案.md D1–D11）：
 * 本类所有方法都不加 {@code @Transactional}，AI 调用可能持续数十秒，绝不能占用数据库事务；
 * 审计日志由 {@link AiCallLogService} 用 REQUIRES_NEW 独立提交。</p>
 */
@Service
public class AiService {
    private static final Logger log = LoggerFactory.getLogger(AiService.class);

    static final String CLASSIFY = "CLASSIFY";
    static final String DESCRIBE = "DESCRIBE";
    static final String RISK_CHECK = "RISK_CHECK";

    private static final double CLASSIFY_TEMPERATURE = 0.2;
    private static final int CLASSIFY_MAX_TOKENS = 300;
    private static final double DESCRIBE_TEMPERATURE = 0.7;
    private static final int DESCRIBE_MAX_TOKENS = 500;
    private static final double RISK_TEMPERATURE = 0.2;
    private static final int RISK_MAX_TOKENS = 300;

    private static final Map<Product.Condition, String> CONDITION_LABELS = Map.of(
            Product.Condition.NEW, "全新",
            Product.Condition.LIKE_NEW, "几乎全新",
            Product.Condition.GOOD, "轻微使用痕迹",
            Product.Condition.USED, "明显使用痕迹");

    private final AiProperties properties;
    private final LlmClient llm;
    private final PromptRegistry prompts;
    private final AiCallLogService callLogs;
    private final CategoryService categories;
    private final CurrentUser current;
    private final ProductRepository products;
    private final ObjectMapper mapper;

    public AiService(AiProperties properties, LlmClient llm, PromptRegistry prompts, AiCallLogService callLogs,
                     CategoryService categories, CurrentUser current, ProductRepository products, ObjectMapper mapper) {
        this.properties = properties;
        this.llm = llm;
        this.prompts = prompts;
        this.callLogs = callLogs;
        this.categories = categories;
        this.current = current;
        this.products = products;
        this.mapper = mapper;
    }

    public AiDtos.Status status() {
        return new AiDtos.Status(properties.configured(), properties.getProvider(), properties.getModel());
    }

    // ---------------------------------------------------------------- 分类

    public AiDtos.ClassifyResult classify(AiDtos.ClassifyInput input) {
        requireReady();
        Long userId = current.id();
        String title = input.title().strip();
        String description = input.description().strip();
        String hash = AiContentHash.of(title, description);

        List<CategoryService.View> enabled = categories.list(false);
        Map<Long, String> names = new LinkedHashMap<>();
        enabled.forEach(category -> names.put(category.id(), category.name()));

        Optional<AiCallLog> cached = callLogs.recentSuccess(CLASSIFY, userId, hash);
        if (cached.isPresent()) {
            AiDtos.ClassifyResult reuse = readClassifyCache(cached.get(), names);
            if (reuse != null) return reuse;
        }

        String userPrompt = "商品标题：" + title + "\n商品描述：" + truncate(description)
                + "\n\n可选分类（categoryId 与 categoryName）：\n" + categoryLines(enabled);

        Success<AiDtos.ClassifyResult> success = execute(CLASSIFY, PromptRegistry.CLASSIFY, userPrompt,
                CLASSIFY_TEMPERATURE, CLASSIFY_MAX_TOKENS, userId, null, hash,
                content -> parseClassify(content, names), this::classifyJson, ignored -> null);
        AiDtos.ClassifyResult value = success.value();
        return new AiDtos.ClassifyResult(value.categoryId(), value.categoryName(), value.reason(),
                value.alternatives(), hash, success.callId());
    }

    private AiDtos.ClassifyResult parseClassify(String content, Map<Long, String> names) {
        JsonNode node = requireObject(content);
        Long categoryId = node.hasNonNull("categoryId") && node.get("categoryId").isNumber()
                ? node.get("categoryId").asLong() : null;
        String categoryName = text(node, "categoryName");
        String reason = text(node, "reason");

        if (categoryId != null && !names.containsKey(categoryId)) {
            // D6：模型给出集合外 ID 一律降级为空，不猜测、不写库。
            categoryId = null;
            categoryName = null;
            reason = reason.isBlank() ? "未能确定合适的分类，请手动选择" : reason + "（分类不在可选范围内，已置空）";
        }
        if (categoryId == null) {
            categoryName = null;
        } else {
            categoryName = names.get(categoryId);
        }
        List<AiDtos.Alternative> alternatives = new ArrayList<>();
        JsonNode array = node.path("alternatives");
        if (array.isArray()) {
            for (JsonNode item : array) {
                if (alternatives.size() >= 2) break;
                if (!item.path("categoryId").isNumber()) continue;
                long id = item.path("categoryId").asLong();
                if (!names.containsKey(id) || (categoryId != null && id == categoryId)) continue;
                alternatives.add(new AiDtos.Alternative(id, names.get(id), text(item, "reason")));
            }
        }
        return new AiDtos.ClassifyResult(categoryId, categoryName, limit(reason, 200), alternatives, null, null);
    }

    private String classifyJson(AiDtos.ClassifyResult value) {
        ObjectNode node = mapper.createObjectNode();
        if (value.categoryId() == null) node.putNull("categoryId"); else node.put("categoryId", value.categoryId());
        if (value.categoryName() == null) node.putNull("categoryName"); else node.put("categoryName", value.categoryName());
        node.put("reason", value.reason());
        ArrayNode alternatives = node.putArray("alternatives");
        for (AiDtos.Alternative item : value.alternatives()) {
            ObjectNode alt = alternatives.addObject();
            alt.put("categoryId", item.categoryId());
            alt.put("categoryName", item.categoryName());
            alt.put("reason", item.reason());
        }
        return mapper.writeValueAsString(node);
    }

    private AiDtos.ClassifyResult readClassifyCache(AiCallLog entry, Map<Long, String> names) {
        try {
            JsonNode node = mapper.readTree(entry.resultJson);
            Long categoryId = node.hasNonNull("categoryId") ? node.get("categoryId").asLong() : null;
            // 缓存也要按“当前启用分类”重新校验：分类在 30 秒窗口内被停用或删除时视为未命中，
            // 否则用户采纳缓存里的分类后，会在保存/上架阶段被 activeCategory 拒绝。
            if (categoryId != null && !names.containsKey(categoryId)) return null;
            List<AiDtos.Alternative> alternatives = new ArrayList<>();
            JsonNode array = node.path("alternatives");
            if (array.isArray()) {
                for (JsonNode item : array) {
                    if (alternatives.size() >= 2) break;
                    if (!item.hasNonNull("categoryId")) continue;
                    long id = item.get("categoryId").asLong();
                    if (!names.containsKey(id) || (categoryId != null && id == categoryId)) continue;
                    alternatives.add(new AiDtos.Alternative(id, names.get(id), text(item, "reason")));
                }
            }
            return new AiDtos.ClassifyResult(categoryId, categoryId == null ? null : names.get(categoryId),
                    text(node, "reason"), alternatives, entry.contentHash, entry.id);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    // ---------------------------------------------------------------- 描述

    public AiDtos.DescribeResult describe(AiDtos.DescribeInput input) {
        requireReady();
        Long userId = current.id();
        String title = input.title().strip();
        String description = input.description() == null ? "" : input.description().strip();
        boolean polish = input.mode() == AiDtos.Mode.POLISH;
        if (polish && description.isBlank()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "润色模式需要先填写现有描述");
        }
        String userPrompt = describePrompt(input, title, description, polish);
        // 缓存键只覆盖真正进入提示词的文本：GENERATE 不包含商品描述、POLISH 用截断后的描述，
        // 既避免“改了模型看不到的字段”也触发付费调用，也避免超长描述尾部差异导致同一段提示词重复调用。
        String hash = AiContentHash.ofPrompt(prompts.system(PromptRegistry.DESCRIBE), userPrompt);

        // refresh=true（前端“重新生成”）跳过 30 秒缓存，强制重新调用模型。
        if (!Boolean.TRUE.equals(input.refresh())) {
            Optional<AiCallLog> cached = callLogs.recentSuccess(DESCRIBE, userId, hash);
            if (cached.isPresent()) {
                AiDtos.DescribeResult reuse = readDescribeCache(cached.get());
                if (reuse != null) return reuse;
            }
        }

        Success<AiDtos.DescribeResult> success = execute(DESCRIBE, PromptRegistry.DESCRIBE, userPrompt,
                DESCRIBE_TEMPERATURE, DESCRIBE_MAX_TOKENS, userId, null, hash,
                this::parseDescribe, this::describeJson, ignored -> null);
        return new AiDtos.DescribeResult(success.value().description(), success.value().notes(), success.callId());
    }

    private String describePrompt(AiDtos.DescribeInput input, String title, String description, boolean polish) {
        StringBuilder prompt = new StringBuilder(polish
                ? "任务：润色下面的二手商品描述，保留全部事实，删除夸大和不确定的表述。\n"
                : "任务：为下面的二手商品生成一段全新的中文描述。\n");
        prompt.append("商品标题：").append(title).append('\n')
                .append("成色：").append(CONDITION_LABELS.getOrDefault(input.condition(), input.condition().name())).append('\n')
                .append("价格：¥").append(money(input.price())).append('\n');
        if (input.originalPrice() != null) prompt.append("原价：¥").append(money(input.originalPrice())).append('\n');
        if (input.location() != null && !input.location().isBlank()) {
            prompt.append("所在地：").append(input.location().strip()).append('\n');
        }
        if (polish) prompt.append("现有描述：").append(truncate(description)).append('\n');
        return prompt.toString();
    }

    private AiDtos.DescribeResult parseDescribe(String content) {
        JsonNode node = requireObject(content);
        String description = text(node, "description");
        if (description.isBlank()) throw new JsonShapeException("description 为空");
        description = stripFences(description);
        if (description.length() > 2000) description = description.substring(0, 2000);
        return new AiDtos.DescribeResult(description, limit(text(node, "notes"), 200), null);
    }

    private String describeJson(AiDtos.DescribeResult value) {
        ObjectNode node = mapper.createObjectNode();
        node.put("description", value.description());
        node.put("notes", value.notes());
        return mapper.writeValueAsString(node);
    }

    private AiDtos.DescribeResult readDescribeCache(AiCallLog entry) {
        try {
            JsonNode node = mapper.readTree(entry.resultJson);
            String description = text(node, "description");
            if (description.isBlank()) return null;
            return new AiDtos.DescribeResult(description, text(node, "notes"), entry.id);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    // ---------------------------------------------------------------- 风险

    public AiDtos.RiskResult riskCheck(AiDtos.RiskInput input) {
        requireReady();
        Long userId = current.id();
        String title = input.title().strip();
        String description = input.description().strip();
        Long productId = input.productId();
        if (productId != null) {
            Product product = products.findById(productId)
                    .orElseThrow(() -> new BusinessException(HttpStatus.NOT_FOUND, "商品不存在"));
            if (!Objects.equals(product.sellerId, userId)) {
                throw new BusinessException(HttpStatus.FORBIDDEN, "只能检查自己的商品");
            }
        }
        String hash = AiContentHash.of(title, description);

        // 先按商品维度命中：同一商品同内容的重复请求直接复用，不会产生多余日志。
        Optional<AiCallLog> sameProduct = callLogs.recentRiskSuccess(userId, hash, productId);
        if (sameProduct.isPresent()) {
            AiDtos.RiskResult reuse = readRiskCache(sameProduct.get());
            if (reuse != null) return reuse;
        }

        // 再按内容维度命中：手工预检或同文案的另一件商品刚检测过，结论可以直接复用，
        // 但必须为当前商品补一条绑定 productId 的日志，管理端复核列表才能看到这件商品。
        // 复用记录 latency_ms=0，表示没有再次调用模型。
        Optional<AiCallLog> sameContent = callLogs.recentSuccess(RISK_CHECK, userId, hash);
        if (sameContent.isPresent()) {
            AiCallLog entry = sameContent.get();
            AiDtos.RiskResult reuse = readRiskCache(entry);
            if (reuse != null) {
                Long callId = productId == null ? entry.id
                        : callLogs.recordQuietly(RISK_CHECK, userId, productId, entry.model, AiCallLog.Status.SUCCESS,
                                null, entry.riskLevel, hash, 0, entry.resultJson);
                // 日志写入失败时退回原记录，审计降级不阻断用户拿到检测结论。
                return new AiDtos.RiskResult(reuse.level(), reuse.reasons(), reuse.suggestions(), hash, Instant.now(),
                        callId == null ? entry.id : callId);
            }
        }

        String userPrompt = "商品标题：" + title + "\n商品描述：" + truncate(description);
        Success<AiDtos.RiskResult> success = execute(RISK_CHECK, PromptRegistry.RISK, userPrompt,
                RISK_TEMPERATURE, RISK_MAX_TOKENS, userId, productId, hash,
                this::parseRisk, this::riskJson, AiDtos.RiskResult::level);
        return new AiDtos.RiskResult(success.value().level(), success.value().reasons(), success.value().suggestions(),
                hash, Instant.now(), success.callId());
    }

    private AiDtos.RiskResult parseRisk(String content) {
        JsonNode node = requireObject(content);
        String level = text(node, "level").toUpperCase(Locale.ROOT);
        if (!Set.of("LOW", "MEDIUM", "HIGH").contains(level)) {
            throw new JsonShapeException("level 非法: " + level);
        }
        List<String> reasons = stringArray(node.path("reasons"), 3);
        List<String> suggestions = stringArray(node.path("suggestions"), 3);
        if ("HIGH".equals(level) && reasons.isEmpty()) {
            reasons = List.of("模型判定为高风险，但未给出具体原因，请人工复核");
        }
        return new AiDtos.RiskResult(level, reasons, suggestions, null, null, null);
    }

    private String riskJson(AiDtos.RiskResult value) {
        ObjectNode node = mapper.createObjectNode();
        node.put("level", value.level());
        ArrayNode reasons = node.putArray("reasons");
        value.reasons().forEach(reasons::add);
        ArrayNode suggestions = node.putArray("suggestions");
        value.suggestions().forEach(suggestions::add);
        return mapper.writeValueAsString(node);
    }

    private AiDtos.RiskResult readRiskCache(AiCallLog entry) {
        try {
            JsonNode node = mapper.readTree(entry.resultJson);
            String level = text(node, "level");
            if (level.isBlank()) return null;
            return new AiDtos.RiskResult(level, stringArray(node.path("reasons"), 3),
                    stringArray(node.path("suggestions"), 3), entry.contentHash, entry.createdAt, entry.id);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    // ---------------------------------------------------------------- 调用与审计

    private record Success<T>(T value, Long callId, long latencyMs) {}

    private <T> Success<T> execute(String callType, String promptName, String userPrompt,
                                   double temperature, int maxTokens, Long userId, Long productId,
                                   String contentHash, ContentParser<T> parser, java.util.function.Function<T, String> toJson,
                                   java.util.function.Function<T, String> riskLevel) {
        String systemPrompt = prompts.system(promptName);
        List<LlmClient.Message> messages = List.of(LlmClient.Message.system(systemPrompt),
                LlmClient.Message.user(userPrompt));
        long started = System.nanoTime();
        RuntimeException lastShapeError = null;
        String lastModel = properties.getModel();

        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                LlmClient.Completion completion = llm.complete(messages, temperature, maxTokens);
                lastModel = completion.model();
                T parsed = parser.parse(completion.content());
                long latency = (System.nanoTime() - started) / 1_000_000L;
                Long callId = callLogs.recordQuietly(callType, userId, productId, lastModel, AiCallLog.Status.SUCCESS,
                        null, riskLevel.apply(parsed), contentHash, (int) latency, toJson.apply(parsed));
                return new Success<>(parsed, callId, latency);
            } catch (LlmException ex) {
                if (ex.getKind() == LlmException.Kind.BAD_RESPONSE && attempt == 1) {
                    messages = correction(messages);
                    lastShapeError = ex;
                    continue;
                }
                long latency = (System.nanoTime() - started) / 1_000_000L;
                callLogs.recordQuietly(callType, userId, productId, lastModel, AiCallLog.Status.FAILED,
                        AiErrors.code(ex.getKind()), null, contentHash, (int) latency, failureJson(ex));
                log.warn("AI {} failed: kind={}", callType, ex.getKind());
                throw AiErrors.toBusiness(ex);
            } catch (JsonShapeException ex) {
                lastShapeError = ex;
                if (attempt == 1) {
                    messages = correction(messages);
                    continue;
                }
            }
        }

        long latency = (System.nanoTime() - started) / 1_000_000L;
        String detail = lastShapeError == null ? "unknown" : lastShapeError.getMessage();
        callLogs.recordQuietly(callType, userId, productId, lastModel, AiCallLog.Status.INVALID,
                AiErrors.BAD_RESPONSE, null, contentHash, (int) latency, "{\"error\":\"" + escape(detail) + "\"}");
        throw new BusinessException(HttpStatus.BAD_GATEWAY, "AI 返回内容无法解析，请稍后重试");
    }

    private static List<LlmClient.Message> correction(List<LlmClient.Message> messages) {
        String correction = "上一次输出无法解析或不符合要求。请只返回合法 JSON 对象，不要包含 Markdown 代码块、注释或解释。";
        List<LlmClient.Message> next = new ArrayList<>(messages);
        next.add(LlmClient.Message.user(correction));
        return List.copyOf(next);
    }

    private static String failureJson(LlmException ex) {
        return "{\"errorCode\":\"" + AiErrors.code(ex.getKind()) + "\"}";
    }

    private void requireReady() {
        if (!properties.configured()) throw AiErrors.disabled();
    }

    // ---------------------------------------------------------------- 解析工具

    private JsonNode requireObject(String content) {
        JsonNode node;
        try {
            node = mapper.readTree(content);
        } catch (RuntimeException ex) {
            throw new JsonShapeException("不是合法 JSON");
        }
        if (node == null || !node.isObject()) throw new JsonShapeException("JSON 不是对象");
        return node;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isNull() || value.isMissingNode()) return "";
        return value.asText().strip();
    }

    private static List<String> stringArray(JsonNode array, int limit) {
        if (array == null || !array.isArray()) return List.of();
        List<String> values = new ArrayList<>();
        for (JsonNode item : array) {
            if (item.isNull()) continue;
            String text = item.asText().strip();
            if (!text.isBlank()) values.add(limit(text, 200));
            if (values.size() >= limit) break;
        }
        return List.copyOf(values);
    }

    private String truncate(String description) {
        return limit(description, properties.getMaxInputChars(), "…（内容过长，已截断）");
    }

    private static String limit(String value, int max) {
        return limit(value, max, "…");
    }

    private static String limit(String value, int max, String suffix) {
        if (value == null) return "";
        String text = value.strip();
        if (text.length() <= max) return text;
        int cut = Math.max(0, max - suffix.length());
        return text.substring(0, cut) + suffix;
    }

    private static String stripFences(String content) {
        String text = content.strip();
        if (!text.startsWith("```")) return text;
        int firstNewline = text.indexOf('\n');
        if (firstNewline < 0) return text;
        String inner = text.substring(firstNewline + 1);
        if (inner.endsWith("```")) inner = inner.substring(0, inner.length() - 3);
        return inner.strip();
    }

    private static String categoryLines(List<CategoryService.View> enabled) {
        StringBuilder builder = new StringBuilder();
        for (CategoryService.View category : enabled) {
            builder.append("- ").append(category.id()).append("  ").append(category.name()).append('\n');
        }
        return builder.toString();
    }

    private static String money(java.math.BigDecimal value) {
        return value == null ? "" : value.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    @FunctionalInterface
    private interface ContentParser<T> {
        T parse(String content);
    }

    private static class JsonShapeException extends RuntimeException {
        JsonShapeException(String message) { super(message); }
    }
}
