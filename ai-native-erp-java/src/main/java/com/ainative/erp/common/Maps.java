package com.ainative.erp.common;

import java.util.LinkedHashMap;
import java.util.Map;

/** Java 8 兼容的有序 Map 构建器（替代 Java 9 的 Map.of），支持任意键值对。 */
public final class Maps {
    private Maps() {}

    public static Map<String, Object> of(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }
}
