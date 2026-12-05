package com.ainative.erp.common;

import java.util.Map;

/** 统一 API 响应包装（Java 8 兼容）。 */
public final class ApiResponse {
    private ApiResponse() {}

    public static Map<String, Object> ok(Object data) {
        return Maps.of("ok", true, "data", data);
    }

    public static Map<String, Object> ok() {
        return ok(Maps.of());
    }

    public static Map<String, Object> error(String code, String message) {
        return Maps.of("ok", false, "error", Maps.of("code", code, "message", message));
    }
}
