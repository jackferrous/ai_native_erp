package com.ainative.erp.agent;

import java.util.Map;

/**
 * Agent 可调用的工具契约（Function Calling 的 Java 抽象）。
 * 每个业务能力实现此接口并声明自己属于哪个限界上下文、是否高风险。
 */
public interface AgentTool {
    /** 工具名，与 Function Calling name 一致 */
    String name();

    /** 工具描述，供 Agent 判断是否调用 */
    String description();

    /** 所属限界上下文 */
    String domain();

    /** 是否为高风险工具（钱/库存/人事）——高风险需确认门控 */
    boolean highRisk();

    /** 参数 JSON Schema（简化描述） */
    Map<String, Object> schema();

    /** 执行工具 */
    Map<String, Object> execute(Map<String, Object> args);
}
