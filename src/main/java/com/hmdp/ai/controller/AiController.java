package com.hmdp.ai.controller;

import com.hmdp.ai.service.AgentService;
import com.hmdp.ai.service.BlogSummaryService;
import com.hmdp.dto.Result;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import java.util.Map;

/**
 * AI模块接口
 * 需要登录后访问（由LoginInterceptor统一拦截）
 */
@RestController
@RequestMapping("/ai")
public class AiController {

    @Resource
    private AgentService agentService;

    @Resource
    private BlogSummaryService blogSummaryService;

    /**
     * AI探店助手（多轮对话 + 工具调用）
     * body: {"sessionId": "uuid", "message": "推荐一家人均100以内的美食店"}
     */
    @PostMapping("/agent/chat")
    public Result chat(@RequestBody Map<String, String> body) {
        String sessionId = body.get("sessionId");
        String message = body.get("message");
        if (sessionId == null || sessionId.trim().isEmpty()) {
            return Result.fail("sessionId不能为空");
        }
        if (message == null || message.trim().isEmpty()) {
            return Result.fail("消息不能为空");
        }
        return Result.ok(agentService.chat(sessionId, message));
    }

    /**
     * 探店笔记AI摘要
     */
    @GetMapping("/blog/summary/{id}")
    public Result blogSummary(@PathVariable("id") Long blogId) {
        return blogSummaryService.summary(blogId);
    }
}
