package com.ainative.erp.feishu;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 飞书 text 消息 content 合法性回归。
 *
 * <p>历史故障：MessageText.Builder.build() 只做字符串拼接，AI 回复含换行、引号、
 * 反斜杠时生成非法 JSON，飞书返回 230001 / content is not a string in json format。
 * 本测试直接校验 FeishuReplyClient.buildTextContent() 的输出必须是合法 JSON，
 * 且反序列化后文本与输入完全一致。</p>
 */
class FeishuReplyClientContentTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void contentIsValidJsonForAllSpecialTextCases() throws Exception {
        Map<String, String> cases = new LinkedHashMap<String, String>();
        cases.put("plain", "ack-plain");
        cases.put("newline", "line1\nline2");
        cases.put("quote", "with\"quote\"");
        cases.put("backslash", "with\\slash");
        cases.put("tab", "tab\tchar");
        cases.put("markdown", "AI回复:\n- 点1\n- 点2\n**加粗**");
        cases.put("mixed", "混合 \\ 与 \" 与\n换行");
        cases.put("empty", "");
        cases.put("null", null);

        for (Map.Entry<String, String> entry : cases.entrySet()) {
            String input = entry.getValue();
            String content = buildContent(input);
            JsonNode node = mapper.readTree(content);

            assertTrue(node.isObject(), entry.getKey() + " 必须是 JSON 对象: " + content);
            assertTrue(node.has("text"), entry.getKey() + " 必须包含 text 字段: " + content);
            assertEquals(input == null ? "" : input,
                    node.get("text").asText(), entry.getKey() + " 文本必须无损: " + content);
            assertFalse(content.contains("\n"),
                    entry.getKey() + " content 不得包含真实换行符: " + content);
            assertFalse(content.contains("\r"),
                    entry.getKey() + " content 不得包含真实回车符: " + content);
            assertFalse(content.contains("\t"),
                    entry.getKey() + " content 不得包含真实制表符: " + content);
        }
    }

    private static String buildContent(String text) throws Exception {
        Method method = FeishuReplyClient.class.getDeclaredMethod("buildTextContent", String.class);
        method.setAccessible(true);
        return (String) method.invoke(null, text);
    }
}
