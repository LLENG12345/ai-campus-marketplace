package com.example.marketplace_backend.ai.client;

import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import com.example.marketplace_backend.ai.AiProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * DeepSeek（OpenAI 兼容）客户端。只做 HTTP 与协议层的事：
 * 组装请求、超时、429/5xx 单次重试、解析 choices[0].message.content。
 * 提示词、业务校验、降级与日志都由上层负责。
 */
@Component
@ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "deepseek", matchIfMissing = true)
public class DeepSeekClient implements LlmClient {
    private static final Logger log = LoggerFactory.getLogger(DeepSeekClient.class);
    private static final long RETRY_DELAY_MILLIS = 300L;

    private final AiProperties properties;
    private final ObjectMapper mapper;
    private final HttpClient http;

    public DeepSeekClient(AiProperties properties, ObjectMapper mapper) {
        this.properties = properties;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getTimeout().getConnectMs()))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public Completion complete(List<Message> messages, double temperature, int maxTokens) {
        String apiKey = properties.getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            throw new LlmException(LlmException.Kind.CONFIG_INVALID, "未配置 AI 密钥");
        }
        String body = requestBody(messages, temperature, maxTokens);
        URI uri = URI.create(properties.getBaseUrl() + "/chat/completions");
        long started = System.nanoTime();
        HttpResponse<String> response = send(uri, body, apiKey);
        if ((response.statusCode() == 429 || response.statusCode() >= 500) && response.statusCode() != 501) {
            // 只重试一次，且给上游一个很短的恢复窗口；总耗时由 read timeout 兜底。
            sleepQuietly();
            response = send(uri, body, apiKey);
        }
        long latencyMs = (System.nanoTime() - started) / 1_000_000L;
        return interpret(response, latencyMs);
    }

    private String requestBody(List<Message> messages, double temperature, int maxTokens) {
        ObjectNode root = mapper.createObjectNode();
        root.put("model", properties.getModel());
        ArrayNode array = root.putArray("messages");
        for (Message message : messages) {
            ObjectNode item = array.addObject();
            item.put("role", message.role());
            item.put("content", message.content());
        }
        root.put("temperature", temperature);
        root.put("max_tokens", maxTokens);
        root.put("stream", false);
        ObjectNode format = root.putObject("response_format");
        format.put("type", "json_object");
        return mapper.writeValueAsString(root);
    }

    private HttpResponse<String> send(URI uri, String body, String apiKey) {
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(properties.getTimeout().getReadMs()))
                .header("Content-Type", "application/json; charset=utf-8")
                .header("Accept", "application/json")
                .header("Authorization", "Bearer " + apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException ex) {
            throw LlmException.timeout(ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw LlmException.unavailable("AI 调用被中断", ex);
        } catch (IOException ex) {
            throw LlmException.unavailable("无法连接 AI 服务", ex);
        }
    }

    private Completion interpret(HttpResponse<String> response, long latencyMs) {
        int status = response.statusCode();
        String raw = response.body() == null ? "" : response.body();
        if (status == 401 || status == 403) {
            throw new LlmException(LlmException.Kind.CONFIG_INVALID, "AI 密钥无效或权限不足");
        }
        if (status == 429) {
            throw new LlmException(LlmException.Kind.RATE_LIMITED, "AI 服务限流",
                    retryAfter(response), null);
        }
        if (status == 402) {
            throw new LlmException(LlmException.Kind.UNAVAILABLE, "AI 账户余额不足");
        }
        if (status >= 500) {
            throw new LlmException(LlmException.Kind.UNAVAILABLE, "AI 服务暂时不可用（" + status + "）");
        }
        if (status < 200 || status >= 300) {
            // 其余 4xx（参数/额度等）对业务来说都是配置或请求问题，按不可用处理，细节只进服务端日志。
            log.warn("LLM request rejected: status={} body={}", status, abbreviate(raw));
            throw new LlmException(LlmException.Kind.UNAVAILABLE, "AI 服务拒绝请求（" + status + "）");
        }
        try {
            JsonNode root = mapper.readTree(raw);
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                throw LlmException.badResponse("AI 响应缺少 choices");
            }
            String content = choices.get(0).path("message").path("content").asText("");
            if (content.isBlank()) {
                throw LlmException.badResponse("AI 响应内容为空");
            }
            JsonNode usage = root.path("usage");
            String model = root.path("model").asText(properties.getModel());
            return new Completion(stripFences(content), model,
                    usage.path("prompt_tokens").asInt(0),
                    usage.path("completion_tokens").asInt(0),
                    latencyMs, raw);
        } catch (LlmException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            log.warn("Unparseable LLM envelope: {}", abbreviate(raw));
            throw LlmException.badResponse("AI 响应格式非法");
        }
    }

    private static Integer retryAfter(HttpResponse<String> response) {
        return response.headers().firstValue("Retry-After").flatMap(value -> {
            try {
                return Optional.of(Integer.parseInt(value.strip()));
            } catch (NumberFormatException ignored) {
                return Optional.empty();
            }
        }).orElse(null);
    }

    private static void sleepQuietly() {
        try {
            Thread.sleep(RETRY_DELAY_MILLIS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    /** 去掉 ```json ... ``` 围栏；上游偶尔不遵守 response_format。 */
    static String stripFences(String content) {
        String text = content.strip();
        if (!text.startsWith("```")) return text;
        int firstNewline = text.indexOf('\n');
        if (firstNewline < 0) return text;
        String inner = text.substring(firstNewline + 1);
        if (inner.endsWith("```")) {
            inner = inner.substring(0, inner.length() - 3);
        }
        return inner.strip();
    }

    private static String abbreviate(String value) {
        if (value == null) return "";
        return value.length() <= 300 ? value : value.substring(0, 300) + "...";
    }
}
