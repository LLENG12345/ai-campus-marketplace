package com.example.marketplace_backend.ai;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;

/**
 * 内容指纹：规范化（去首尾空白、连续空白折叠为单空格、转小写）后对
 * “标题 + \n + 描述”做 SHA-256，返回 64 位小写十六进制。
 * 风控结果的新鲜度判断完全依赖该指纹，因此规范化规则必须稳定。
 */
public final class AiContentHash {
    private AiContentHash() {}

    public static String of(String title, String description) {
        String canonical = normalize(title) + "\n" + normalize(description);
        return sha256(canonical);
    }

    /**
     * 提示词指纹：直接对“实际发给模型的 system + user 文本”做哈希。
     * 缓存键因此始终与提示词一致，不会因为改了模型看不到的字段、或描述被截断而产生假差异。
     */
    public static String ofPrompt(String systemPrompt, String userPrompt) {
        return sha256("SYSTEM\n" + normalize(systemPrompt) + "\nUSER\n" + normalize(userPrompt));
    }

    public static String normalize(String value) {
        if (value == null) return "";
        return value.strip().replaceAll("[\\s\\p{Z}]+", " ").toLowerCase(Locale.ROOT);
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("当前 JVM 不支持 SHA-256", ex);
        }
    }
}
