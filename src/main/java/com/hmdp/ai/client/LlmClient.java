package com.hmdp.ai.client;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.hmdp.ai.config.AiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.annotation.Resource;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * OpenAI协议兼容的大模型客户端
 * 负责与 /chat/completions 通信，返回assistant消息（可能包含tool_calls）
 */
@Slf4j
@Component
public class LlmClient {

    @Resource
    private AiProperties aiProperties;

    /**
     * 发起一次对话补全
     * @param messages 消息列表（system/user/assistant/tool）
     * @param tools 工具JSON Schema列表，可为null表示不启用工具
     * @return assistant消息Map：role、content、tool_calls(可选)
     */
    public Map<String, Object> chat(List<Map<String, Object>> messages, List<Map<String, Object>> tools) {
        Map<String, Object> body = new HashMap<>();
        body.put("model", aiProperties.getModel());
        body.put("messages", messages);
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools);
        }

        String resp = HttpUtil.createPost(aiProperties.getBaseUrl() + "/chat/completions")
                .header("Authorization", "Bearer " + aiProperties.getApiKey())
                .header("Content-Type", "application/json")
                .body(JSONUtil.toJsonStr(body))
                .timeout(60000)
                .execute().body();

        log.debug("LLM响应: {}", StrUtil.brief(resp, 500));
        JSONObject json = JSONUtil.parseObj(resp);
        JSONArray choices = json.getJSONArray("choices");
        if (choices == null || choices.isEmpty()) {
            throw new RuntimeException("LLM服务响应异常: " + StrUtil.brief(resp, 200));
        }
        JSONObject message = choices.getJSONObject(0).getJSONObject("message");
        Map<String, Object> result = JSONUtil.toBean(message, Map.class);
        // OpenAI兼容服务在仅返回tool_calls时通常会把content设为null。
        // 统一成Java null，避免调用方将JSONNull强转为String。
        Object content = result.get("content");
        if (content != null && "null".equalsIgnoreCase(content.toString())) {
            result.put("content", null);
        }
        return result;
    }
}
