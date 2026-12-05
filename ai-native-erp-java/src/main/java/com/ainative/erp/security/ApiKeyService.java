package com.ainative.erp.security;

import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.infra.RecordStore;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 集成 API Key 服务：给 Dify / 飞书 / 小程序等外部系统使用的长期凭证。
 *
 * <p>与登录令牌的区别：登录令牌存内存、12 小时过期、后端重启即失效；
 * API Key 存数据库、默认永不过期、可随时撤销，适合机器对机器的长期集成。</p>
 *
 * <p>安全设计：</p>
 * <ul>
 *   <li>明文 key 格式 {@code eai_<32位hex>}，仅在创建时返回一次，数据库只存 SHA-256 哈希；</li>
 *   <li>每个 Key 绑定一个 ERP 用户身份，校验通过后沿用该用户的角色与数据范围；</li>
 *   <li>状态 revoked 或超过 expires_at 立即失效；</li>
 *   <li>每次校验更新 last_used_at，便于审计。</li>
 * </ul>
 */
@Service
public class ApiKeyService {

    private static final String TABLE = "integration_api_keys";
    private static final String PREFIX = "eai_";

    private final RecordStore store;
    private final AuthService authService;

    public ApiKeyService(RecordStore store, AuthService authService) {
        this.store = store;
        this.authService = authService;
        ensureSeed();
    }

    /**
     * 首次启动为 Dify 集成生成一个长期 Key（绑定 admin）。
     * 明文写入本地文件 data/dify-api-key.txt 供配置使用，数据库只存哈希。
     * 若该文件已存在则不再生成，避免重启后明文丢失又重复造 Key。
     */
    private void ensureSeed() {
        for (Map<String, Object> row : store.rows(TABLE)) {
            if ("Dify 业务查询工作流".equals(str(row.get("name")))) return; // 已初始化
        }
        Map<String, Object> created = create("Dify 业务查询工作流", "U001",
                "Dify Chatflow 只读查询", null, "U_SYSTEM");
        String plain = String.valueOf(created.get("api_key"));
        try {
            java.io.File dir = new java.io.File("data");
            if (!dir.exists()) dir.mkdirs();
            java.io.File f = new java.io.File(dir, "dify-api-key.txt");
            java.io.Writer w = new java.io.OutputStreamWriter(
                    new java.io.FileOutputStream(f, false), "UTF-8");
            try {
                w.write("ERP_API_KEY=" + plain + System.lineSeparator());
                w.write("# 该 Key 绑定 admin 身份，仅用于 Dify 工作流；请配置到 Dify 环境变量 ERP_API_KEY" + System.lineSeparator());
                w.write("# 数据库只保存哈希，明文仅此一份，丢失后需重新生成" + System.lineSeparator());
            } finally {
                w.close();
            }
        } catch (Exception e) {
            // 写文件失败不应阻断启动，日志提示即可
            System.err.println("[ApiKeyService] 写入 dify-api-key.txt 失败：" + e.getMessage());
        }
    }

    /** 创建 API Key。返回 map 含一次性明文 api_key。 */
    public Map<String, Object> create(String name, String userId, String scope,
                                      String expiresAt, String createdBy) {
        if (name == null || name.trim().isEmpty()) throw AppError.badRequest("密钥名称不能为空");
        Map<String, Object> user = authService.findById(userId);
        if (user == null) throw AppError.badRequest("绑定用户不存在：" + userId);
        if (!"active".equals(String.valueOf(user.getOrDefault("status", "active")))) {
            throw AppError.badRequest("绑定用户已停用：" + userId);
        }
        String plain = PREFIX + uuidHex() + uuidHex();
        String hash = sha256(plain);
        String keyId = Ids.next("KEY");
        Map<String, Object> row = Maps.of(
                "key_id", keyId,
                "name", name.trim(),
                "key_prefix", plain.substring(0, Math.min(12, plain.length())),
                "key_hash", hash,
                "user_id", userId,
                "status", "active",
                "expires_at", expiresAt,
                "scope", scope == null ? "" : scope,
                "remark", "",
                "created_by", createdBy == null ? "U_SYSTEM" : createdBy,
                "updated_by", createdBy == null ? "U_SYSTEM" : createdBy);
        store.insert(TABLE, row);
        Map<String, Object> out = new LinkedHashMap<String, Object>(row);
        out.remove("key_hash");
        out.put("api_key", plain); // 仅此一次返回明文
        return out;
    }

    /**
     * 用明文 Key 解析用户身份。无效/撤销/过期返回 null。
     * 校验通过后异步语义更新 last_used_at（直接写库，不依赖 flush 上下文）。
     */
    public Map<String, Object> userByApiKey(String apiKey) {
        if (apiKey == null || apiKey.trim().isEmpty()) return null;
        String key = apiKey.trim();
        String hash = sha256(key);
        Map<String, Object> found = null;
        for (Map<String, Object> row : store.rows(TABLE)) {
            if (hash.equals(str(row.get("key_hash")))) {
                found = row;
                break;
            }
        }
        if (found == null) return null;
        if (!"active".equals(str(found.get("status")))) return null;
        String expires = str(found.get("expires_at"));
        if (!expires.isEmpty() && expires.compareTo(Ids.nowIso()) <= 0) return null;
        Map<String, Object> user = authService.findById(str(found.get("user_id")));
        if (user == null || !"active".equals(String.valueOf(user.getOrDefault("status", "active")))) return null;

        // 记录最后使用时间（更新审计，失败不影响主流程）
        try {
            found.put("last_used_at", Ids.nowIso());
            store.upsert(TABLE, "key_id", found);
        } catch (Exception ignored) { }
        return AuthService.publicUser(user);
    }

    /** 列表：脱敏，不返回哈希。 */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : store.rows(TABLE)) {
            Map<String, Object> safe = new LinkedHashMap<String, Object>(row);
            safe.remove("key_hash");
            out.add(safe);
        }
        return out;
    }

    /** 撤销（逻辑删除，即时生效）。 */
    public boolean revoke(String keyId) {
        Map<String, Object> row = store.find(TABLE, "key_id", keyId);
        if (row == null) return false;
        row.put("status", "revoked");
        row.put("updated_at", Ids.nowIso());
        store.upsert(TABLE, "key_id", row);
        return true;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String uuidHex() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] bytes = md.digest(input.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("密钥摘要计算失败", e);
        }
    }
}
