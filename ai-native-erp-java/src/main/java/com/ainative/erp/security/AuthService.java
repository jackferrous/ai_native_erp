package com.ainative.erp.security;

import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.infra.RecordStore;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 用户认证服务：登录、令牌会话、用户 CRUD。
 *
 * <p>密码使用 SHA-256 加固定盐存储（演示级；生产环境应改为 bcrypt + 随机盐）。
 * 令牌保存在内存 ConcurrentHashMap，带 12 小时有效期。</p>
 */
@Service
public class AuthService {

    private static final String SALT = "ai-native-erp::2026::";
    private static final long TOKEN_TTL_MS = 12L * 60 * 60 * 1000;

    private static final String SESSIONS = "user_sessions";

    private final RecordStore store;
    /** token -> {user_id, expire_at}；内存一级缓存，权威数据在 user_sessions 表，重启后重建。 */
    private final Map<String, Map<String, Object>> tokens = new ConcurrentHashMap<String, Map<String, Object>>();

    public AuthService(RecordStore store) {
        this.store = store;
        ensureSeedUsers();
        loadSessions();
    }

    /** 启动时从数据库加载未过期会话，保证后端重启后已登录用户令牌不失效。 */
    private void loadSessions() {
        String now = Ids.nowIso();
        int loaded = 0;
        for (Map<String, Object> row : store.rows(SESSIONS)) {
            String status = String.valueOf(row.getOrDefault("status", "active"));
            String expires = row.get("expires_at") == null ? "" : String.valueOf(row.get("expires_at"));
            if (!"active".equals(status)) continue;
            if (!expires.isEmpty() && expires.compareTo(now) <= 0) continue;
            tokens.put(String.valueOf(row.get("session_id")),
                    Maps.of("user_id", row.get("user_id"), "expire_at", expires));
            loaded++;
        }
        if (loaded > 0) System.out.println("[AuthService] 已恢复 " + loaded + " 个登录会话");
    }

    /** 首次启动写入演示账号：admin / manager / sales1 / sales2。 */
    private void ensureSeedUsers() {
        if (!store.rows("users").isEmpty()) return;
        seedUser("U001", "admin", "Admin@123", "系统管理员", "R_ADMIN", "admin", "all", "", "总部");
        seedUser("U002", "manager", "Manager@123", "销售经理", "R_SALES_MGR", "sales_manager", "dept", "U001", "销售部");
        seedUser("U003", "sales1", "Sales@123", "销售员小李", "R_SALES", "sales", "self", "U002", "销售一组");
        seedUser("U004", "sales2", "Sales@123", "销售员小王", "R_SALES", "sales", "self", "U002", "销售二组");
        seedUser("U005", "prod", "Prod@123", "生产主管", "R_PROD", "production", "all", "U001", "生产部");
    }

    private void seedUser(String id, String username, String password, String realName,
                          String roleId, String roleCode, String scope, String managerId, String dept) {
        store.insert("users", Maps.of("user_id", id, "username", username,
                "password_hash", sha256(password), "real_name", realName,
                "role_id", roleId, "role_code", roleCode, "data_scope", scope,
                "manager_id", managerId, "dept", dept, "status", "active",
                "created_by", "U_SYSTEM", "updated_by", "U_SYSTEM",
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso()));
    }

    /** 登录并返回令牌与脱敏用户信息。 */
    public Map<String, Object> login(String username, String password) {
        Map<String, Object> user = findByUsername(username);
        if (user == null) throw AppError.badRequest("用户名或密码错误");
        if (!"active".equals(String.valueOf(user.getOrDefault("status", "active")))) {
            throw AppError.badRequest("账号已停用");
        }
        if (!sha256(password == null ? "" : password).equals(String.valueOf(user.get("password_hash")))) {
            throw AppError.badRequest("用户名或密码错误");
        }
        String token = UUID.randomUUID().toString().replace("-", "");
        long expireMs = System.currentTimeMillis() + TOKEN_TTL_MS;
        String expireIso = java.time.LocalDateTime.ofInstant(
                java.time.Instant.ofEpochMilli(expireMs), java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME);
        Map<String, Object> meta = Maps.of("user_id", user.get("user_id"), "expire_at", expireIso);
        tokens.put(token, meta);
        // 持久化会话：后端重启后令牌仍有效
        try {
            store.insert(SESSIONS, Maps.of("session_id", token, "user_id", user.get("user_id"),
                    "expires_at", expireIso, "last_used_at", Ids.nowIso(), "status", "active"));
        } catch (Exception e) {
            System.err.println("[AuthService] 持久化会话失败：" + e.getMessage());
        }
        return Maps.of("token", token, "user", publicUser(user));
    }

    /** 用令牌解析用户；令牌无效返回 null。内存未命中时回查数据库会话（重启后兜底）。 */
    public Map<String, Object> userByToken(String token) {
        if (token == null || token.trim().isEmpty()) return null;
        Map<String, Object> meta = tokens.get(token);
        if (meta == null) {
            // 内存未命中：查持久化会话
            Map<String, Object> row = store.find(SESSIONS, "session_id", token);
            if (row == null || !"active".equals(String.valueOf(row.getOrDefault("status", "active")))) return null;
            String expires = row.get("expires_at") == null ? "" : String.valueOf(row.get("expires_at"));
            if (!expires.isEmpty() && expires.compareTo(Ids.nowIso()) <= 0) return null;
            meta = Maps.of("user_id", row.get("user_id"), "expire_at", expires);
            tokens.put(token, meta);
        }
        if (expired(meta.get("expire_at"))) {
            tokens.remove(token);
            revokeSession(token);
            return null;
        }
        return store.find("users", "user_id", String.valueOf(meta.get("user_id")));
    }

    /** 兼容毫秒时间戳（旧内存会话）与 ISO 字符串（持久化会话）两种过期时间格式。 */
    private static boolean expired(Object expireAt) {
        if (expireAt == null) return false;
        if (expireAt instanceof Number) {
            return System.currentTimeMillis() > ((Number) expireAt).longValue();
        }
        String s = String.valueOf(expireAt);
        return !s.isEmpty() && s.compareTo(Ids.nowIso()) <= 0;
    }

    private void revokeSession(String token) {
        try {
            Map<String, Object> row = store.find(SESSIONS, "session_id", token);
            if (row != null) {
                row.put("status", "revoked");
                store.upsert(SESSIONS, "session_id", row);
            }
        } catch (Exception ignored) { }
    }

    public void logout(String token) {
        if (token == null) return;
        tokens.remove(token);
        revokeSession(token);
    }

    public Map<String, Object> findByUsername(String username) {
        for (Map<String, Object> u : store.rows("users")) {
            if (username != null && username.equals(u.get("username"))) return u;
        }
        return null;
    }

    /** 按用户 ID 查用户（不脱敏，仅供内部身份解析使用）。 */
    public Map<String, Object> findById(String userId) {
        if (userId == null || userId.trim().isEmpty()) return null;
        return store.find("users", "user_id", userId.trim());
    }

    public List<Map<String, Object>> listUsers() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> u : store.rows("users")) out.add(publicUser(u));
        return out;
    }

    public Map<String, Object> currentUser(String token) {
        Map<String, Object> u = userByToken(token);
        return u == null ? null : publicUser(u);
    }

    /** 创建/更新用户（管理员用）。 */
    public Map<String, Object> saveUser(Map<String, Object> body) {
        String userId = body.get("user_id") == null ? null : String.valueOf(body.get("user_id"));
        String username = String.valueOf(body.getOrDefault("username", "")).trim();
        if (username.isEmpty()) throw AppError.badRequest("用户名不能为空");
        Map<String, Object> existing = userId == null ? null : store.find("users", "user_id", userId);
        Map<String, Object> dup = findByUsername(username);
        if (dup != null && (existing == null || !String.valueOf(dup.get("user_id")).equals(userId))) {
            throw AppError.badRequest("用户名已存在：" + username);
        }
        if (existing == null) {
            userId = body.get("user_id") == null ? Ids.next("U") : userId;
            String pwd = String.valueOf(body.getOrDefault("password", "123456"));
            Map<String, Object> u = Maps.of("user_id", userId, "username", username,
                    "password_hash", sha256(pwd), "real_name", body.getOrDefault("real_name", username),
                    "role_id", body.getOrDefault("role_id", "R_SALES"),
                    "role_code", body.getOrDefault("role_code", "sales"),
                    "data_scope", body.getOrDefault("data_scope", "self"),
                    "manager_id", body.getOrDefault("manager_id", ""),
                    "dept", body.getOrDefault("dept", ""),
                    "status", body.getOrDefault("status", "active"),
                    "created_by", AuthContext.userId(), "updated_by", AuthContext.userId(),
                    "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
            store.insert("users", u);
            return publicUser(u);
        }
        String[] simple = {"real_name", "role_id", "role_code", "data_scope", "manager_id", "dept", "status"};
        for (String k : simple) if (body.containsKey(k)) existing.put(k, body.get(k));
        if (body.get("password") != null && !String.valueOf(body.get("password")).isEmpty()) {
            existing.put("password_hash", sha256(String.valueOf(body.get("password"))));
        }
        existing.put("updated_by", AuthContext.userId());
        existing.put("updated_at", Ids.nowIso());
        store.upsert("users", "user_id", existing);
        return publicUser(existing);
    }

    public boolean deleteUser(String userId) {
        if ("U001".equals(userId)) throw AppError.badRequest("内置管理员不可删除");
        return store.remove("users", "user_id", userId);
    }

    /** 脱敏：不返回密码哈希。 */
    public static Map<String, Object> publicUser(Map<String, Object> u) {
        Map<String, Object> out = new LinkedHashMap<String, Object>(u);
        out.remove("password_hash");
        return out;
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest((SALT + input).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("密码摘要计算失败", e);
        }
    }
}
