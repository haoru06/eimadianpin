package com.hmdp.ai.service;

import cn.hutool.core.util.StrUtil;
import com.hmdp.ai.client.LlmClient;
import com.hmdp.dto.Result;
import com.hmdp.entity.Blog;
import com.hmdp.service.IBlogService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * 探店笔记AI摘要：把长笔记浓缩成一句话卖点
 * 结果缓存到Redis（ai:blog:summary:{id}，1小时），避免重复调用大模型
 */
@Slf4j
@Service
public class BlogSummaryService {

    private static final String SUMMARY_KEY = "ai:blog:summary:";

    @Resource
    private LlmClient llmClient;

    @Resource
    private IBlogService blogService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    public Result summary(Long blogId) {
        // 1.先查缓存
        String cached = stringRedisTemplate.opsForValue().get(SUMMARY_KEY + blogId);
        if (StrUtil.isNotBlank(cached)) {
            return Result.ok(cached);
        }
        // 2.查询笔记
        Blog blog = blogService.getById(blogId);
        if (blog == null) {
            return Result.fail("笔记不存在！");
        }
        // 3.构造提示词（截断过长内容，控制token）
        String prompt = "请为以下探店笔记生成一段不超过80字的中文摘要，突出店铺亮点和推荐理由，直接输出摘要：\n" +
                "标题：" + blog.getTitle() + "\n" +
                "内容：" + StrUtil.brief(StrUtil.nullToEmpty(blog.getContent()).replace('\n', ' '), 600);
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(userMessage(prompt));
        Map<String, Object> resp = llmClient.chat(messages, null);
        String summary = StrUtil.nullToEmpty((String) resp.get("content"));
        if (StrUtil.isBlank(summary)) {
            return Result.fail("摘要生成失败，请稍后再试");
        }
        // 4.写缓存
        stringRedisTemplate.opsForValue().set(SUMMARY_KEY + blogId, summary, 1, TimeUnit.HOURS);
        return Result.ok(summary);
    }

    private Map<String, Object> userMessage(String content) {
        Map<String, Object> m = new HashMap<>();
        m.put("role", "user");
        m.put("content", content);
        return m;
    }
}
