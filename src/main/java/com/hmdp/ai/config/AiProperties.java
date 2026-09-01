package com.hmdp.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI/Agent 相关配置，绑定application.yml中的ai前缀
 * 兼容任何OpenAI协议的大模型服务（GLM/DeepSeek/OpenAI/本地mock等）
 */
@Component
@ConfigurationProperties(prefix = "ai")
public class AiProperties {

    /** OpenAI兼容服务地址，如 https://open.bigmodel.cn/api/paas/v4 */
    private String baseUrl = "http://127.0.0.1:18081/v1";

    /** API Key */
    private String apiKey = "test-key";

    /** 模型名 */
    private String model = "mock-model";

    /** Agent单次对话最大工具调用轮数（防止死循环） */
    private int maxIterations = 6;

    /** 会话记忆保留的最近消息条数 */
    private int memorySize = 16;

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public int getMaxIterations() {
        return maxIterations;
    }

    public void setMaxIterations(int maxIterations) {
        this.maxIterations = maxIterations;
    }

    public int getMemorySize() {
        return memorySize;
    }

    public void setMemorySize(int memorySize) {
        this.memorySize = memorySize;
    }
}
