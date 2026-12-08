package com.example.marketplace_backend.ai.prompt;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/**
 * 提示词集中管理：启动时从 classpath:prompts/*.txt 一次性加载并校验，
 * 缺失时直接启动失败，避免上线后才发现提示词丢了。
 */
@Component
public class PromptRegistry {
    public static final String CLASSIFY = "classify";
    public static final String DESCRIBE = "describe";
    public static final String RISK = "risk";

    private final Map<String, String> prompts;

    public PromptRegistry() {
        Map<String, String> loaded = new LinkedHashMap<>();
        for (String name : List.of(CLASSIFY, DESCRIBE, RISK)) {
            loaded.put(name, read(name));
        }
        this.prompts = Collections.unmodifiableMap(loaded);
    }

    public String system(String name) {
        String prompt = prompts.get(name);
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("未知或为空的提示词: " + name);
        }
        return prompt;
    }

    private static String read(String name) {
        ClassPathResource resource = new ClassPathResource("prompts/" + name + ".txt");
        try (var input = resource.getInputStream()) {
            String text = new String(input.readAllBytes(), StandardCharsets.UTF_8).strip();
            if (text.isBlank()) throw new IllegalStateException("提示词为空: prompts/" + name + ".txt");
            return text;
        } catch (IOException ex) {
            throw new IllegalStateException("无法加载提示词: prompts/" + name + ".txt", ex);
        }
    }
}
