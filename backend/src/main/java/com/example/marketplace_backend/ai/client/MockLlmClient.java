package com.example.marketplace_backend.ai.client;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * 仅测试/本地演示使用的脚本化 LLM 客户端。
 * 通过队列预置每次调用的成功内容或失败原因，AiService 的降级、纠错与日志逻辑
 * 因此可以在不访问外网的情况下被完整覆盖。
 */
@Component
@ConditionalOnProperty(prefix = "app.ai", name = "provider", havingValue = "mock")
public class MockLlmClient implements LlmClient {
    private final Deque<Object> scripted = new ConcurrentLinkedDeque<>();
    private final List<List<Message>> requests = new CopyOnWriteArrayList<>();
    private volatile String fallbackContent;

    public void enqueueJson(String content) {
        scripted.addLast(content);
    }

    public void enqueueFailure(LlmException failure) {
        scripted.addLast(failure);
    }

    public void fallback(String content) {
        this.fallbackContent = content;
    }

    public void reset() {
        scripted.clear();
        requests.clear();
        fallbackContent = null;
    }

    public List<List<Message>> requests() {
        return List.copyOf(requests);
    }

    public String lastUserPrompt() {
        if (requests.isEmpty()) return null;
        List<Message> messages = requests.get(requests.size() - 1);
        for (int i = messages.size() - 1; i >= 0; i--) {
            if ("user".equals(messages.get(i).role())) return messages.get(i).content();
        }
        return null;
    }

    @Override
    public Completion complete(List<Message> messages, double temperature, int maxTokens) {
        requests.add(List.copyOf(messages));
        Object next = scripted.pollFirst();
        if (next instanceof LlmException failure) throw failure;
        String content = next instanceof String value ? value : fallbackContent;
        if (content == null) {
            throw LlmException.unavailable("mock 客户端未配置响应", null);
        }
        return new Completion(content, "mock-model", 12, 20, 5L, content);
    }
}
