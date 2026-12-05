package com.ainative.erp.security;

import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Maps;
import com.ainative.erp.infra.RecordStore;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 权限服务：操作权限（permission code）+ 数据权限（组织树 self/dept/all）。
 *
 * <p>数据权限过滤基于记录的 created_by 字段；dept 范围递归展开 manager_id 下属。
 * 操作权限由角色 role.permissions（JSON 数组）配置，admin 角色默认全通过。</p>
 */
@Service
public class PermissionService {

    private final RecordStore store;

    /** 权限码目录：模块:资源:动作。前端菜单与按钮据此控制显隐。 */
    public static final List<Map<String, Object>> CATALOG = new ArrayList<Map<String, Object>>();
    static {
        add("system", "用户管理", "system:user");
        add("system", "角色权限", "system:role");
        add("system", "数据字典", "system:dict");
        add("integration", "集成API密钥", "system:apikey");
        add("sales", "销售订单", "sales:order");
        add("sales", "客户主数据", "sales:customer");
        add("sales", "产品目录", "sales:product");
        add("production", "生产工单", "production:workorder");
        add("production", "排产计划", "production:plan");
        add("production", "产线管理", "production:line");
        add("mes", "MES 项目管理", "mes:project");
        add("mes", "MES 加工单看板", "mes:workorder");
        add("mes", "MES 生产任务", "mes:task");
        add("mes", "MES 报工记录", "mes:report");
        add("mes", "MES 工艺工序", "mes:routing");
        add("mes", "MES 现场管理", "mes:shopfloor");
        add("mes", "MES 预警中心", "mes:alert");
        add("mes", "MES 产线大屏", "mes:dashboard");
        add("inventory", "库存台账", "inventory:stock");
        add("inventory", "质检入库", "inventory:quality");
        add("inventory", "入库单", "inventory:inbound");
        add("inventory", "出库单", "inventory:outbound");
        add("sales", "物流单", "sales:logistics");
        add("production", "物料领用单", "production:issue");
        add("procurement", "采购订单", "procurement:order");
        add("procurement", "采购分类", "procurement:category");
        add("finance", "借贷分录", "finance:ledger");
        add("finance", "应收应付", "finance:arap");
        add("hr", "员工绩效", "hr:employee");
        add("service", "客服工单", "service:ticket");
        add("hardware", "硬件接入", "hardware:device");
        add("integration", "飞书连接器", "integration:feishu");
        add("analytics", "数据飞轮", "analytics:view");
        add("optimization", "50轮优化能力", "optimization:module");
    }

    private static void add(String module, String name, String code) {
        for (String action : new String[]{"list", "create", "update", "delete"}) {
            CATALOG.add(Maps.of("code", code + ":" + action, "name", name + "·" + actionName(action),
                    "module", module, "resource", code));
        }
    }

    private static String actionName(String action) {
        if ("list".equals(action)) return "查看";
        if ("create".equals(action)) return "新增";
        if ("update".equals(action)) return "编辑";
        return "删除";
    }

    public PermissionService(RecordStore store) {
        this.store = store;
    }

    public List<Map<String, Object>> catalog() {
        return CATALOG;
    }

    /** 判断当前用户是否拥有权限码；仅 role_code=admin 默认放行，data_scope=all 不等于管理员。 */
    public boolean has(String code) {
        Map<String, Object> user = AuthContext.get();
        if (AuthContext.isAdmin()) return true;
        Map<String, Object> role = store.find("roles", "role_id", String.valueOf(user.get("role_id")));
        if (role == null) return false;
        Object perms = role.get("permissions");
        if (perms instanceof List) {
            for (Object o : (List<Object>) perms) if (code.equals(String.valueOf(o))) return true;
        }
        if (perms instanceof String) {
            return Arrays.asList(String.valueOf(perms).split(",")).contains(code);
        }
        return false;
    }

    /** 校验权限，不足则抛 403。 */
    public void require(String code) {
        if (!has(code)) throw AppError.forbidden("无操作权限：" + code);
    }

    /** 当前用户可见的用户 ID 集合（含自己与所有下属）。 */
    public Set<String> visibleUserIds() {
        Map<String, Object> user = AuthContext.get();
        String scope = AuthContext.dataScope();
        Set<String> ids = new HashSet<String>();
        if ("all".equals(scope)) {
            for (Map<String, Object> u : store.rows("users")) ids.add(String.valueOf(u.get("user_id")));
            return ids;
        }
        String self = String.valueOf(user.get("user_id"));
        ids.add(self);
        if ("self".equals(scope)) return ids;
        // dept / subtree：递归收集直接下属
        collectSubordinates(self, ids, 0);
        return ids;
    }

    private void collectSubordinates(String managerId, Set<String> out, int depth) {
        if (depth > 12) return;
        for (Map<String, Object> u : store.rows("users")) {
            String mid = String.valueOf(u.getOrDefault("manager_id", ""));
            String uid = String.valueOf(u.get("user_id"));
            if (managerId.equals(mid) && !out.contains(uid)) {
                out.add(uid);
                collectSubordinates(uid, out, depth + 1);
            }
        }
    }

    /**
     * 对列表按数据权限过滤：只保留 created_by 属于可见用户集合的记录。
     * 无 created_by 的历史记录视为系统数据，admin 可见、其他角色不可见。
     */
    public List<Map<String, Object>> scopeRows(List<Map<String, Object>> rows) {
        if (AuthContext.isAdmin()) return rows;
        Set<String> visible = visibleUserIds();
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : rows) {
            String owner = String.valueOf(row.getOrDefault("created_by", ""));
            if (!owner.isEmpty() && visible.contains(owner)) out.add(row);
        }
        return out;
    }

    /** 角色权限配置：允许管理员更新某个角色的权限码数组。 */
    public Map<String, Object> saveRolePermissions(String roleId, List<String> permissions) {
        Map<String, Object> role = store.find("roles", "role_id", roleId);
        if (role == null) throw AppError.notFound("角色不存在：" + roleId);
        role.put("permissions", permissions);
        role.put("description", role.getOrDefault("description", ""));
        store.upsert("roles", "role_id", role);
        return role;
    }

    /** 当前用户的权限码汇总（前端菜单/按钮使用）。 */
    public Map<String, Object> myPermissions() {
        Map<String, Object> user = AuthContext.get();
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("user", com.ainative.erp.security.AuthService.publicUser(user));
        out.put("role_code", AuthContext.roleCode());
        out.put("data_scope", AuthContext.dataScope());
        out.put("is_admin", AuthContext.isAdmin());
        List<String> codes = new ArrayList<String>();
        if (AuthContext.isAdmin()) {
            for (Map<String, Object> p : CATALOG) codes.add(String.valueOf(p.get("code")));
        } else {
            Map<String, Object> role = store.find("roles", "role_id", String.valueOf(user.get("role_id")));
            Object perms = role == null ? null : role.get("permissions");
            if (perms instanceof List) for (Object o : (List<Object>) perms) codes.add(String.valueOf(o));
            else if (perms instanceof String) codes.addAll(Arrays.asList(String.valueOf(perms).split(",")));
        }
        out.put("permissions", codes);
        return out;
    }
}
