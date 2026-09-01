package com.hmdp.ai.service;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.hmdp.ai.client.LlmClient;
import com.hmdp.ai.config.AiProperties;
import com.hmdp.ai.tools.AgentTool;
import com.hmdp.ai.tools.HmdpTools;
import com.hmdp.entity.Blog;
import com.hmdp.service.IBlogService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * AI探店助手Agent核心：
 * 1. 维护会话记忆（Redis，多轮对话）
 * 2. ReAct循环：模型思考 -> 决定调用哪个工具 -> 执行工具 -> 把观测结果喂回模型 -> 直到给出最终答案
 * 3. 工具即本项目的真实业务Service（查店铺/类型/优惠券/笔记/附近商铺），保证回答有真实数据支撑
 */
@Slf4j
@Service
public class AgentService {

    private static final String SESSION_KEY = "ai:agent:session:";
    private static final String SYSTEM_PROMPT =
            "你是'点评App'里的AI探店助手，帮助用户推荐商铺、查询优惠券和达人笔记。\n" +
            "规则：\n" +
            "1. 你必须通过调用工具获取真实的商铺、优惠券、笔记数据，禁止编造店名、价格和评分；\n" +
            "2. 当用户提到'美食/火锅/KTV'等类别词时，先用listShopTypes把类别映射为typeId；\n" +
            "3. 用户给出位置需求时，可调用nearbyShops按经纬度查询附近商铺；\n" +
            "4. 推荐时结合销量(sold)、评分(score)、人均价格(avgPrice)和优惠券，给出理由；\n" +
            "5. 用简洁友好的中文回答，推荐结果控制在3家以内，注明店铺id、人均价格和推荐理由。";

    @Resource
    private LlmClient llmClient;

    @Resource
    private HmdpTools hmdpTools;

    @Resource
    private AiProperties aiProperties;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    /**
     * Agent对话入口
     * @param sessionId 会话id（前端生成uuid，用于多轮记忆）
     * @param message 用户消息
     * @return reply: 最终回答; toolTrace: 本轮工具调用轨迹（便于观测/调试）
     */
    public Map<String, Object> chat(String sessionId, String message) {
        // 1.加载会话记忆
        List<Map<String, Object>> messages = loadMemory(sessionId);
        messages.add(message("user", message, null));

        // 2.ReAct循环：最多maxIterations轮工具调用
        List<String> toolTrace = new ArrayList<>();
        String reply = null;
        for (int i = 0; i < aiProperties.getMaxIterations(); i++) {
            Map<String, Object> assistant = llmClient.chat(messages, toolSchemas());
            String content = StrUtil.nullToEmpty((String) assistant.get("content"));
            JSONArray toolCalls = toToolCalls(assistant.get("tool_calls"));

            // 2.1.模型不再调用工具，说明已经给出最终答案
            if (toolCalls == null || toolCalls.isEmpty()) {
                reply = content;
                break;
            }

            // 2.2.把assistant的工具调用意图原样放回上下文
            messages.add(assistant);

            // 2.3.逐个执行工具，并把观测结果作为tool消息追加
            for (int j = 0; j < toolCalls.size(); j++) {
                JSONObject call = toolCalls.getJSONObject(j);
                String callId = call.getStr("id", "call_" + j);
                JSONObject function = call.getJSONObject("function");
                String name = function.getStr("name");
                String result = executeTool(name, function.getStr("arguments", "{}"));
                toolTrace.add(name);
                messages.add(toolMessage(callId, result));
            }
        }

        // 3.超过轮数上限的兜底回答
        if (reply == null) {
            reply = "抱歉，这个问题有点复杂，我思考的步数达到上限了。你可以换个更具体的问法，比如：'推荐一家人均100以内、销量高的美食店'";
        }

        // 4.保存会话记忆（含最终回答）
        messages.add(message("assistant", reply, null));
        saveMemory(sessionId, messages);

        // 5.组装返回
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reply", reply);
        result.put("toolTrace", toolTrace);
        return result;
    }

    /**
     * 执行单个工具调用，异常统一兜底为错误文本，保证循环不中断
     */
    private String executeTool(String name, String argumentsJson) {
        for (AgentTool tool : hmdpTools.all()) {
            if (tool.name().equals(name)) {
                try {
                    JSONObject args = JSONUtil.parseObj(argumentsJson);
                    Map<String, Object> argMap = new HashMap<>();
                    for (String key : args.keySet()) {
                        argMap.put(key, args.get(key));
                    }
                    return tool.execute(argMap);
                } catch (Exception e) {
                    log.error("工具{}执行失败: {}", name, e.getMessage());
                    return "工具执行出错: " + e.getMessage();
                }
            }
        }
        return "工具" + name + "不存在";
    }

    // ---------------- 会话记忆（Redis） ----------------

    private List<Map<String, Object>> loadMemory(String sessionId) {
        String json = stringRedisTemplate.opsForValue().get(SESSION_KEY + sessionId);
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(message("system", SYSTEM_PROMPT, null));
        if (StrUtil.isBlank(json)) {
            return messages;
        }
        for (Object o : JSONUtil.parseArray(json)) {
            JSONObject jo = (JSONObject) o;
            String role = jo.getStr("role");
            if ("system".equals(role) || "tool".equals(role) || jo.containsKey("tool_calls")) {
                continue;
            }
            String content = jo.getStr("content");
            if (StrUtil.isNotBlank(content)) {
                messages.add(message(role, content, null));
            }
        }
        return messages;
    }

    private void saveMemory(String sessionId, List<Map<String, Object>> messages) {
        // 只跨请求保存普通对话，避免模型网关重复解析旧的工具调用协议消息
        List<Map<String, Object>> clean = new ArrayList<>();
        for (Map<String, Object> m : messages) {
            String role = (String) m.get("role");
            if ("tool".equals(role) || m.containsKey("tool_calls")) {
                continue;
            }
            String content = (String) m.get("content");
            if (StrUtil.isNotBlank(content)) {
                clean.add(message(role, content, null));
            }
        }
        // 保留system提示词 + 最近memorySize条消息，防止上下文无限膨胀
        int from = Math.max(1, clean.size() - aiProperties.getMemorySize());
        List<Map<String, Object>> keep = new ArrayList<>();
        keep.add(clean.get(0));
        keep.addAll(clean.subList(from, clean.size()));
        stringRedisTemplate.opsForValue().set(SESSION_KEY + sessionId,
                JSONUtil.toJsonStr(keep), 30, TimeUnit.MINUTES);
    }

    // ---------------- 工具Schema与消息封装 ----------------

    private List<Map<String, Object>> toolSchemas() {
        List<Map<String, Object>> schemas = new ArrayList<>();
        for (AgentTool tool : hmdpTools.all()) {
            Map<String, Object> function = new LinkedHashMap<>();
            function.put("name", tool.name());
            function.put("description", tool.description());
            function.put("parameters", tool.parameters());
            Map<String, Object> schema = new HashMap<>();
            schema.put("type", "function");
            schema.put("function", function);
            schemas.add(schema);
        }
        return schemas;
    }

    private Map<String, Object> message(String role, String content, Object toolCalls) {
        Map<String, Object> m = new HashMap<>();
        m.put("role", role);
        m.put("content", content);
        if (toolCalls != null) {
            m.put("tool_calls", toolCalls);
        }
        return m;
    }

    private Map<String, Object> toolMessage(String callId, String content) {
        Map<String, Object> m = new HashMap<>();
        m.put("role", "tool");
        m.put("tool_call_id", callId);
        m.put("content", content);
        return m;
    }

    @SuppressWarnings("unchecked")
    private JSONArray toToolCalls(Object toolCalls) {
        if (toolCalls == null) {
            return null;
        }
        if (toolCalls instanceof JSONArray) {
            return (JSONArray) toolCalls;
        }
        return JSONUtil.parseArray(JSONUtil.toJsonStr(toolCalls));
    }
}
