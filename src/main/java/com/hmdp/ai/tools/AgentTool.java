package com.hmdp.ai.tools;

import java.util.Map;

/**
 * Agent工具接口：一个实现类就是一个可被大模型调用的function
 */
public interface AgentTool {

    /** 工具名，供大模型function calling使用 */
    String name();

    /** 工具功能描述，帮助大模型决定何时调用 */
    String description();

    /** 参数JSON Schema（type/properties/required） */
    Map<String, Object> parameters();

    /**
     * 执行工具
     * @param args 大模型给出的参数
     * @return 返回给大模型的观测结果（文本）
     */
    String execute(Map<String, Object> args);
}
