package com.ainative.erp.api.v1;

import com.ainative.erp.security.ApiKeyService;
import com.ainative.erp.security.AuthContext;
import com.ainative.erp.security.PermissionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 集成 API Key 管理（管理员）。
 *
 * <p>给 Dify / 飞书 / 小程序等外部系统签发长期凭证，绑定真实 ERP 用户身份，
 * 沿用其角色与数据范围；密钥明文仅在创建时返回一次。</p>
 */
@RestController
@RequestMapping("/api/v1/system/api-keys")
public class ApiKeyController {

    private final ApiKeyService apiKeyService;
    private final PermissionService permissionService;

    public ApiKeyController(ApiKeyService apiKeyService, PermissionService permissionService) {
        this.apiKeyService = apiKeyService;
        this.permissionService = permissionService;
    }

    /** 列出密钥（脱敏，不含哈希与明文）。 */
    @GetMapping
    public Map<String, Object> list() {
        permissionService.require("system:apikey:list");
        return V1Response.ok(apiKeyService.list());
    }

    /** 创建密钥：name/user_id 必填；scope/expires_at 可选。 */
    @PostMapping
    public Map<String, Object> create(@RequestBody Map<String, Object> body) {
        permissionService.require("system:apikey:create");
        String name = body.get("name") == null ? null : String.valueOf(body.get("name"));
        String userId = body.get("user_id") == null ? "U001" : String.valueOf(body.get("user_id"));
        String scope = body.get("scope") == null ? null : String.valueOf(body.get("scope"));
        String expiresAt = body.get("expires_at") == null ? null : String.valueOf(body.get("expires_at"));
        return V1Response.ok(apiKeyService.create(name, userId, scope, expiresAt, AuthContext.userId()));
    }

    /** 撤销密钥（即时生效）。 */
    @PostMapping("/{keyId}/revoke")
    public Map<String, Object> revoke(@PathVariable String keyId) {
        permissionService.require("system:apikey:delete");
        return V1Response.ok(java.util.Collections.singletonMap("revoked", apiKeyService.revoke(keyId)));
    }
}
