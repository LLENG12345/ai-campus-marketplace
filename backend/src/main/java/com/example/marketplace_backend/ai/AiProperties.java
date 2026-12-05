package com.example.marketplace_backend.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI 能力配置。密钥只允许出现在被 git 忽略的 config/application-local.properties
 * 或环境变量 APP_AI_API_KEY 中，绝不写入仓库内会被提交的文件。
 */
@Component
@ConfigurationProperties(prefix = "app.ai")
public class AiProperties {
    private boolean enabled;
    private String baseUrl = "https://api.deepseek.com";
    private String model = "deepseek-chat";
    private String apiKey = "";
    private String provider = "deepseek";
    private int maxInputChars = 2000;
    private final Timeout timeout = new Timeout();
    private final RateLimit rateLimit = new RateLimit();

    /** 只有显式启用且配置了密钥时才允许真正调用上游。 */
    public boolean configured() {
        return enabled && apiKey != null && !apiKey.isBlank();
    }

    public int effectiveMaxInputChars() {
        return maxInputChars > 0 ? maxInputChars : 2000;
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }

    public String getBaseUrl() { return trimTrailingSlash(baseUrl); }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }

    public String getModel() { return model == null || model.isBlank() ? "deepseek-chat" : model; }
    public void setModel(String model) { this.model = model; }

    public String getApiKey() { return apiKey; }
    public void setApiKey(String apiKey) { this.apiKey = apiKey; }

    public String getProvider() { return provider == null || provider.isBlank() ? "deepseek" : provider; }
    public void setProvider(String provider) { this.provider = provider; }

    public int getMaxInputChars() { return effectiveMaxInputChars(); }
    public void setMaxInputChars(int maxInputChars) { this.maxInputChars = maxInputChars; }

    public Timeout getTimeout() { return timeout; }
    public RateLimit getRateLimit() { return rateLimit; }

    private static String trimTrailingSlash(String value) {
        if (value == null || value.isBlank()) return "https://api.deepseek.com";
        String trimmed = value.strip();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    public static class Timeout {
        private long connectMs = 3000;
        private long readMs = 20000;

        public long getConnectMs() { return connectMs > 0 ? connectMs : 3000; }
        public void setConnectMs(long connectMs) { this.connectMs = connectMs; }

        public long getReadMs() { return readMs > 0 ? readMs : 20000; }
        public void setReadMs(long readMs) { this.readMs = readMs; }
    }

    public static class RateLimit {
        private int perMinute = 10;

        public int getPerMinute() { return perMinute > 0 ? perMinute : 10; }
        public void setPerMinute(int perMinute) { this.perMinute = perMinute; }
    }
}
