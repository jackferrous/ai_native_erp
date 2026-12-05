package com.ainative.erp.security;

import java.util.Collections;
import java.util.Map;

/**
 * 当前请求的用户上下文（ThreadLocal）。
 *
 * <p>由 {@link AuthFilter} 在请求进入时写入、结束时清理。未登录请求在过滤器层直接返回 401；
 * SYSTEM 身份仅供定时任务等内部调用兜底，不具备任何业务权限。</p>
 */
public final class AuthContext {

    private static final ThreadLocal<Map<String, Object>> CURRENT = new ThreadLocal<Map<String, Object>>();

    /** 内部调用兜底身份：无任何业务权限，仅用于审计归属，不可用于越权访问。 */
    public static final Map<String, Object> SYSTEM = Collections.unmodifiableMap(new java.util.LinkedHashMap<String, Object>() {{
        put("user_id", "U_SYSTEM");
        put("username", "system");
        put("real_name", "系统");
        put("role_id", "R_ANONYMOUS");
        put("role_code", "anonymous");
        put("data_scope", "none");
        put("manager_id", "");
        put("dept", "系统");
    }});

    private AuthContext() {}

    public static void set(Map<String, Object> user) {
        if (user == null) CURRENT.remove();
        else CURRENT.set(user);
    }

    public static Map<String, Object> get() {
        Map<String, Object> u = CURRENT.get();
        return u == null ? SYSTEM : u;
    }

    public static void clear() {
        CURRENT.remove();
    }

    public static String userId() { return str(get().get("user_id")); }

    public static String userName() {
        Map<String, Object> u = get();
        String real = str(u.get("real_name"));
        return real.isEmpty() ? str(u.get("username")) : real;
    }

    public static String roleCode() { return str(get().get("role_code")); }

    public static String dataScope() {
        String s = str(get().get("data_scope"));
        return s.isEmpty() ? "self" : s;
    }

    /** 管理员只看角色码；data_scope=all 仅代表可见范围，不代表拥有全部操作权限。 */
    public static boolean isAdmin() {
        return "admin".equalsIgnoreCase(roleCode());
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }
}
