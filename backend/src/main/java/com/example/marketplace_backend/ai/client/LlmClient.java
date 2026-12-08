package com.example.marketplace_backend.ai.client;

import java.util.List;

/**
 * LLM 供应商抽象。业务层只依赖本接口，便于在 DeepSeek、Mock 或后续其他
 * OpenAI 兼容供应商之间切换（ADR-006）。
 */
public interface LlmClient {
    record Message(String role, String content) {
        public static Message system(String content) { return new Message("system", content); }
        public static Message user(String content) { return new Message("user", content); }
        public static Message assistant(String content) { return new Message("assistant", content); }
    }

    /**
     * @param content         模型返回的纯文本（已去掉可能的 Markdown 代码围栏）
     * @param model           上游实际使用的模型名
     * @param promptTokens    上游返回的输入 token 数，未知时为 0
     * @param completionTokens 上游返回的输出 token 数，未知时为 0
     * @param latencyMs       本次 HTTP 调用耗时
     * @param rawResponse     上游响应体原文，仅用于本地诊断，绝不写入日志表
     */
    record Completion(String content, String model, int promptTokens, int completionTokens,
                      long latencyMs, String rawResponse) {}

    Completion complete(List<Message> messages, double temperature, int maxTokens) throws LlmException;
}
