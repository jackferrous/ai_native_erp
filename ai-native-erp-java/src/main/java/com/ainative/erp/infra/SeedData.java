package com.ainative.erp.infra;

import com.ainative.erp.common.Maps;
import org.springframework.stereotype.Component;

import javax.annotation.PostConstruct;
import java.util.Arrays;
import java.util.Map;

/** 初始化演示种子数据。 */
@Component
public class SeedData {
    private final RecordStore store;

    public SeedData(RecordStore store) {
        this.store = store;
    }

    @PostConstruct
    public void init() {
        // v4.1 标准化种子数据独立幂等初始化（存量库也能补齐，不受旧 C001 标记影响）
        initV41Data();
        // 角色权限码迁移必须早于旧数据提前返回，否则存量库永远停留在 sales:read 等旧码。
        initRoles();
        if (store.find("customers", "customer_id", "C001") != null) return; // 旧数据已初始化

        store.insert("customers", row("customer_id", "C001", "company", "华东汽车集团", "contact", "张伟",
                "title", "采购经理", "industry", "整车制造", "region", "上海", "level", "A",
                "wecom_userid", "zhangwei"));
        store.insert("customers", row("customer_id", "C002", "company", "华南汽配连锁", "contact", "李娜",
                "title", "渠道总监", "industry", "汽配经销", "region", "广州", "level", "B",
                "wecom_userid", "lina"));

        store.insert("products", row("product_id", "P001", "name", "LED前照灯 L5",
                "specs", Maps.of("电压", "12V", "流明", "12000lm", "色温", "6000K", "接口", "CAN总线"),
                "list_price", 268, "category", "销售成品", "status", "active",
                "description", "高端车型前照灯，支持CAN总线调光",
                "price_tiers", Arrays.asList(
                        tier(1, 199, 268), tier(100, 255, 268), tier(500, 238, 268)),
                "bom", Arrays.asList(
                        Maps.of("material_id", "RM01", "qty_per_unit", 2),
                        Maps.of("material_id", "RM02", "qty_per_unit", 1))));
        store.insert("products", row("product_id", "P002", "name", "LED尾灯 T3",
                "specs", Maps.of("电压", "24V", "流明", "3000lm", "颜色", "红/琥珀"),
                "list_price", 145, "category", "销售成品", "status", "active",
                "description", "商用车LED尾灯",
                "price_tiers", Arrays.asList(tier(1, 0, 145), tier(200, 132, 145))));
        store.insert("products", row("product_id", "RM01", "name", "LED芯片模组",
                "list_price", 45, "category", "生产资料", "status", "active", "description", "前照灯核心光源模组"));
        store.insert("products", row("product_id", "RM02", "name", "光学透镜",
                "list_price", 30, "category", "生产资料", "status", "active", "description", "聚光光学透镜"));

        // 产品 ↔ 产线多对多关联
        store.insert("product_pipelines", row("id", "PP001", "product_id", "P001", "pipeline_id", "PL001", "is_primary", 1));
        store.insert("product_pipelines", row("id", "PP002", "product_id", "P002", "pipeline_id", "PL001", "is_primary", 1));
        // 产品 BOM
        store.insert("product_bom", row("bom_id", "BOM001", "product_id", "P001", "material_id", "RM01", "qty_per_unit", 2));
        store.insert("product_bom", row("bom_id", "BOM002", "product_id", "P001", "material_id", "RM02", "qty_per_unit", 1));
        store.insert("product_bom", row("bom_id", "BOM003", "product_id", "P002", "material_id", "RM01", "qty_per_unit", 1));

        store.insert("stock", row("product_id", "P001", "warehouse", "上海仓", "category", "finished", "on_hand", 500, "reserved", 0, "safety", 100));
        store.insert("stock", row("product_id", "P002", "warehouse", "广州仓", "category", "finished", "on_hand", 1200, "reserved", 0, "safety", 200));
        store.insert("stock", row("product_id", "RM01", "warehouse", "上海仓", "category", "material", "on_hand", 800, "reserved", 0, "safety", 200));
        store.insert("stock", row("product_id", "RM02", "warehouse", "上海仓", "category", "material", "on_hand", 60, "reserved", 0, "safety", 200));

        store.insert("employees", row("employee_id", "E001", "name", "王强", "dept", "销售", "role", "销售经理", "role_id", "R_SALES", "performance", 0));
        store.insert("employees", row("employee_id", "E002", "name", "刘敏", "dept", "生产", "role", "车间主管", "role_id", "R_PROD", "performance", 0));

        // 默认流水线：5 工位
        store.insert("pipelines", row("pipeline_id", "PL001", "name", "车灯总装线 A", "description", "LED车灯标准生产线",
                "status", "active", "stations", java.util.Arrays.asList(
                        station("S1", "上料", " conveyor-1", "feeder"),
                        station("S2", "注塑", "conveyor-2", "robot_arm"),
                        station("S3", "焊接", "conveyor-3", "robot_arm"),
                        station("S4", "质检", "conveyor-4", "vision"),
                        station("S5", "包装", "conveyor-5", "packer")),
                "created_at", com.ainative.erp.common.Ids.nowIso()));

        // 默认设备：2 扫码机 + 3 传感器
        store.insert("devices", row("device_id", "SCAN-01", "type", "scanner", "name", "原料入库扫码枪",
                "location", "上海仓-入库口", "protocol", "mock", "status", "online"));
        store.insert("devices", row("device_id", "SCAN-02", "type", "scanner", "name", "成品出库扫码枪",
                "location", "上海仓-出库口", "protocol", "mock", "status", "online"));
        store.insert("devices", row("device_id", "SENS-01", "type", "sensor", "name", "S2注塑温度传感器",
                "location", "车灯总装线A-S2", "protocol", "mock", "status", "online", "station", "S2"));
        store.insert("devices", row("device_id", "SENS-02", "type", "sensor", "name", "S3震动传感器",
                "location", "车灯总装线A-S3", "protocol", "mock", "status", "online", "station", "S3"));
        store.insert("devices", row("device_id", "SENS-03", "type", "sensor", "name", "S4计数传感器",
                "location", "车灯总装线A-S4", "protocol", "mock", "status", "online", "station", "S4"));

        // ---- v2 主数据 ----
        initPurchaseCategories();
        initTicketTypes();
        initModelConfig();
    }

    /** v4.1 幂等初始化：无论存量库/新库都补齐标准化数据。 */
    private void initV41Data() {
        if (store.find("warehouses", "warehouse_id", "WH-SH") == null) {
            initInventoryMasterData();
        }
        if (store.find("devices", "device_id", "AGV-01") == null) {
            store.insert("devices", row("device_id", "AGV-01", "type", "agv", "name", "车间物流运输车 01",
                    "location", "车灯总装线A-物料配送", "protocol", "mock", "status", "online",
                    "config", Maps.of("battery_min", 20)));
        }
        if (store.find("devices", "device_id", "PLC-01") == null) {
            store.insert("devices", row("device_id", "PLC-01", "type", "plc", "name", "总装线A主控PLC",
                    "location", "车灯总装线A-电控柜", "protocol", "mock", "status", "online",
                    "config", Maps.of("unit_id", 1)));
        }
        if (store.find("devices", "device_id", "RFID-01") == null) {
            store.insert("devices", row("device_id", "RFID-01", "type", "rfid", "name", "成品出库RFID读写器",
                    "location", "上海仓-出库口", "protocol", "mock", "status", "online",
                    "config", Maps.of("antenna", 1)));
        }
    }

    /** v4.1 标准化库存：仓库 / 库位 / 批次 / 明细账（产品×仓库×库位×批次）。 */
    private void initInventoryMasterData() {
        store.insert("warehouses", row("warehouse_id", "WH-SH", "code", "上海仓", "name", "上海成品仓",
                "type", "normal", "status", "active", "manager", "王仓管", "address", "上海市嘉定区"));
        store.insert("warehouses", row("warehouse_id", "WH-GZ", "code", "广州仓", "name", "广州区域仓",
                "type", "normal", "status", "active", "manager", "李仓管", "address", "广州市黄埔区"));

        store.insert("locations", row("location_id", "LOC-A0101", "warehouse_id", "WH-SH", "warehouse", "上海仓",
                "code", "A-01-01", "zone", "A区", "aisle", "01", "rack", "01", "level", "1", "bin", "01",
                "status", "active", "capacity", 1000));
        store.insert("locations", row("location_id", "LOC-A0102", "warehouse_id", "WH-SH", "warehouse", "上海仓",
                "code", "A-01-02", "zone", "A区", "aisle", "01", "rack", "01", "level", "2", "bin", "02",
                "status", "active", "capacity", 1000));
        store.insert("locations", row("location_id", "LOC-B0101", "warehouse_id", "WH-GZ", "warehouse", "广州仓",
                "code", "B-01-01", "zone", "B区", "aisle", "01", "rack", "01", "level", "1", "bin", "01",
                "status", "active", "capacity", 2000));

        store.insert("inventory_batches", row("batch_id", "BAT-001", "batch_no", "B20261101",
                "product_id", "P001", "warehouse", "上海仓", "production_date", "2026-11-01",
                "expiry_date", "2027-11-01", "supplier", "自有产线", "quality_status", "qualified", "qty", 300));
        store.insert("inventory_batches", row("batch_id", "BAT-002", "batch_no", "B20261115",
                "product_id", "P001", "warehouse", "上海仓", "production_date", "2026-11-15",
                "expiry_date", "2027-11-15", "supplier", "自有产线", "quality_status", "qualified", "qty", 200));

        // 明细账：与旧 stock 表数量保持一致（P001 上海仓 500 = 300 + 200）
        store.insert("inventory_items", row("item_id", "INV-001", "product_id", "P001", "material_id", "P001",
                "product_name", "LED前照灯 L5", "unit", "件", "category", "finished", "warehouse", "上海仓",
                "location_id", "LOC-A0101", "location_code", "A-01-01", "batch_no", "B20261101",
                "expiry_date", "2027-11-01", "on_hand", 300, "reserved", 0, "in_transit", 0,
                "frozen", 0, "safety", 60, "available", 300, "version", 0, "quality_status", "qualified"));
        store.insert("inventory_items", row("item_id", "INV-002", "product_id", "P001", "material_id", "P001",
                "product_name", "LED前照灯 L5", "unit", "件", "category", "finished", "warehouse", "上海仓",
                "location_id", "LOC-A0102", "location_code", "A-01-02", "batch_no", "B20261115",
                "expiry_date", "2027-11-15", "on_hand", 200, "reserved", 0, "in_transit", 0,
                "frozen", 0, "safety", 40, "available", 200, "version", 0, "quality_status", "qualified"));
        store.insert("inventory_items", row("item_id", "INV-003", "product_id", "P002", "material_id", "P002",
                "product_name", "LED尾灯 T3", "unit", "件", "category", "finished", "warehouse", "广州仓",
                "location_id", "LOC-B0101", "location_code", "B-01-01", "batch_no", "-",
                "expiry_date", "", "on_hand", 1200, "reserved", 0, "in_transit", 0,
                "frozen", 0, "safety", 200, "available", 1200, "version", 0, "quality_status", "qualified"));
        store.insert("inventory_items", row("item_id", "INV-004", "product_id", "RM01", "material_id", "RM01",
                "product_name", "LED芯片模组", "unit", "片", "category", "material", "warehouse", "上海仓",
                "location_id", "LOC-A0101", "location_code", "A-01-01", "batch_no", "-",
                "expiry_date", "", "on_hand", 800, "reserved", 0, "in_transit", 0,
                "frozen", 0, "safety", 200, "available", 800, "version", 0, "quality_status", "qualified"));
        store.insert("inventory_items", row("item_id", "INV-005", "product_id", "RM02", "material_id", "RM02",
                "product_name", "光学透镜", "unit", "片", "category", "material", "warehouse", "上海仓",
                "location_id", "LOC-A0102", "location_code", "A-01-02", "batch_no", "-",
                "expiry_date", "", "on_hand", 60, "reserved", 0, "in_transit", 0,
                "frozen", 0, "safety", 200, "available", 60, "version", 0, "quality_status", "qualified"));
    }

    private void initPurchaseCategories() {
        store.insert("purchase_categories", row("category_id", "PC01", "name", "生产资料", "code", "material", "description", "生产直接消耗的原材料/模组"));
        store.insert("purchase_categories", row("category_id", "PC02", "name", "办公耗材", "code", "office", "description", "办公用品与耗材"));
        store.insert("purchase_categories", row("category_id", "PC03", "name", "服务费", "code", "service", "description", "外包与专业服务"));
    }

    private void initTicketTypes() {
        store.insert("ticket_types", row("type_id", "TT01", "name", "投诉", "code", "complaint", "description", "客户投诉处理"));
        store.insert("ticket_types", row("type_id", "TT02", "name", "退款", "code", "refund", "description", "退款申请"));
        store.insert("ticket_types", row("type_id", "TT03", "name", "质量问题", "code", "quality", "description", "产品质量缺陷"));
        store.insert("ticket_types", row("type_id", "TT04", "name", "咨询", "code", "consult", "description", "售前售后咨询"));
    }

    private void initRoles() {
        insertRoleIfAbsent(row("role_id", "R_SALES", "name", "销售", "code", "sales",
                "permissions", perms("sales:order:list", "sales:order:create", "sales:order:update",
                        "sales:customer:list", "sales:customer:create", "sales:customer:update",
                        "sales:product:list", "sales:logistics:list", "sales:logistics:create",
                        "sales:logistics:update", "finance:arap:list"),
                "description", "销售岗位"));
        insertRoleIfAbsent(row("role_id", "R_SALES_MGR", "name", "销售经理", "code", "sales_manager",
                "permissions", perms("sales:order:list", "sales:order:create", "sales:order:update",
                        "sales:customer:list", "sales:customer:create", "sales:customer:update", "sales:customer:delete",
                        "sales:product:list", "sales:logistics:list", "sales:logistics:create",
                        "sales:logistics:update", "finance:arap:list"),
                "description", "销售管理岗位"));
        insertRoleIfAbsent(row("role_id", "R_PROC", "name", "采购", "code", "procurement",
                "permissions", perms("procurement:order:list", "procurement:order:create",
                        "procurement:order:update", "procurement:category:list", "procurement:category:create",
                        "inventory:stock:list", "inventory:inbound:list", "inventory:quality:list"),
                "description", "采购岗位"));
        insertRoleIfAbsent(row("role_id", "R_PROD", "name", "生产", "code", "production",
                "permissions", perms("production:workorder:list", "production:workorder:create",
                        "production:workorder:update", "production:plan:list", "production:plan:update",
                        "production:line:list", "production:line:update", "production:issue:list",
                        "production:issue:update", "inventory:stock:list", "inventory:stock:update",
                        "inventory:quality:list", "inventory:quality:create", "inventory:quality:update",
                        "inventory:inbound:list", "inventory:inbound:create", "hardware:device:list",
                        "hardware:device:update", "sales:logistics:list", "sales:logistics:create",
                        "sales:logistics:update"),
                "description", "生产岗位"));
        insertRoleIfAbsent(row("role_id", "R_FIN", "name", "财务", "code", "finance",
                "permissions", perms("finance:ledger:list", "finance:ledger:create", "finance:ledger:update",
                        "finance:arap:list", "finance:arap:update", "sales:order:list"),
                "description", "财务岗位"));
        insertRoleIfAbsent(row("role_id", "R_HR", "name", "人事", "code", "hr",
                "permissions", perms("hr:employee:list", "hr:employee:create", "hr:employee:update",
                        "hr:employee:delete", "system:user:list", "system:role:list"),
                "description", "人事岗位"));
        insertRoleIfAbsent(row("role_id", "R_SVC", "name", "客服", "code", "service",
                "permissions", perms("service:ticket:list", "service:ticket:create", "service:ticket:update"),
                "description", "客服岗位"));
        insertRoleIfAbsent(row("role_id", "R_ADMIN", "name", "管理员", "code", "admin",
                "permissions", perms("*"), "description", "系统管理员"));
        normalizeLegacyRolePermissions();
    }

    private java.util.List<String> perms(String... codes) {
        return Arrays.asList(codes);
    }

    private void insertRoleIfAbsent(Map<String, Object> role) {
        if (store.find("roles", "role_id", String.valueOf(role.get("role_id"))) == null) {
            store.insert("roles", role);
        }
    }

    /** 历史角色权限使用 sales:read/sales:write 等旧码，与权限目录不匹配；仅迁移仍在使用旧码的角色。 */
    private void normalizeLegacyRolePermissions() {
        java.util.Map<String, java.util.List<String>> templates = new java.util.LinkedHashMap<String, java.util.List<String>>();
        templates.put("sales", perms("sales:order:list", "sales:order:create", "sales:order:update",
                "sales:customer:list", "sales:customer:create", "sales:customer:update",
                "sales:product:list", "sales:logistics:list", "sales:logistics:create",
                "sales:logistics:update", "finance:arap:list"));
        templates.put("sales_manager", perms("sales:order:list", "sales:order:create", "sales:order:update",
                "sales:customer:list", "sales:customer:create", "sales:customer:update", "sales:customer:delete",
                "sales:product:list", "sales:logistics:list", "sales:logistics:create",
                "sales:logistics:update", "finance:arap:list"));
        templates.put("procurement", perms("procurement:order:list", "procurement:order:create",
                "procurement:order:update", "procurement:category:list", "procurement:category:create",
                "inventory:stock:list", "inventory:inbound:list", "inventory:quality:list"));
        templates.put("production", perms("production:workorder:list", "production:workorder:create",
                "production:workorder:update", "production:plan:list", "production:plan:update",
                "production:line:list", "production:line:update", "production:issue:list",
                "production:issue:update", "inventory:stock:list", "inventory:stock:update",
                "inventory:quality:list", "inventory:quality:create", "inventory:quality:update",
                "inventory:inbound:list", "inventory:inbound:create", "hardware:device:list",
                "hardware:device:update", "sales:logistics:list", "sales:logistics:create",
                "sales:logistics:update"));
        templates.put("finance", perms("finance:ledger:list", "finance:ledger:create", "finance:ledger:update",
                "finance:arap:list", "finance:arap:update", "sales:order:list"));
        templates.put("hr", perms("hr:employee:list", "hr:employee:create", "hr:employee:update",
                "hr:employee:delete", "system:user:list", "system:role:list"));
        templates.put("service", perms("service:ticket:list", "service:ticket:create", "service:ticket:update"));
        for (Map<String, Object> role : store.rows("roles")) {
            String code = String.valueOf(role.get("code"));
            java.util.List<String> target = templates.get(code);
            if (target == null) continue;
            Object current = role.get("permissions");
            boolean legacy = false;
            if (current instanceof java.util.List) {
                for (Object o : (java.util.List<?>) current) {
                    String perm = String.valueOf(o);
                    if (perm.endsWith(":read") || perm.endsWith(":write")
                            || perm.startsWith("customer:") || perm.startsWith("purchase:")
                            || perm.startsWith("supplier:") || perm.startsWith("pipeline:")) {
                        legacy = true;
                        break;
                    }
                }
            } else if (current instanceof String) {
                String perm = String.valueOf(current);
                legacy = perm.contains(":read") || perm.contains(":write");
            }
            if (legacy) {
                role.put("permissions", target);
                store.upsert("roles", "role_id", role);
            }
        }
    }

    private void initModelConfig() {
        // 系统级默认配置（user_id 为空表示全局模板）；每位用户保存配置后会有自己独立的生效配置
        store.insert("model_configs", row("config_id", "MC001", "user_id", "", "name", "默认模型",
                "provider", "mock", "model", "mock-agent", "base_url", "", "api_key", "",
                "active", 1, "description", "默认演示模型；在 AI 助理配置里保存后即为当前用户生效配置"));
    }

    private Map<String, Object> tier(int minQty, int price, int listPrice) {
        return Maps.of("min_qty", minQty, "price", price, "list_price", listPrice);
    }

    private Map<String, Object> station(String id, String name, String component, String type) {
        return Maps.of("id", id, "name", name, "component", component, "type", type, "duration_sec", 30);
    }

    private Map<String, Object> row(Object... kv) {
        Map<String, Object> m = Maps.of();
        for (int i = 0; i < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }
}
