package com.ainative.erp.domain;

import com.ainative.erp.agent.AssistantSkills;
import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.infra.RecordStore;
import com.ainative.erp.security.AuthContext;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 领域服务聚合：销售 / 库存 / 生产 / 采购 / 财务 / 人事 / 客服 七大业务模块。
 * 所有跨模块联动通过领域事件 + 事件总线完成，模块间不直接互相调用。
 */
@Service
public class DomainService {
    private final RecordStore store;
    private final EventBus bus;

    public DomainService(RecordStore store, EventBus bus) {
        this.store = store;
        this.bus = bus;
    }

    public EventBus bus() {
        return bus;
    }

    public Map<String, Object> customer(String customerId) {
        Map<String, Object> c = store.find("customers", "customer_id", customerId);
        if (c == null) throw AppError.notFound("客户不存在：" + customerId);
        return c;
    }

    public List<Map<String, Object>> listCustomers() {
        return new ArrayList<Map<String, Object>>(store.rows("customers"));
    }

    /** 新建客户：手机号查重（跨创建人需确认），支持客户转移。 */
    public Map<String, Object> createCustomer(Map<String, Object> body) {
        String id = body.get("customer_id") == null ? null : String.valueOf(body.get("customer_id"));
        if (id == null || id.trim().isEmpty()) id = Ids.next("C");
        if (store.find("customers", "customer_id", id) != null) {
            throw AppError.badRequest("客户ID已存在：" + id);
        }
        String company = String.valueOf(body.getOrDefault("company", ""));
        if (company.trim().isEmpty()) throw AppError.badRequest("客户公司名称不能为空");
        String phone = String.valueOf(body.getOrDefault("phone", "")).trim();
        boolean force = Boolean.TRUE.equals(body.get("force"));

        // 手机号查重：不同创建人创建相同手机号时，要求用户确认
        if (!phone.isEmpty() && !force) {
            for (Map<String, Object> exist : store.rows("customers")) {
                if (phone.equals(String.valueOf(exist.getOrDefault("phone", "")).trim())) {
                    String owner = String.valueOf(exist.getOrDefault("created_by", ""));
                    if (!com.ainative.erp.security.AuthContext.userId().equals(owner)) {
                        Map<String, Object> prompt = Maps.of("need_confirm", true, "phone", phone,
                                "existing_customer_id", exist.get("customer_id"),
                                "existing_company", exist.get("company"),
                                "existing_owner", owner,
                                "message", "该手机号已由他人创建客户：" + exist.get("company") + "（" + owner + "）。是否仍要创建？");
                        return prompt;
                    }
                }
            }
        }
        Map<String, Object> c = Maps.of("customer_id", id, "company", company,
                "contact", body.getOrDefault("contact", ""), "title", body.getOrDefault("title", ""),
                "industry", body.getOrDefault("industry", ""), "region", body.getOrDefault("region", ""),
                "level", body.getOrDefault("level", ""), "wecom_userid", body.getOrDefault("wecom_userid", ""),
                "phone", phone,
                "created_by", com.ainative.erp.security.AuthContext.userId(),
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("customers", c);
        bus.publish("customer.created", Maps.of("customer_id", id, "company", company));
        bus.dispatchAll();
        return c;
    }

    /** 客户转移：把客户负责人（created_by）转移给另一用户。 */
    public Map<String, Object> transferCustomer(String customerId, String toUserId) {
        Map<String, Object> c = store.find("customers", "customer_id", customerId);
        if (c == null) throw AppError.notFound("客户不存在：" + customerId);
        if (toUserId == null || toUserId.trim().isEmpty()) throw AppError.badRequest("目标用户不能为空");
        Map<String, Object> target = store.find("users", "user_id", toUserId);
        if (target == null) throw AppError.notFound("目标用户不存在：" + toUserId);
        String from = String.valueOf(c.getOrDefault("created_by", ""));
        c.put("created_by", toUserId);
        c.put("updated_by", com.ainative.erp.security.AuthContext.userId());
        c.put("updated_at", Ids.nowIso());
        c.put("transferred_from", from);
        store.upsert("customers", "customer_id", c);
        bus.publish("customer.transferred", Maps.of("customer_id", customerId,
                "from", from, "to", toUserId));
        bus.dispatchAll();
        return c;
    }

    public List<Map<String, Object>> listProducts() {
        return new ArrayList<Map<String, Object>>(store.rows("products"));
    }

    /**
     * 新建产品（生产模块能力）。必须关联至少一条产线；规格、BOM、阶梯报价、说明均落 extra。
     */
    public Map<String, Object> createProduct(Map<String, Object> body) {
        String productId = body.get("product_id") == null ? Ids.next("P") : String.valueOf(body.get("product_id"));
        if (store.find("products", "product_id", productId) != null) {
            throw AppError.badRequest("产品ID已存在：" + productId);
        }
        String name = String.valueOf(body.getOrDefault("name", ""));
        if (name.trim().isEmpty()) throw AppError.badRequest("产品名称不能为空");
        String spec = String.valueOf(body.getOrDefault("spec", "")).trim();
        String unit = String.valueOf(body.getOrDefault("unit", "")).trim();
        if (unit.isEmpty()) unit = "个"; // 兼容历史脚本；前端创建时必填
        // 全局唯一性：产品名称 + 规格
        checkProductUnique(name, spec, null);

        Object pipelineObj = body.get("pipeline_id");
        List<String> pids = parsePipelineIds(body.get("pipeline_ids"));
        if (pipelineObj != null && !String.valueOf(pipelineObj).isEmpty()
                && !pids.contains(String.valueOf(pipelineObj))) {
            pids.add(String.valueOf(pipelineObj));
        }
        if (pids.isEmpty()) {
            throw AppError.badRequest("新建产品必须关联产线（pipeline_ids 或 pipeline_id）");
        }
        // 校验产线存在
        for (String pid : pids) {
            if (store.find("pipelines", "pipeline_id", pid) == null) {
                throw AppError.notFound("关联产线不存在：" + pid);
            }
        }

        long listPrice = body.get("list_price") == null ? 0L : ((Number) body.get("list_price")).longValue();
        Map<String, Object> product = Maps.of(
                "product_id", productId, "name", name,
                "category", body.getOrDefault("category", "销售成品"),
                "status", body.getOrDefault("status", "active"),
                "unit", unit, "spec", spec,
                "list_price", listPrice,
                "specs", body.getOrDefault("specs", Maps.of()),
                "bom", body.getOrDefault("bom", Collections.emptyList()),
                "price_tiers", body.getOrDefault("price_tiers", Collections.emptyList()),
                "description", body.getOrDefault("description", ""),
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("products", product);

        // 写产品↔产线多对多关联（含每条产线生产该产品的日产量）
        Map<String, Integer> caps = parsePipelineCapacities(body.get("pipeline_ids"));
        boolean first = true;
        for (String pid : pids) {
            store.insert("product_pipelines", Maps.of("id", Ids.next("PP"), "product_id", productId,
                    "pipeline_id", pid, "is_primary", first ? 1 : 0,
                    "daily_capacity", caps.containsKey(pid) ? caps.get(pid) : 0,
                    "created_at", Ids.nowIso()));
            first = false;
        }
        // 写 BOM 表
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> bom = body.get("bom") instanceof List
                ? (List<Map<String, Object>>) body.get("bom") : Collections.<Map<String, Object>>emptyList();
        for (Map<String, Object> b : bom) {
            Object mid = b.get("material_id");
            if (mid == null) continue;
            store.insert("product_bom", Maps.of("bom_id", Ids.next("BOM"), "product_id", productId,
                    "material_id", String.valueOf(mid),
                    "qty_per_unit", b.get("qty_per_unit") == null ? 1 : b.get("qty_per_unit")));
        }
        product.put("pipeline_ids", pids);
        return product;
    }

    /** 修改产品主数据：名称/价格/分类/规格/BOM/阶梯报价/关联产线均可编辑。 */
    @SuppressWarnings("unchecked")
    public Map<String, Object> updateProduct(String productId, Map<String, Object> body) {
        Map<String, Object> product = store.find("products", "product_id", productId);
        if (product == null) throw AppError.notFound("产品不存在：" + productId);
        // v4.5 状态保护：启用状态不支持编辑。任何 status 变更都拒绝；
        // 若存在在途单据（销售/采购/生产未达终态），明确提示禁止变更状态，
        // 防止修改单位/单价/状态造成生产事故或资损。
        if (body.containsKey("status")) {
            String newStatus = String.valueOf(body.get("status"));
            String oldStatus = String.valueOf(product.getOrDefault("status", "active"));
            if (!newStatus.equals(oldStatus)) {
                if (hasInFlightOrders(productId)) {
                    throw AppError.invalidState("产品 " + productId + " 存在在途订单（销售/采购/生产未达终态），禁止修改启用状态");
                }
                throw AppError.invalidState("产品启用状态不支持编辑：" + productId);
            }
        }
        String[] simple = {"name", "category", "description", "unit", "spec"};
        for (String key : simple) {
            if (body.containsKey(key)) product.put(key, body.get(key));
        }
        if (body.containsKey("name") || body.containsKey("spec")) {
            checkProductUnique(String.valueOf(product.get("name")),
                    String.valueOf(product.getOrDefault("spec", "")).trim(), productId);
        }
        if (body.containsKey("list_price")) {
            product.put("list_price", body.get("list_price") == null ? 0L
                    : ((Number) body.get("list_price")).longValue());
        }
        if (body.containsKey("specs")) product.put("specs", body.getOrDefault("specs", Maps.of()));
        if (body.containsKey("price_tiers")) product.put("price_tiers", body.getOrDefault("price_tiers", Collections.emptyList()));
        if (body.containsKey("bom")) product.put("bom", body.getOrDefault("bom", Collections.emptyList()));
        product.put("updated_at", Ids.nowIso());

        // 重建产线关联
        if (body.containsKey("pipeline_ids") || body.containsKey("pipeline_id")) {
            List<String> pids = parsePipelineIds(body.get("pipeline_ids"));
            Object one = body.get("pipeline_id");
            if (one != null && !String.valueOf(one).isEmpty() && !pids.contains(String.valueOf(one))) {
                pids.add(String.valueOf(one));
            }
            for (String pid : pids) {
                if (store.find("pipelines", "pipeline_id", pid) == null) {
                    throw AppError.notFound("关联产线不存在：" + pid);
                }
            }
            for (Map<String, Object> pp : store.rows("product_pipelines")) {
                if (productId.equals(pp.get("product_id"))) {
                    store.remove("product_pipelines", "id", String.valueOf(pp.get("id")));
                }
            }
            Map<String, Integer> caps = parsePipelineCapacities(body.get("pipeline_ids"));
            boolean first = true;
            for (String pid : pids) {
                store.insert("product_pipelines", Maps.of("id", Ids.next("PP"), "product_id", productId,
                        "pipeline_id", pid, "is_primary", first ? 1 : 0,
                        "daily_capacity", caps.containsKey(pid) ? caps.get(pid) : 0,
                        "created_at", Ids.nowIso()));
                first = false;
            }
        }

        // 重建 BOM
        if (body.containsKey("bom")) {
            List<Map<String, Object>> bom = body.get("bom") instanceof List
                    ? (List<Map<String, Object>>) body.get("bom") : Collections.<Map<String, Object>>emptyList();
            for (Map<String, Object> old : store.rows("product_bom")) {
                if (productId.equals(old.get("product_id"))) {
                    store.remove("product_bom", "bom_id", String.valueOf(old.get("bom_id")));
                }
            }
            for (Map<String, Object> b : bom) {
                Object mid = b.get("material_id");
                if (mid == null) continue;
                store.insert("product_bom", Maps.of("bom_id", Ids.next("BOM"), "product_id", productId,
                        "material_id", String.valueOf(mid), "qty_per_unit",
                        b.get("qty_per_unit") == null ? 1 : b.get("qty_per_unit")));
            }
        }
        store.upsert("products", "product_id", product);
        bus.publish("product.updated", Maps.of("product_id", productId, "name", product.get("name")));
        bus.dispatchAll();
        return product;
    }

    /** 判断产品是否存在在途单据：销售订单/采购订单/生产工单未达终态。 */
    private boolean hasInFlightOrders(String productId) {
        // 销售订单：items 含该产品且状态非终态
        for (Map<String, Object> o : store.rows("sales_orders")) {
            String st = String.valueOf(o.getOrDefault("status", ""));
            if (SalesOrderStatusMachine.isFinal(st) || SalesOrderStatusMachine.RETURNED.equals(st)) continue;
            if (orderContainsProduct(o.get("items"), productId)) return true;
        }
        // 采购订单：product_id 匹配且状态非终态
        for (Map<String, Object> po : store.rows("purchase_orders")) {
            if (!productId.equals(String.valueOf(po.getOrDefault("product_id", "")))) continue;
            String st = String.valueOf(po.getOrDefault("status", ""));
            if (!"已收货".equals(st) && !"已入库".equals(st) && !"已完成".equals(st)) return true;
        }
        // 生产工单：product_id 匹配且未完工
        for (Map<String, Object> wo : store.rows("work_orders")) {
            if (!productId.equals(String.valueOf(wo.getOrDefault("product_id", "")))) continue;
            if (!"已完工".equals(String.valueOf(wo.getOrDefault("status", "")))) return true;
        }
        return false;
    }

    /** 订单 items 是否包含指定产品。 */
    @SuppressWarnings("unchecked")
    private boolean orderContainsProduct(Object itemsObj, String productId) {
        if (!(itemsObj instanceof List)) return false;
        for (Object o : (List<Object>) itemsObj) {
            if (o instanceof Map && productId.equals(String.valueOf(((Map<?, ?>) o).get("product_id")))) return true;
        }
        return false;
    }

    /** 物流单是否间接引用了指定产品（通过销售订单 / 生产工单）。 */
    private boolean logisticsRefsProduct(Map<String, Object> log, String productId) {
        String refType = str(log.get("ref_type")), refId = str(log.get("ref_id"));
        if (refId.isEmpty()) return false;
        if ("sales".equals(refType)) {
            Map<String, Object> o = store.find("sales_orders", "order_id", refId);
            return o != null && orderContainsProduct(o.get("items"), productId);
        }
        if ("production".equals(refType) || "workorder".equals(refType)) {
            Map<String, Object> wo = store.find("work_orders", "workorder_id", refId);
            return wo != null && productId.equals(str(wo.get("product_id")));
        }
        if ("purchase".equals(refType)) {
            Map<String, Object> po = store.find("purchase_orders", "purchase_id", refId);
            return po != null && productId.equals(str(po.get("product_id")));
        }
        return false;
    }

    /**
     * 删除产品：级联清理产线关联与 BOM；若被销售订单/生产工单/库存引用则拒绝删除，
     * 避免历史单据出现孤儿产品。可通过 force=true 强制删除（仅清理主数据与关联）。
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> deleteProduct(String productId, boolean force) {
        Map<String, Object> product = store.find("products", "product_id", productId);
        if (product == null) throw AppError.notFound("产品不存在：" + productId);
        List<String> refs = new ArrayList<String>();
        for (Map<String, Object> o : store.rows("sales_orders")) {
            Object itemsObj = o.get("items");
            if (itemsObj instanceof List) {
                for (Object it : (List<Object>) itemsObj) {
                    if (it instanceof Map && productId.equals(String.valueOf(((Map<?, ?>) it).get("product_id")))) {
                        refs.add("销售订单 " + o.get("order_id"));
                        break;
                    }
                }
            }
        }
        for (Map<String, Object> w : store.rows("work_orders")) {
            if (productId.equals(String.valueOf(w.get("product_id")))) refs.add("生产工单 " + w.get("workorder_id"));
        }
        for (Map<String, Object> s : store.rows("stock")) {
            if (productId.equals(String.valueOf(s.get("product_id")))) refs.add("库存台账");
        }
        // 全链路引用检查：采购/质检/入库/领用/出库/流水/物流，避免删除后出现孤儿单据
        for (Map<String, Object> po : store.rows("purchase_orders")) {
            if (productId.equals(str(po.get("product_id")))) refs.add("采购订单 " + po.get("purchase_id"));
        }
        for (Map<String, Object> qc : store.rows("inspections")) {
            if (productId.equals(str(qc.get("product_id")))) refs.add("质检单 " + qc.get("inspection_id"));
        }
        for (Map<String, Object> ib : store.rows("inbound_orders")) {
            if (productId.equals(str(ib.get("product_id")))) refs.add("入库单 " + ib.get("inbound_id"));
        }
        for (Map<String, Object> mi : store.rows("material_issues")) {
            if (productId.equals(str(mi.get("product_id"))) || productId.equals(str(mi.get("material_id")))) {
                refs.add("领用单 " + mi.get("issue_id"));
            }
        }
        for (Map<String, Object> ob : store.rows("outbound_orders")) {
            if (productId.equals(str(ob.get("product_id")))) refs.add("出库单 " + ob.get("outbound_id"));
        }
        for (Map<String, Object> mv : store.rows("stock_movements")) {
            if (productId.equals(str(mv.get("product_id")))) refs.add("库存流水 " + mv.get("movement_id"));
        }
        for (Map<String, Object> lg : store.rows("logistics")) {
            if (logisticsRefsProduct(lg, productId)) refs.add("物流单 " + lg.get("logistics_id"));
        }
        if (!refs.isEmpty() && !force) {
            throw AppError.invalidState("产品已被引用，不能直接删除：" + String.join("、", refs)
                    + "。如需强制删除请确认。");
        }
        int pp = 0, bom = 0;
        for (Map<String, Object> row : store.rows("product_pipelines")) {
            if (productId.equals(String.valueOf(row.get("product_id")))) {
                store.remove("product_pipelines", "id", String.valueOf(row.get("id"))); pp++;
            }
        }
        for (Map<String, Object> row : store.rows("product_bom")) {
            if (productId.equals(String.valueOf(row.get("product_id")))) {
                store.remove("product_bom", "bom_id", String.valueOf(row.get("bom_id"))); bom++;
            }
        }
        store.remove("products", "product_id", productId);
        bus.publish("product.deleted", Maps.of("product_id", productId, "name", product.get("name"),
                "pipelines_removed", pp, "bom_removed", bom, "forced", force));
        bus.dispatchAll();
        return Maps.of("product_id", productId, "deleted", true, "pipelines_removed", pp,
                "bom_removed", bom, "references", refs, "forced", force);
    }

    /** 查询某产品关联的产线（多对多）。 */
    public List<Map<String, Object>> pipelinesOfProduct(String productId) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> pp : store.rows("product_pipelines")) {
            if (productId.equals(pp.get("product_id"))) out.add(pp);
        }
        return out;
    }

    /** 查询某产线可生产的产品（多对多）。 */
    public List<Map<String, Object>> productsOfPipeline(String pipelineId) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> pp : store.rows("product_pipelines")) {
            if (pipelineId.equals(str(pp.get("pipeline_id")))) {
                Map<String, Object> p = store.find("products", "product_id", str(pp.get("product_id")));
                if (p != null) out.add(p);
            }
        }
        return out;
    }

    /**
     * 产线-产品兼容性校验：产线必须在产品主数据中支持该产品。
     * 统一供工单创建/编辑/排产/投产使用，避免各入口规则不一致。
     */
    public boolean pipelineSupportsProduct(String pipelineId, String productId) {
        if (pipelineId == null || productId == null) return false;
        String line = str(pipelineId).trim();
        String product = str(productId).trim();
        if (line.isEmpty() || product.isEmpty() || "null".equals(line) || "null".equals(product)) return false;
        for (Map<String, Object> pp : store.rows("product_pipelines")) {
            if (line.equals(str(pp.get("pipeline_id"))) && product.equals(str(pp.get("product_id")))) {
                return true;
            }
        }
        return false;
    }

    /** 产线-产品兼容性错误文案（含修复指引）。 */
    private AppError pipelineProductError(String pipelineId, String productId, String productName) {
        String product = productName == null || productName.trim().isEmpty() ? productId : productName;
        return AppError.invalidState("流水线 " + pipelineId + " 不支持生产产品 " + product
                + "（" + productId + "），请先在产品主数据中维护该产线-产品关联");
    }

    /** 产品是否存在（用于兼容性提示文案）。 */
    private String productNameOf(String productId) {
        Map<String, Object> p = store.find("products", "product_id", productId);
        return p == null ? "" : str(p.get("name"));
    }

    /** 产品全局唯一性校验：名称 + 规格组合唯一。 */
    private void checkProductUnique(String name, String spec, String excludeId) {
        for (Map<String, Object> p : store.rows("products")) {
            if (excludeId != null && excludeId.equals(String.valueOf(p.get("product_id")))) continue;
            String pName = String.valueOf(p.getOrDefault("name", ""));
            String pSpec = String.valueOf(p.getOrDefault("spec", "")).trim();
            if (name.equals(pName) && spec.equals(pSpec)) {
                throw AppError.badRequest("产品已存在（名称+规格唯一）：" + name + " / " + spec);
            }
        }
    }

    /** 解析产线日产量配置：[{pipeline_id:"PL001", daily_capacity:500}] → {PL001:500}。 */
    @SuppressWarnings("unchecked")
    private static Map<String, Integer> parsePipelineCapacities(Object value) {
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        if (!(value instanceof List)) return out;
        for (Object o : (List<Object>) value) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> m = (Map<String, Object>) o;
            Object pid = m.get("pipeline_id") == null ? m.get("id") : m.get("pipeline_id");
            Object cap = m.get("daily_capacity") == null ? m.get("capacity") : m.get("daily_capacity");
            if (pid != null && cap instanceof Number) {
                out.put(String.valueOf(pid), ((Number) cap).intValue());
            }
        }
        return out;
    }

    /** 解析 pipeline_ids：兼容字符串数组 ["PL001"] 与对象数组 [{pipeline_id:"PL001"}]。 */
    @SuppressWarnings("unchecked")
    private static List<String> parsePipelineIds(Object value) {
        List<String> out = new ArrayList<String>();
        if (!(value instanceof List)) return out;
        for (Object o : (List<Object>) value) {
            Object v = null;
            if (o instanceof Map) {
                Map<String, Object> m = (Map<String, Object>) o;
                v = m.get("pipeline_id") == null ? m.get("id") : m.get("pipeline_id");
            } else {
                v = o;
            }
            if (v != null && !String.valueOf(v).isEmpty() && !out.contains(String.valueOf(v))) {
                out.add(String.valueOf(v));
            }
        }
        return out;
    }

    private static boolean isDecimal(String s) {
        try { Double.parseDouble(s.trim()); return true; }
        catch (Exception e) { return false; }
    }

    /** 阶梯报价：命中 min_qty <= qty 的最大档位。 */
    @SuppressWarnings("unchecked")
    private long priceOf(Map<String, Object> product, int qty) {
        Object tiersObj = product.get("price_tiers");
        long fallback = product.get("list_price") == null ? 0L : ((Number) product.get("list_price")).longValue();
        if (!(tiersObj instanceof List)) return fallback;
        long bestPrice = fallback;
        int bestQty = -1;
        for (Object o : (List<Object>) tiersObj) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> t = (Map<String, Object>) o;
            int minQty = t.get("min_qty") == null ? 0 : ((Number) t.get("min_qty")).intValue();
            long p = t.get("price") == null ? fallback : ((Number) t.get("price")).longValue();
            if (minQty <= qty && minQty >= bestQty) {
                bestQty = minQty;
                bestPrice = p;
            }
        }
        return bestQty < 0 ? fallback : bestPrice;
    }

    // ===================== 销售模块 =====================

    /** 创建销售订单（两段式确认：confirmed=false 只预览不写库）。 */
    public Map<String, Object> createOrder(String customerId, List<Map<String, Object>> items,
                                           String deliveryDate, boolean confirmed) {
        Map<String, Object> customer = store.find("customers", "customer_id", customerId);
        if (customer == null) throw AppError.notFound("客户不存在：" + customerId);

        long totalFen = 0;
        List<Map<String, Object>> normalized = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> item : items) {
            if (item == null || item.get("product_id") == null) throw AppError.badRequest("订单明细缺少 product_id");
            String pid = String.valueOf(item.get("product_id"));
            Map<String, Object> product = store.find("products", "product_id", pid);
            if (product == null) throw AppError.badRequest("产品不存在：" + pid);
            Object qtyObj = item.get("qty");
            if (!(qtyObj instanceof Number)) throw AppError.badRequest("数量必须为数字：" + pid);
            int qty = ((Number) qtyObj).intValue();
            if (qty <= 0) throw AppError.badRequest("数量必须大于 0");
            // 价格：优先使用前端可修改的 unit_price（元，支持 3 位小数）；否则取阶梯报价/目录价（分）
            Object unitPriceObj = item.get("unit_price");
            Object priceObj = item.get("price");
            long price;
            double unitPrice;
            if (unitPriceObj instanceof Number || (unitPriceObj != null && isDecimal(String.valueOf(unitPriceObj)))) {
                unitPrice = unitPriceObj instanceof Number
                        ? ((Number) unitPriceObj).doubleValue()
                        : Double.parseDouble(String.valueOf(unitPriceObj).trim());
                if (unitPrice < 0) throw AppError.badRequest("单价不能为负数");
                unitPrice = Math.round(unitPrice * 1000.0) / 1000.0; // 保留 3 位小数
                price = Math.round(unitPrice * 100.0);                // 兼容分制字段
            } else if (priceObj != null) {
                price = priceObj instanceof Number ? ((Number) priceObj).longValue()
                        : Long.parseLong(String.valueOf(priceObj).trim());
                unitPrice = price / 100.0;
            } else {
                price = priceOf(product, qty);
                unitPrice = price / 100.0;
            }
            long lineAmount = Math.round(unitPrice * qty * 100.0); // 总价按 3 位单价精确计算（分）
            Map<String, Object> line = Maps.of("product_id", pid, "name", product.get("name"),
                    "specs", product.get("specs"), "qty", qty,
                    "unit_price", unitPrice, "price", price, "amount", lineAmount,
                    "warehouse", str(item.get("warehouse")).isEmpty() ? "上海仓" : str(item.get("warehouse")),
                    "price_source", unitPriceObj != null ? "手工指定(3位小数)" :
                            (priceObj == null ? "阶梯报价/目录价(来自生产模块)" : "手工指定"));
            normalized.add(line);
            totalFen += lineAmount;
        }

        Map<String, Object> draft = Maps.of("customer_id", customerId, "company", customer.get("company"),
                "items", normalized, "total_amount", totalFen, "delivery_date", deliveryDate);
        if (!confirmed) {
            draft.put("status", "预览");
            draft.put("hint", "请确认后调用 create_order 并传 confirmed=true");
            return draft;
        }

        String orderId = Ids.next("SO");
        Map<String, Object> order = Maps.of("order_id", orderId, "customer_id", customerId,
                "company", customer.get("company"), "items", normalized, "total_amount", totalFen,
                "delivery_date", deliveryDate, "status", "已确认", "created_at", Ids.nowIso());
        store.insert("sales_orders", order);

        // 记录数据飞轮：销售
        recordFlywheel("sales", orderId, Maps.of("customer_id", customerId, "amount", totalFen,
                "items", normalized.size(), "date", LocalDate.now().toString()));

        // 销售 → 财务：复式借贷分录（借 应收账款 / 贷 主营业务收入）
        Map<String, Object> ledger = writeLedger("sales", orderId, totalFen, String.valueOf(customer.get("company")));
        order.put("ledger_voucher", ledger.get("voucher_no"));

        bus.publish("sales.order.confirmed", Maps.of("order_id", orderId, "customer_id", customerId,
                "items", normalized, "total_amount", totalFen));
        bus.dispatchAll();
        order.put("events", "sales.order.confirmed 已发布并投递");
        store.upsert("sales_orders", "order_id", order); // 显式写回，保证 file / mysql 两种实现行为一致
        return order;
    }

    /**
     * 销售单状态重算（幂等）：根据关联的生产工单 / 入库单 / 物流单 / 收款单推导最新状态，
     * 只向前推进、不回退。任何关联单据状态变化都调用本方法，避免各处直接改 status 造成不一致。
     *
     * <p>规则：待确认/已确认 →（有工单已排产）已排产 →（工单投产）生产中 →
     * （全部工单完工且成品入库）已入库 →（物流出库）已出库 →（物流交割）已交割 →
     * （有部分收款）部分回款 →（收齐）已完成。</p>
     */
    public Map<String, Object> refreshOrderStatus(String orderId) {
        Map<String, Object> order = store.find("sales_orders", "order_id", orderId);
        if (order == null) return null;
        String current = String.valueOf(order.getOrDefault("status", "已确认"));
        if (SalesOrderStatusMachine.isFinal(current)) return order; // 终态不再重算

        String derived = current;
        // 关联该订单的工单
        List<Map<String, Object>> wos = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> wo : store.rows("work_orders")) {
            if (orderId.equals(String.valueOf(wo.getOrDefault("order_id", "")))) wos.add(wo);
        }
        // 工单状态：待生产 → 已排产 → 已完工。「生产中」由已排产且计划开工日已到推导：
        // - 已排产且 planned_start 在未来 → 销售单「已排产」
        // - 已排产且 planned_start 已到/已过（或明确标记生产中）→ 销售单「生产中」
        // 这样避免工单一排产销售单就跳过「已排产」直接进入「生产中」。
        LocalDate today = LocalDate.now();
        boolean anyScheduled = false, anyProducing = false, allCompleted = !wos.isEmpty();
        for (Map<String, Object> wo : wos) {
            String st = String.valueOf(wo.getOrDefault("status", ""));
            if ("已排产".equals(st)) anyScheduled = true;
            if ("生产中".equals(st)) {
                anyProducing = true;
            } else if ("已排产".equals(st)) {
                // 用计划开工日判断是否已实际投产（兼容 ISO 日期 yyyy-MM-dd 与完整时间串）
                if (workOrderStarted(wo, today)) anyProducing = true;
            } else if ("已完工".equals(st)) {
                anyProducing = true; // 已完工必然经历过生产阶段
            }
            if (!"已完工".equals(st)) allCompleted = false;
        }
        if (anyScheduled) derived = SalesOrderStatusMachine.later(derived, "已排产");
        if (anyProducing) derived = SalesOrderStatusMachine.later(derived, "生产中");
        if (allCompleted && hasFinishedInbound(orderId)) derived = SalesOrderStatusMachine.later(derived, "已入库");

        // 已出库优先依据出库单：必须有已确认的销售出库单，物流文字只作为交割辅助信号
        boolean outboundDone = false;
        for (Map<String, Object> out : store.rows("outbound_orders")) {
            if ("sales_order".equals(str(out.get("source_type")))
                    && orderId.equals(str(out.get("sales_order_id")))
                    && DocumentStatusRules.OUT_DONE.equals(str(out.get("status")))) {
                outboundDone = true;
                break;
            }
        }
        if (outboundDone) derived = SalesOrderStatusMachine.later(derived, "已出库");
        Map<String, Object> logistics = findLogisticsByRef("sales", orderId);
        if (logistics != null && outboundDone
                && DocumentStatusRules.logisticsDelivered(str(logistics.get("status")))) {
            derived = SalesOrderStatusMachine.later(derived, "已交割");
        }

        // 收款：只统计「已收款」状态的 AR，排除订单确认时自动生成的「待收款」应收挂账
        long received = paidAmountOf(orderId);
        long total = order.get("total_amount") instanceof Number ? ((Number) order.get("total_amount")).longValue() : 0;
        if (received > 0 && index(derived) >= SalesOrderStatusMachine.index("已交割")) {
            derived = received >= total ? "已完成" : "部分回款";
        }

        if (!derived.equals(current)) {
            SalesOrderStatusMachine.assertTransition(current, derived);
            order.put("status", derived);
            store.upsert("sales_orders", "order_id", order);
            bus.publish("sales.order.status.changed", Maps.of("order_id", orderId,
                    "from", current, "to", derived));
        }
        return order;
    }

    /** 统计订单实际已收款金额：仅 status=已收款 的 AR 才计入，排除「待收款」挂账。 */
    private long paidAmountOf(String orderId) {
        long received = 0;
        for (Map<String, Object> ar : store.rows("ars")) {
            if (!orderId.equals(String.valueOf(ar.getOrDefault("order_id", "")))) continue;
            String arStatus = String.valueOf(ar.getOrDefault("status", ""));
            if (!"已收款".equals(arStatus)) continue; // 待收款/已冲销不计入
            if (ar.get("amount") instanceof Number) received += ((Number) ar.get("amount")).longValue();
        }
        return received;
    }

    /** 判断已排产工单是否已到计划开工日（视为进入生产阶段）。 */
    private boolean workOrderStarted(Map<String, Object> wo, LocalDate today) {
        Object ps = wo.get("planned_start");
        if (ps == null || String.valueOf(ps).trim().isEmpty()) return false;
        try {
            String s = String.valueOf(ps);
            if (s.length() >= 10) s = s.substring(0, 10);
            LocalDate start = LocalDate.parse(s);
            return !start.isAfter(today); // 开工日 <= 今天
        } catch (Exception e) {
            return false; // 日期格式异常时保守处理，仍视为已排产
        }
    }

    /** 该订单是否已有成品入库单（完工入库）。 */
    private boolean hasFinishedInbound(String orderId) {
        for (Map<String, Object> ib : store.rows("inbound_orders")) {
            if ("production".equals(ib.get("ref_type")) && orderId.equals(String.valueOf(ib.get("ref_id")))) return true;
        }
        // 兼容：工单带 order_id，入库单 ref_id 为工单号
        for (Map<String, Object> wo : store.rows("work_orders")) {
            if (!orderId.equals(String.valueOf(wo.getOrDefault("order_id", "")))) continue;
            String woId = String.valueOf(wo.get("workorder_id"));
            for (Map<String, Object> ib : store.rows("inbound_orders")) {
                if ("production".equals(ib.get("ref_type")) && woId.equals(String.valueOf(ib.get("ref_id")))) return true;
            }
        }
        return false;
    }

    /** 按 ref_type + ref_id 查物流单。 */
    private Map<String, Object> findLogisticsByRef(String refType, String refId) {
        for (Map<String, Object> log : store.rows("logistics")) {
            if (refType.equals(log.get("ref_type")) && refId.equals(String.valueOf(log.getOrDefault("ref_id", "")))) return log;
        }
        return null;
    }

    /** 状态序号代理（避免 DomainService 直接依赖静态索引写法）。 */
    private int index(String status) {
        return SalesOrderStatusMachine.index(status);
    }

    /** 校验销售单可修改（已排产及之后禁止）。供更新订单接口调用。 */
    public void assertOrderEditable(String orderId) {
        Map<String, Object> order = getOrder(orderId);
        SalesOrderStatusMachine.assertEditable(String.valueOf(order.getOrDefault("status", "")), orderId);
    }

    /** 状态机元信息（供工具目录/前端展示）。 */
    public Map<String, Object> salesOrderStatusMachine() {
        return SalesOrderStatusMachine.describe();
    }

    /**
     * 交期估算（兜底日期）：
     * 规则 = 该产线当前排产计划 + 待排产数量 + 本次数量，再除以该产线生产该产品的日产量。
     * 一条产线同时只生产一种产品；一个产品可在多条产线生产时不平均分配，全部放到主产线。
     * 多个产品取最晚日期作为订单兜底交期。
     */
    public Map<String, Object> estimateDelivery(List<Map<String, Object>> items) {
        if (items == null || items.isEmpty()) throw AppError.badRequest("items 不能为空");
        LocalDate cursor = LocalDate.now();
        List<Map<String, Object>> details = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> item : items) {
            String pid = item.get("product_id") == null ? "" : String.valueOf(item.get("product_id"));
            int qty = item.get("qty") == null ? 0 : ((Number) item.get("qty")).intValue();
            if (pid.isEmpty() || qty <= 0) throw AppError.badRequest("订单明细必须包含 product_id 与有效 qty");
            Map<String, Object> product = store.find("products", "product_id", pid);
            if (product == null) throw AppError.badRequest("产品不存在：" + pid);

            // 选择主产线（is_primary=1），否则选产能最高的；不拆分到多条产线
            String lineId = null;
            int capacity = 0;
            for (Map<String, Object> pp : store.rows("product_pipelines")) {
                if (!pid.equals(String.valueOf(pp.get("product_id")))) continue;
                String lid = String.valueOf(pp.get("pipeline_id"));
                int cap = pp.get("daily_capacity") == null ? 0 : ((Number) pp.get("daily_capacity")).intValue();
                boolean primary = pp.get("is_primary") instanceof Number
                        && ((Number) pp.get("is_primary")).intValue() == 1;
                if (primary) { lineId = lid; capacity = cap; break; }
                if (lineId == null || cap > capacity) { lineId = lid; capacity = cap; }
            }
            if (lineId == null) lineId = "PL001";
            if (capacity <= 0) capacity = 100; // 未配置日产量时的兜底产能

            // 该产线上占用产能的工单 = 已排产计划中"结束日在今天及以后"的 + 待生产的（待排产）。
            // 已完工不计；已排产但计划结束日已过期的历史单视为已完成，避免陈年旧单把交期算到几年后。
            int pending = 0;
            String today = LocalDate.now().toString();
            for (Map<String, Object> wo : store.rows("work_orders")) {
                String status = String.valueOf(wo.getOrDefault("status", ""));
                if (!lineId.equals(String.valueOf(wo.get("pipeline_id")))) continue;
                boolean scheduled = "已排产".equals(status);
                boolean waiting = "待生产".equals(status) || "pending".equalsIgnoreCase(status);
                if (!scheduled && !waiting) continue;
                if (scheduled) {
                    String plannedEnd = String.valueOf(wo.getOrDefault("planned_end", ""));
                    // 无计划结束日或计划已过期 → 视为历史遗留，不占用未来产能
                    if (plannedEnd.isEmpty() || "null".equals(plannedEnd) || plannedEnd.compareTo(today) < 0) continue;
                }
                Object wq = wo.get("qty");
                if (wq instanceof Number) pending += ((Number) wq).intValue();
            }
            int total = pending + qty;
            int days = (int) Math.ceil((double) total / capacity);
            LocalDate delivery = LocalDate.now().plusDays(Math.max(1, days));
            if (delivery.isAfter(cursor)) cursor = delivery;

            details.add(Maps.of("product_id", pid, "product_name", product.get("name"),
                    "qty", qty, "pipeline_id", lineId, "daily_capacity", capacity,
                    "pending_qty", pending, "total_qty", total, "need_days", days,
                    "delivery_date", delivery.toString()));
        }
        return Maps.of("delivery_date", cursor.toString(), "details", details,
                "hint", "按主产线排产+待排产+本次数量与日产量计算的兜底交期；一条产线同时只生产一种产品");
    }

    public List<Map<String, Object>> listOrders() {
        return new ArrayList<Map<String, Object>>(store.rows("sales_orders"));
    }

    public Map<String, Object> getOrder(String orderId) {
        Map<String, Object> o = store.find("sales_orders", "order_id", orderId);
        if (o == null) throw AppError.notFound("订单不存在：" + orderId);
        return o;
    }

    /**
     * 修改销售单（v4.5）：仅允许在「已排产」之前修改。
     * 一旦关联工单进入排产，销售单被锁定，避免单价/数量/交期变更造成的生产与资金损失。
     * 幂等：状态未变化 + 内容一致时直接返回，不产生重复事件。
     */
    public Map<String, Object> updateOrder(String orderId, Map<String, Object> body) {
        Map<String, Object> order = getOrder(orderId);
        // 排产锁定校验（幂等：任何重复修改请求都会被同样拒绝）
        SalesOrderStatusMachine.assertEditable(String.valueOf(order.getOrDefault("status", "")), orderId);

        boolean changed = false;
        if (body.containsKey("delivery_date")) {
            String d = String.valueOf(body.get("delivery_date"));
            if (!d.equals(String.valueOf(order.getOrDefault("delivery_date", "")))) {
                order.put("delivery_date", d);
                changed = true;
            }
        }
        // 允许修改明细（数量/单价），重算总价；产品ID不变以维持生产关联
        if (body.get("items") instanceof List) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> incoming = (List<Map<String, Object>>) body.get("items");
            List<Map<String, Object>> currentItems = order.get("items") instanceof List
                    ? (List<Map<String, Object>>) order.get("items") : new ArrayList<Map<String, Object>>();
            Map<String, Map<String, Object>> byPid = new LinkedHashMap<String, Map<String, Object>>();
            for (Map<String, Object> ci : currentItems) byPid.put(String.valueOf(ci.get("product_id")), ci);
            long totalFen = 0;
            List<Map<String, Object>> normalized = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> item : incoming) {
                String pid = item.get("product_id") == null ? "" : String.valueOf(item.get("product_id"));
                Map<String, Object> base = byPid.containsKey(pid) ? byPid.get(pid) : item;
                Map<String, Object> line = new LinkedHashMap<String, Object>(base);
                if (item.get("qty") instanceof Number) {
                    int qty = ((Number) item.get("qty")).intValue();
                    if (qty <= 0) throw AppError.badRequest("数量必须大于 0：" + pid);
                    line.put("qty", qty);
                }
                if (item.get("unit_price") != null) {
                    double up;
                    try {
                        up = Double.parseDouble(String.valueOf(item.get("unit_price")).trim());
                    } catch (Exception e) {
                        throw AppError.badRequest("单价格式错误：" + pid);
                    }
                    if (up < 0) throw AppError.badRequest("单价不能为负数");
                    up = Math.round(up * 1000.0) / 1000.0;
                    line.put("unit_price", up);
                    line.put("price", Math.round(up * 100.0));
                }
                int qty = line.get("qty") instanceof Number ? ((Number) line.get("qty")).intValue() : 0;
                double up = line.get("unit_price") instanceof Number
                        ? ((Number) line.get("unit_price")).doubleValue()
                        : (line.get("price") instanceof Number ? ((Number) line.get("price")).doubleValue() / 100.0 : 0);
                line.put("amount", Math.round(up * qty * 100.0));
                totalFen += ((Number) line.get("amount")).longValue();
                normalized.add(line);
            }
            order.put("items", normalized);
            order.put("total_amount", totalFen);
            changed = true;
        }
        if (!changed) {
            return order; // 幂等：无实质变更
        }
        order.put("status", "已确认"); // 修改后回到已确认（尚未排产时才允许）
        store.upsert("sales_orders", "order_id", order);
        bus.publish("sales.order.updated", Maps.of("order_id", orderId, "total_amount", order.get("total_amount")));
        bus.dispatchAll();
        return order;
    }

    /**
     * 从销售订单创建客服工单（投诉/退款/质量等）。工单关联来源订单与客户。
     */
    public Map<String, Object> createTicket(Map<String, Object> body) {
        String orderId = body.get("order_id") == null ? "" : String.valueOf(body.get("order_id"));
        String customerId = body.get("customer_id") == null ? "" : String.valueOf(body.get("customer_id"));
        String title = body.get("title") == null ? "" : String.valueOf(body.get("title"));
        if (title.trim().isEmpty()) throw AppError.badRequest("工单标题不能为空");

        // 若指定订单，带出客户与类型校验
        String typeId = body.get("type_id") == null ? "" : String.valueOf(body.get("type_id"));
        String typeCode = "";
        if (!typeId.isEmpty() || body.get("type_code") != null) {
            String wanted = body.get("type_code") == null ? typeId : String.valueOf(body.get("type_code"));
            for (Map<String, Object> t : store.rows("ticket_types")) {
                if (wanted.equals(t.get("type_id")) || wanted.equals(t.get("code"))) {
                    typeId = String.valueOf(t.get("type_id"));
                    typeCode = String.valueOf(t.get("code"));
                    break;
                }
            }
        }
        if (!orderId.isEmpty()) {
            Map<String, Object> order = getOrder(orderId);
            if (customerId.isEmpty()) customerId = String.valueOf(order.get("customer_id"));
            // 退款类工单自动带出退款参考金额
            if ("refund".equals(typeCode) && body.get("amount") == null) {
                body = new LinkedHashMap<String, Object>(body);
                body.put("amount", order.get("total_amount"));
            }
        }
        Map<String, Object> ticket = Maps.of(
                "ticket_id", Ids.next("TK"), "customer_id", customerId, "title", title,
                "status", "待处理", "type_id", typeId, "type_code", typeCode,
                "order_id", orderId, "priority", body.getOrDefault("priority", "normal"),
                "amount", body.get("amount"), "description", body.get("description"),
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("tickets", ticket);
        bus.publish("service.ticket.created", Maps.of("ticket_id", ticket.get("ticket_id"),
                "order_id", orderId, "type_code", typeCode));
        bus.dispatchAll();
        return ticket;
    }

    // ===================== 库存模块 =====================

    public Map<String, Object> queryStock(String productId) {
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : store.rows("stock")) {
            if (productId == null || productId.equals(row.get("product_id"))) result.add(row);
        }
        if (result.isEmpty()) throw AppError.notFound("库存记录不存在");
        int onHand = 0, reserved = 0;
        for (Map<String, Object> r : result) {
            onHand += ((Number) r.get("on_hand")).intValue();
            reserved += ((Number) r.get("reserved")).intValue();
        }
        return Maps.of("rows", result, "total_on_hand", onHand, "total_reserved", reserved,
                "available", onHand - reserved);
    }

    /** 按分类汇总库存（生产资料/半成品/销售成品/报废）。 */
    public Map<String, Object> stockByCategory() {
        Map<String, Object> groups = Maps.of();
        for (Map<String, Object> row : store.rows("stock")) {
            String cat = String.valueOf(row.getOrDefault("category", "finished"));
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> list = (List<Map<String, Object>>) groups.get(cat);
            if (list == null) { list = new ArrayList<Map<String, Object>>(); groups.put(cat, list); }
            list.add(row);
        }
        return groups;
    }

    /** 采购单到货 → 先生成质检单（result=pending），不直接入库。 */
    public Map<String, Object> createInspection(Map<String, Object> body) {
        String purchaseId = String.valueOf(body.getOrDefault("purchase_id", ""));
        String productId = String.valueOf(body.getOrDefault("product_id", ""));
        if (productId.isEmpty()) throw AppError.badRequest("product_id 不能为空");
        int qty = body.get("qty") == null ? 0 : ((Number) body.get("qty")).intValue();
        if (!purchaseId.isEmpty()) {
            Map<String, Object> po = store.find("purchase_orders", "purchase_id", purchaseId);
            if (po != null && DocumentStatusRules.isPurchaseTerminal(str(po.get("status")))) {
                throw AppError.invalidState("采购单 " + purchaseId + " 已" + po.get("status")
                        + "，不能改回待质检");
            }
            for (Map<String, Object> ib : store.rows("inbound_orders")) {
                if (purchaseId.equals(str(ib.get("ref_id")))
                        && DocumentStatusRules.IN_DONE.equals(str(ib.get("status")))) {
                    throw AppError.invalidState("采购单 " + purchaseId + " 已有完成入库单，不能改回待质检");
                }
            }
        }
        Map<String, Object> insp = Maps.of("inspection_id", Ids.next("QC"), "purchase_id", purchaseId,
                "product_id", productId, "qty", qty, "passed_qty", 0,
                "result", "pending", "inspector", body.getOrDefault("inspector", ""),
                "remark", body.getOrDefault("remark", ""), "created_at", Ids.nowIso());
        store.insert("inspections", insp);
        if (!purchaseId.isEmpty()) {
            Map<String, Object> po = store.find("purchase_orders", "purchase_id", purchaseId);
            if (po != null) { po.put("status", "待质检"); store.flush(); }
        }
        bus.publish("quality.inspection.created", Maps.of("inspection_id", insp.get("inspection_id"),
                "purchase_id", purchaseId, "product_id", productId));
        bus.dispatchAll();
        return insp;
    }

    /** 质检单详情：包含关联入库单、采购单与库存快照。 */
    public Map<String, Object> inspection(String inspectionId) {
        Map<String, Object> insp = store.find("inspections", "inspection_id", inspectionId);
        if (insp == null) throw AppError.notFound("质检单不存在：" + inspectionId);
        List<Map<String, Object>> inbounds = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> in : store.rows("inbound_orders")) {
            if (inspectionId.equals(String.valueOf(in.get("inspection_id")))) inbounds.add(in);
        }
        Map<String, Object> purchase = null;
        Object poId = insp.get("purchase_id");
        if (poId != null && !String.valueOf(poId).isEmpty()) {
            purchase = store.find("purchase_orders", "purchase_id", String.valueOf(poId));
        }
        List<Map<String, Object>> stock = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> s : store.rows("stock")) {
            if (String.valueOf(insp.get("product_id")).equals(s.get("product_id"))) stock.add(s);
        }
        return Maps.of("inspection", insp, "inbounds", inbounds,
                "purchase", purchase == null ? Maps.of() : purchase, "stock", stock);
    }

    /** 质检判定：pass 时生成入库单并真实入库（入库单关联质检单）。 */
    public Map<String, Object> inspect(Map<String, Object> body) {
        String inspectionId = String.valueOf(body.getOrDefault("inspection_id", ""));
        Map<String, Object> insp = store.find("inspections", "inspection_id", inspectionId);
        if (insp == null) throw AppError.notFound("质检单不存在：" + inspectionId);
        // 幂等：已判定的质检单不允许重复判定，否则会重复生成入库单并重复加库存
        Object prev = insp.get("result");
        if (prev != null && !"pending".equals(String.valueOf(prev))) {
            throw AppError.invalidState("质检单已判定（" + prev + "），请勿重复判定：" + inspectionId);
        }
        String result = String.valueOf(body.getOrDefault("result", "pass"));
        DocumentStatusRules.assertInspectionResult(result);
        int passedQty = body.get("passed_qty") == null
                ? ((Number) insp.get("qty")).intValue() : ((Number) body.get("passed_qty")).intValue();
        // 注意：先完成入库再落判定状态。旧实现先 flush 判定，若入库失败会留下
        // “已判定通过但没有任何入库单/库存”的悬空质检单，且幂等保护会让其无法重试。
        Map<String, Object> inbound = null;
        Map<String, Object> inv = null;
        if ("pass".equals(result) && passedQty > 0) {
            // 入库单只建 pending；真实入库统一走 confirmInbound，order_id/biz_id 都写入库单 ID
            inbound = findInboundByInspection(inspectionId);
            if (inbound == null) {
                inbound = createInbound(Maps.of(
                        "inspection_id", inspectionId, "ref_type", "purchase",
                        "ref_id", insp.get("purchase_id"), "product_id", insp.get("product_id"),
                        "qty", passedQty, "warehouse", body.getOrDefault("warehouse", "上海仓"),
                        "category", body.getOrDefault("category", "material")));
            }
            Map<String, Object> confirmed = confirmInbound(str(inbound.get("inbound_id")), true);
            @SuppressWarnings("unchecked")
            Map<String, Object> posted = (Map<String, Object>) confirmed.get("inventory");
            inv = posted;
            @SuppressWarnings("unchecked")
            Map<String, Object> doneInbound = (Map<String, Object>) confirmed.get("inbound");
            inbound = doneInbound;
        }
        // 入库成功后才落判定，保证“判定通过”与“入库单已完成”同时成立。
        insp.put("result", result);
        insp.put("passed_qty", passedQty);
        if (body.get("inspector") != null) insp.put("inspector", body.get("inspector"));
        if (body.get("remark") != null) insp.put("remark", body.get("remark"));
        store.upsert("inspections", "inspection_id", insp);
        bus.publish("quality.inspection.completed", Maps.of("inspection_id", inspectionId,
                "result", result, "passed_qty", passedQty));
        bus.dispatchAll();
        return Maps.of("inspection", insp, "inbound", inbound, "inventory", inv);
    }

    /** 创建入库单（关联质检单），但不在此处改库存——由调用方决定何时入库。 */
    public Map<String, Object> createInbound(Map<String, Object> body) {
        Map<String, Object> inbound = Maps.of(
                "inbound_id", Ids.next("IN"),
                "inspection_id", body.getOrDefault("inspection_id", ""),
                "ref_type", body.getOrDefault("ref_type", ""),
                "ref_id", body.getOrDefault("ref_id", ""),
                "product_id", String.valueOf(body.getOrDefault("product_id", "")),
                "qty", body.get("qty") == null ? 0 : ((Number) body.get("qty")).intValue(),
                "warehouse", body.getOrDefault("warehouse", "上海仓"),
                "category", body.getOrDefault("category", "finished"),
                "status", DocumentStatusRules.IN_PENDING,
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("inbound_orders", inbound);
        return inbound;
    }

    /** 按质检单查入库单（质检→入库幂等键：inspection_id）。 */
    private Map<String, Object> findInboundByInspection(String inspectionId) {
        if (inspectionId == null || inspectionId.isEmpty()) return null;
        for (Map<String, Object> in : store.rows("inbound_orders")) {
            if (inspectionId.equals(str(in.get("inspection_id")))) return in;
        }
        return null;
    }

    /** 按采购单查可复用的待确认入库单；已 done 的历史入库单不会被复用，保证部分收货可多次过账。 */
    private Map<String, Object> findPendingInboundByPurchase(String purchaseId, int qty) {
        if (purchaseId == null || purchaseId.isEmpty()) return null;
        for (Map<String, Object> in : store.rows("inbound_orders")) {
            if (!"purchase".equals(str(in.get("ref_type"))) || !purchaseId.equals(str(in.get("ref_id")))) continue;
            if (!DocumentStatusRules.IN_PENDING.equals(str(in.get("status")))) continue;
            if (in.get("qty") instanceof Number && ((Number) in.get("qty")).intValue() == qty) return in;
        }
        return null;
    }

    /** 物流单：采购单/销售单关联物流（采购单可无物流，ref_id 可空）。 */
    public Map<String, Object> createLogistics(Map<String, Object> body) {
        String refType = String.valueOf(body.getOrDefault("ref_type", "sales"));
        String refId = String.valueOf(body.getOrDefault("ref_id", ""));
        Map<String, Object> log = Maps.of(
                "logistics_id", Ids.next("LG"), "ref_type", refType, "ref_id", refId,
                "carrier", body.getOrDefault("carrier", ""), "tracking_no", body.getOrDefault("tracking_no", ""),
                "origin", body.getOrDefault("origin", ""), "destination", body.getOrDefault("destination", ""),
                "status", body.getOrDefault("status", "pending"),
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("logistics", log);
        // 回写关联单据
        if ("sales".equals(refType) && !refId.isEmpty()) {
            Map<String, Object> o = store.find("sales_orders", "order_id", refId);
            if (o != null) { o.put("logistics_id", log.get("logistics_id")); store.flush(); }
        } else if ("purchase".equals(refType) && !refId.isEmpty()) {
            Map<String, Object> po = store.find("purchase_orders", "purchase_id", refId);
            if (po != null) { po.put("logistics_id", log.get("logistics_id")); store.flush(); }
        }
        recordFlywheel("logistics", String.valueOf(log.get("logistics_id")),
                Maps.of("ref_type", refType, "ref_id", refId, "date", LocalDate.now().toString()));
        bus.publish("logistics.created", Maps.of("logistics_id", log.get("logistics_id"),
                "ref_type", refType, "ref_id", refId));
        bus.dispatchAll();
        return log;
    }

    public Map<String, Object> updateLogisticsStatus(String logisticsId, String status) {
        Map<String, Object> log = store.find("logistics", "logistics_id", logisticsId);
        if (log == null) throw AppError.notFound("物流单不存在：" + logisticsId);
        String old = String.valueOf(log.getOrDefault("status", DocumentStatusRules.LOG_PENDING));
        String target = DocumentStatusRules.normalizeLogistics(status);
        if (target.isEmpty()) throw AppError.badRequest("物流状态不能为空");
        if (!old.equals(target)) DocumentStatusRules.assertLogisticsTransition(old, target);
        Map<String, Object> outbound = null;
        if (DocumentStatusRules.logisticsShipped(target)) {
            // 发货/交割必须有已确认出库单：自动建单并扣成品库存（幂等，不重复扣）
            String refType = str(log.getOrDefault("ref_type", ""));
            String refId = str(log.getOrDefault("ref_id", ""));
            if ("sales".equals(refType) && !refId.isEmpty() && !"null".equals(refId)) {
                outbound = ensureSalesOutbound(refId, logisticsId);
            }
        }
        log.put("status", target);
        log.put("updated_at", Ids.nowIso());
        store.upsert("logistics", "logistics_id", log);
        // 联动销售单状态（幂等重算：已出库优先看出库单，不再仅看物流文字）
        String refType = str(log.getOrDefault("ref_type", ""));
        String refId = str(log.getOrDefault("ref_id", ""));
        if ("sales".equals(refType) && !refId.isEmpty()) refreshOrderStatus(refId);
        bus.publish("logistics.status.changed", Maps.of("logistics_id", logisticsId,
                "status", target, "ref_type", refType, "ref_id", refId,
                "outbound_id", outbound == null ? "" : outbound.get("outbound_id")));
        bus.dispatchAll();
        return log;
    }

    /**
     * 销售单发货出库：按「订单 + 产品明细」幂等建出库单并确认扣成品库存。
     * 多明细订单逐项建单，避免只扣首个明细却释放全部预留；已有出库单只回写物流单号并补齐确认。
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> ensureSalesOutbound(String orderId, String logisticsId) {
        Map<String, Object> order = store.find("sales_orders", "order_id", orderId);
        if (order == null) throw AppError.notFound("销售单不存在：" + orderId);
        List<Map<String, Object>> lines = new ArrayList<Map<String, Object>>();
        if (order.get("items") instanceof List) {
            for (Map<String, Object> item : (List<Map<String, Object>>) order.get("items")) {
                String pid = str(item.get("product_id"));
                int qty = item.get("qty") instanceof Number ? ((Number) item.get("qty")).intValue() : 0;
                if (pid.isEmpty() || qty <= 0) continue;
                String wh = str(item.get("warehouse"));
                if (wh.isEmpty()) wh = "上海仓";
                lines.add(Maps.of("product_id", pid, "qty", qty, "warehouse", wh));
            }
        }
        if (lines.isEmpty()) {
            String pid = str(order.get("product_id"));
            int qty = order.get("qty") instanceof Number ? ((Number) order.get("qty")).intValue() : 0;
            if (pid.isEmpty() || qty <= 0) {
                throw AppError.invalidState("销售单 " + orderId + " 缺少有效产品明细，无法生成出库单");
            }
            lines.add(Maps.of("product_id", pid, "qty", qty, "warehouse", "上海仓"));
        }
        List<String> outboundIds = new ArrayList<String>();
        Map<String, Object> first = null;
        for (Map<String, Object> line : lines) {
            String pid = str(line.get("product_id"));
            int qty = ((Number) line.get("qty")).intValue();
            String wh = str(line.get("warehouse"));
            Map<String, Object> found = null;
            for (Map<String, Object> o : store.rows("outbound_orders")) {
                if ("sales_order".equals(str(o.get("source_type")))
                        && orderId.equals(str(o.get("sales_order_id")))
                        && pid.equals(str(o.get("product_id")))) {
                    found = o;
                    break;
                }
            }
            if (found != null) {
                if (!logisticsId.equals(str(found.get("logistics_id")))) {
                    found.put("logistics_id", logisticsId);
                    found.put("updated_at", Ids.nowIso());
                    store.upsert("outbound_orders", "outbound_id", found);
                }
                if (DocumentStatusRules.OUT_PENDING.equals(str(found.get("status")))) {
                    Map<String, Object> confirmed = confirmOutbound(str(found.get("outbound_id")), AuthContext.userName());
                    @SuppressWarnings("unchecked")
                    Map<String, Object> done = (Map<String, Object>) confirmed.get("outbound");
                    found = done;
                }
            } else {
                Map<String, Object> created = createOutbound(Maps.of(
                        "source_type", "sales_order", "source_id", orderId + ":" + pid,
                        "product_id", pid, "qty", qty, "warehouse", wh,
                        "sales_order_id", orderId, "logistics_id", logisticsId,
                        "remark", "物流单 " + logisticsId + " 发货自动出库"));
                @SuppressWarnings("unchecked")
                Map<String, Object> out = (Map<String, Object>) created.get("outbound");
                Map<String, Object> confirmed = confirmOutbound(str(out.get("outbound_id")), AuthContext.userName());
                @SuppressWarnings("unchecked")
                Map<String, Object> done = (Map<String, Object>) confirmed.get("outbound");
                found = done;
            }
            outboundIds.add(str(found.get("outbound_id")));
            if (first == null) first = found;
        }
        StringBuilder ids = new StringBuilder();
        for (String id : outboundIds) {
            if (ids.length() > 0) ids.append(',');
            ids.append(id);
        }
        return Maps.of("outbound_id", ids.toString(), "outbound_ids", outboundIds,
                "outbound", first, "outbound_count", outboundIds.size());
    }

    /**
     * 入库单扫码确认：pending → done。
     * 若入库单此前未真正入库存（历史数据 status=pending 但无库存事务），按 qty 补做入库。
     */
    public Map<String, Object> confirmInbound(String inboundId, boolean postStock) {
        Map<String, Object> in = store.find("inbound_orders", "inbound_id", inboundId);
        if (in == null) throw AppError.notFound("入库单不存在：" + inboundId);
        String old = str(in.getOrDefault("status", DocumentStatusRules.IN_PENDING));
        if (DocumentStatusRules.isInboundFinal(old)) {
            return Maps.of("inbound", in, "idempotent", true, "stock_posted", false);
        }
        DocumentStatusRules.assertInboundTransition(old, DocumentStatusRules.IN_DONE);
        if (!postStock) {
            // 禁止「done 但没库存」：未授权过账时保持 pending，等扫码/接口带 post_stock 再确认
            return Maps.of("inbound", in, "idempotent", false, "stock_posted", false,
                    "status", old, "message", "未指定 post_stock，入库单保持 pending，库存未过账");
        }
        int qty = in.get("qty") instanceof Number ? ((Number) in.get("qty")).intValue() : 0;
        Map<String, Object> inv = null;
        if (qty > 0) {
            inv = inventory("inbound", String.valueOf(in.get("product_id")),
                    String.valueOf(in.getOrDefault("warehouse", "上海仓")), qty,
                    inboundId, "inbound", inboundId);
        }
        in.put("status", DocumentStatusRules.IN_DONE);
        in.put("updated_at", Ids.nowIso());
        store.upsert("inbound_orders", "inbound_id", in);
        bus.publish("inbound.confirmed", Maps.of("inbound_id", inboundId,
                "product_id", in.get("product_id"), "qty", in.get("qty"), "post_stock", true));
        bus.dispatchAll();
        return Maps.of("inbound", in, "inventory", inv, "idempotent", false, "stock_posted", true);
    }

    /**
     * 物料领用单扫码完成：只允许 pending/shortage/issued → issued/done，终态不可再改。
     * 完成前必须存在出库单且已确认（pending 自动确认；历史无出库单的领用单补建已确认出库单，
     * 不再重复扣库存，因为老数据的库存已在排产时扣过）。
     */
    public Map<String, Object> completeMaterialIssue(String issueId, String targetStatus) {
        Map<String, Object> m = store.find("material_issues", "issue_id", issueId);
        if (m == null) throw AppError.notFound("物料领用单不存在：" + issueId);
        String status = targetStatus == null || targetStatus.trim().isEmpty()
                ? DocumentStatusRules.ISSUE_DONE : targetStatus.trim();
        String old = str(m.getOrDefault("status", DocumentStatusRules.ISSUE_ISSUED));
        // 幂等：已是目标终态且出库单已确认，直接返回成功
        if (old.equals(status) && DocumentStatusRules.ISSUE_DONE.equals(status)) {
            Map<String, Object> existingOut = findOutboundById(str(m.get("outbound_id")));
            if (existingOut == null || DocumentStatusRules.OUT_DONE.equals(str(existingOut.get("status")))) {
                return Maps.of("issue", m, "from_status", old, "status", status, "idempotent", true);
            }
        }
        DocumentStatusRules.assertIssueTransition(old, status);

        Map<String, Object> out = findOutboundById(str(m.get("outbound_id")));
        if (out == null) {
            // 历史数据补链：领用单无出库单，补建一张已确认出库单（不重复扣库存）
            Map<String, Object> created = createOutbound(Maps.of(
                    "source_type", "material_issue", "source_id", issueId,
                    "product_id", str(m.get("material_id")), "qty", m.get("qty"),
                    "warehouse", "上海仓", "operator", AuthContext.userName(),
                    "issue_id", issueId, "workorder_id", str(m.get("workorder_id")),
                    "remark", "历史领用单补建出库单（库存已在排产时扣减）"));
            @SuppressWarnings("unchecked")
            Map<String, Object> newOut = (Map<String, Object>) created.get("outbound");
            out = newOut;
            m.put("outbound_id", str(out.get("outbound_id")));
            m.put("outbound_no", str(out.get("outbound_no")));
        }
        String outStatus = str(out.getOrDefault("status", DocumentStatusRules.OUT_PENDING));
        if (DocumentStatusRules.OUT_DONE.equals(outStatus)) {
            // 出库单已确认，校验通过
        } else if (DocumentStatusRules.OUT_CANCELLED.equals(outStatus)) {
            throw AppError.invalidState("领用单 " + issueId + " 对应出库单已取消，不能确认领用");
        } else {
            // 自动确认出库单（生产领料库存已在排产时按出库单过账，不重复扣减）
            confirmOutbound(str(out.get("outbound_id")), AuthContext.userName());
        }
        m.put("status", status);
        m.put("operator", m.get("operator") == null || String.valueOf(m.get("operator")).isEmpty()
                ? AuthContext.userName() : m.get("operator"));
        m.put("updated_at", Ids.nowIso());
        store.upsert("material_issues", "issue_id", m);
        bus.publish("material_issue.completed", Maps.of("issue_id", issueId,
                "from", old, "status", status, "workorder_id", m.get("workorder_id"),
                "outbound_id", m.get("outbound_id")));
        bus.dispatchAll();
        return Maps.of("issue", m, "from_status", old, "status", status, "idempotent", false);
    }

    /** 库存操作：query / alert / reserve / release / inbound / deduct（兼容旧签名）。 */
    public Map<String, Object> inventory(String action, String productId, String warehouse, int qty, String orderId) {
        return inventory(action, productId, warehouse, qty, orderId, null, null);
    }

    /**
     * 库存操作（带业务源头）：每笔流水都记录 biz_type/biz_id，保证库存变动可追溯到具体单据。
     * orderId 优先写上游单据 ID（出库单 / 入库单）。
     */
    public Map<String, Object> inventory(String action, String productId, String warehouse, int qty,
                                         String orderId, String bizType, String bizId) {
        // 安全库存告警是全局查询，不依赖某个 product_id，必须在单品库存校验之前处理
        if ("alert".equals(action)) {
            List<Map<String, Object>> alerts = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> row : store.rows("stock")) {
                Object oh = row.get("on_hand"), sf = row.get("safety");
                int onHand = oh instanceof Number ? ((Number) oh).intValue() : 0;
                int safety = sf instanceof Number ? ((Number) sf).intValue() : 0;
                if (onHand < safety) alerts.add(Maps.of("product_id", row.get("product_id"),
                        "on_hand", onHand, "safety", safety, "suggest_replenish", safety * 3 - onHand));
            }
            return Maps.of("alerts", alerts, "count", alerts.size());
        }
        if (qty <= 0) throw AppError.badRequest("库存变动数量必须大于 0");
        List<Map<String, Object>> candidates = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> row : store.rows("stock")) {
            if (productId.equals(row.get("product_id")) && (warehouse == null || warehouse.equals(row.get("warehouse")))) {
                candidates.add(row);
            }
        }
        // 自动建档场景（业界标准：首次入库/领料即建账）：
        // - deduct_force：生产领料，库存没建档时自动建生产资料库存，缺口按负库存记录；
        // - inbound：成品完工入库 / 采购入库 / 质检入库，首次入库本就没有库存行，必须自动建档。
        // 其他动作（reserve/release/deduct）库存不存在仍是异常，避免掩盖上游数据问题。
        boolean autoCreate = "deduct_force".equals(action) || "inbound".equals(action);
        if (candidates.isEmpty() && !autoCreate) {
            throw AppError.notFound("产品库存不存在：" + productId);
        }
        Map<String, Object> target;
        boolean newlyCreated = false;
        if (candidates.isEmpty()) {
            // 分类取自产品主数据：成品/半成品用 finished，生产资料用 material。
            String category = inferStockCategory(productId);
            target = Maps.of("product_id", productId, "warehouse", warehouse == null ? "上海仓" : warehouse,
                    "category", category, "on_hand", 0, "reserved", 0, "safety", 0,
                    "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
            store.insert("stock", target);
            candidates.add(target);
            newlyCreated = true;
        }

        Map<String, Object> row = candidates.get(0);
        int before = ((Number) row.get("on_hand")).intValue();
        int reserved = ((Number) row.get("reserved")).intValue();
        int after = before;
        int shortage = 0;

        if ("reserve".equals(action)) {
            if (before - reserved < qty) throw AppError.invalidState("可用库存不足，可用=" + (before - reserved) + "，需要=" + qty);
            row.put("reserved", reserved + qty);
            after = before;
        } else if ("release".equals(action)) {
            row.put("reserved", Math.max(0, reserved - qty));
        } else if ("deduct".equals(action)) {
            if (before < qty) throw AppError.invalidState("库存不足，现有=" + before + "，需要=" + qty);
            row.put("on_hand", before - qty);
            if (reserved >= qty) row.put("reserved", reserved - qty);
            after = before - qty;
        } else if ("deduct_force".equals(action)) {
            // 生产领料：库存不足仍继续，缺口记入流水和返回结果，由采购/补料流程兜底
            shortage = Math.max(0, qty - before);
            row.put("on_hand", before - qty);
            row.put("reserved", Math.max(0, reserved - qty));
            after = before - qty;
        } else if ("inbound".equals(action)) {
            row.put("on_hand", before + qty);
            after = before + qty;
        } else {
            throw AppError.badRequest("未知库存操作：" + action);
        }

        String idem = str(bizType) + "|" + str(bizId) + "|" + action + "|" + productId + "|" + qty
                + "|" + str(row.get("warehouse")) + "|" + str(orderId);
        for (Map<String, Object> old : store.rows("stock_movements")) {
            if (idem.equals(str(old.get("idempotency_key")))) {
                return Maps.of("product_id", productId, "action", action, "before", old.get("before"),
                        "after", old.get("after"), "reserved", old.get("reserved_after"),
                        "shortage", old.get("shortage"), "movement", old, "idempotent", true);
            }
        }
        Map<String, Object> movement = Maps.of("movement_id", Ids.next("MV"), "product_id", productId,
                "warehouse", row.get("warehouse"), "action", action, "qty", qty,
                "before", before, "after", after, "reserved_after", row.get("reserved"),
                "order_id", orderId == null ? "" : orderId,
                "biz_type", bizType == null ? "" : bizType,
                "biz_id", bizId == null ? (orderId == null ? "" : orderId) : bizId,
                "idempotency_key", idem, "shortage", shortage, "at", Ids.nowIso());
        store.insert("stock_movements", movement);
        store.flush();
        // 自动建档的行不在 MysqlStore.tracked 中（insert 不纳入追踪），
        // 其 on_hand/reserved 修改不会随 flush() 落库，必须显式 upsert 写回。
        if (newlyCreated) store.upsert("stock", "product_id", row);
        return Maps.of("product_id", productId, "action", action, "before", before, "after", after,
                "reserved", row.get("reserved"), "shortage", shortage, "movement", movement);
    }

    /** 库存自动建档时推断分类：成品/半成品→finished，生产资料→material，未知默认 material。 */
    private String inferStockCategory(String productId) {
        Map<String, Object> product = store.find("products", "product_id", productId);
        if (product == null) return "material";
        String c = str(product.get("category"));
        if (c.isEmpty()) return "material";
        if (c.contains("成品") || c.contains("半成品") || "finished".equals(c) || "semi_finished".equals(c)) {
            return "finished";
        }
        if (c.contains("生产") || "material".equals(c) || "raw".equals(c)) return "material";
        return "material";
    }

    // ===================== 出库单（生产领料 / 销售发货统一过账源头） =====================

    public List<Map<String, Object>> listOutbounds() {
        return new ArrayList<Map<String, Object>>(store.rows("outbound_orders"));
    }

    public Map<String, Object> outbound(String outboundId) {
        Map<String, Object> o = store.find("outbound_orders", "outbound_id", outboundId);
        if (o == null) throw AppError.notFound("出库单不存在：" + outboundId);
        return o;
    }

    /** 按来源单据查出库单（幂等键：source_type + source_id）。 */
    private Map<String, Object> findOutboundBySource(String sourceType, String sourceId) {
        if (sourceType == null || sourceId == null || sourceId.isEmpty()) return null;
        for (Map<String, Object> o : store.rows("outbound_orders")) {
            if (sourceType.equals(String.valueOf(o.getOrDefault("source_type", "")))
                    && sourceId.equals(String.valueOf(o.getOrDefault("source_id", "")))) return o;
        }
        return null;
    }

    private Map<String, Object> findOutboundById(String outboundId) {
        if (outboundId == null || outboundId.trim().isEmpty()) return null;
        return store.find("outbound_orders", "outbound_id", outboundId);
    }

    /** 创建出库单：同一来源单据只创建一次；新建状态 pending，确认时才过账库存。 */
    public Map<String, Object> createOutbound(Map<String, Object> body) {
        String sourceType = str(body.getOrDefault("source_type", "manual"));
        String sourceId = str(body.getOrDefault("source_id", ""));
        Map<String, Object> existing = findOutboundBySource(sourceType, sourceId);
        if (existing != null) return Maps.of("outbound", existing, "idempotent", true);
        String productId = str(body.getOrDefault("product_id", ""));
        if (productId.isEmpty()) throw AppError.badRequest("出库单 product_id 不能为空");
        int qty = body.get("qty") == null ? 0 : ((Number) body.get("qty")).intValue();
        if (qty <= 0) throw AppError.badRequest("出库数量必须大于 0");
        String outboundId = Ids.next("OB");
        String no = "OB" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                + "-" + outboundId.substring(outboundId.length() - 6);
        Map<String, Object> out = Maps.of(
                "outbound_id", outboundId, "outbound_no", no,
                "source_type", sourceType, "source_id", sourceId,
                "product_id", productId, "qty", qty,
                "warehouse", str(body.getOrDefault("warehouse", "上海仓")),
                "status", DocumentStatusRules.OUT_PENDING,
                "operator", str(body.getOrDefault("operator", "")),
                "issue_id", str(body.getOrDefault("issue_id", "")),
                "sales_order_id", str(body.getOrDefault("sales_order_id", "")),
                "logistics_id", str(body.getOrDefault("logistics_id", "")),
                "workorder_id", str(body.getOrDefault("workorder_id", "")),
                "remark", str(body.getOrDefault("remark", "")),
                "extra", body.getOrDefault("extra", Maps.of()),
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("outbound_orders", out);
        bus.publish("outbound.created", Maps.of("outbound_id", outboundId, "source_type", sourceType,
                "source_id", sourceId, "product_id", productId, "qty", qty));
        return Maps.of("outbound", out, "idempotent", false);
    }

    /**
     * 确认出库单：pending → done，幂等；终态不可重复确认。
     * 生产领料在排产时已按出库单号扣过料（不重复扣）；销售发货在此刻真实扣减成品库存。
     */
    public Map<String, Object> confirmOutbound(String outboundId, String operator) {
        Map<String, Object> out = findOutboundById(outboundId);
        if (out == null) throw AppError.notFound("出库单不存在：" + outboundId);
        String old = str(out.getOrDefault("status", DocumentStatusRules.OUT_PENDING));
        if (DocumentStatusRules.OUT_DONE.equals(old)) {
            return Maps.of("outbound", out, "idempotent", true, "stock_posted", false);
        }
        DocumentStatusRules.assertOutboundTransition(old, DocumentStatusRules.OUT_DONE);
        String sourceType = str(out.get("source_type"));
        String productId = str(out.get("product_id"));
        int qty = out.get("qty") instanceof Number ? ((Number) out.get("qty")).intValue() : 0;
        Map<String, Object> inv = null;
        boolean stockPosted = false;
        if ("sales_order".equals(sourceType)) {
            String orderId = str(out.get("sales_order_id"));
            String warehouse = str(out.getOrDefault("warehouse", "上海仓"));
            releaseSalesReservationOnce(out, orderId, productId, qty);
            if (qty <= 0) throw AppError.invalidState("出库单 " + outboundId + " 数量非法，无法扣减成品库存");
            int available = availableStockOf(productId, warehouse);
            if (available < qty) {
                throw AppError.invalidState("成品库存不足，无法确认销售出库单 " + outboundId
                        + "（可用=" + available + "，需要=" + qty + "）");
            }
            inv = inventory("deduct", productId, warehouse, qty, outboundId, "outbound", outboundId);
            stockPosted = true;
        }
        // 生产领料：库存已在 scheduleWorkOrder 时按本出库单号扣减，此处只做状态过账
        out.put("status", DocumentStatusRules.OUT_DONE);
        out.put("operator", operator == null || operator.trim().isEmpty() ? AuthContext.userName() : operator);
        out.put("updated_at", Ids.nowIso());
        store.upsert("outbound_orders", "outbound_id", out);
        bus.publish("outbound.confirmed", Maps.of("outbound_id", outboundId, "source_type", sourceType,
                "source_id", out.get("source_id"), "product_id", productId, "qty", qty,
                "stock_posted", stockPosted));
        return Maps.of("outbound", out, "idempotent", false, "stock_posted", stockPosted, "inventory", inv);
    }

    /** 取消出库单：仅 pending 可取消；已确认/已取消为终态。 */
    public Map<String, Object> cancelOutbound(String outboundId, String operator, String reason) {
        Map<String, Object> out = findOutboundById(outboundId);
        if (out == null) throw AppError.notFound("出库单不存在：" + outboundId);
        String old = str(out.getOrDefault("status", DocumentStatusRules.OUT_PENDING));
        if (DocumentStatusRules.OUT_CANCELLED.equals(old)) {
            return Maps.of("outbound", out, "idempotent", true);
        }
        DocumentStatusRules.assertOutboundTransition(old, DocumentStatusRules.OUT_CANCELLED);
        out.put("status", DocumentStatusRules.OUT_CANCELLED);
        out.put("operator", operator == null || operator.trim().isEmpty() ? AuthContext.userName() : operator);
        out.put("remark", str(out.get("remark")) + (reason == null ? "" : " / 取消原因：" + reason));
        out.put("updated_at", Ids.nowIso());
        store.upsert("outbound_orders", "outbound_id", out);
        bus.publish("outbound.cancelled", Maps.of("outbound_id", outboundId, "reason", reason));
        return Maps.of("outbound", out, "idempotent", false);
    }

    /** 可用库存（指定仓库为空时按所有仓库汇总），用于出库前校验。 */
    private int availableStockOf(String productId, String warehouse) {
        int available = 0;
        for (Map<String, Object> row : store.rows("stock")) {
            if (!productId.equals(String.valueOf(row.get("product_id")))) continue;
            if (warehouse != null && !warehouse.isEmpty() && !warehouse.equals(String.valueOf(row.get("warehouse")))) continue;
            int onHand = row.get("on_hand") instanceof Number ? ((Number) row.get("on_hand")).intValue() : 0;
            int reserved = row.get("reserved") instanceof Number ? ((Number) row.get("reserved")).intValue() : 0;
            available += Math.max(0, onHand - reserved);
        }
        return available;
    }

    /**
     * 发货时只释放当前出库单对应产品/仓库的预留，未发货明细仍保留预留。
     * 用出库单 reservation_released 做幂等标记，避免重复发货重复释放。
     */
    private void releaseSalesReservationOnce(Map<String, Object> out, String orderId, String productId, int qty) {
        Object flag = out.get("reservation_released");
        if (Boolean.TRUE.equals(flag) || "true".equalsIgnoreCase(str(flag))) return;
        String outboundId = str(out.get("outbound_id"));
        String warehouse = str(out.get("warehouse"));
        if (warehouse.isEmpty()) warehouse = "上海仓";
        Map<String, Object> order = store.find("sales_orders", "order_id", orderId);
        boolean released = false;
        if (order != null && order.get("items") instanceof List) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) order.get("items");
            for (Map<String, Object> item : items) {
                String pid = str(item.get("product_id"));
                if (!pid.equals(productId)) continue;
                int lineQty = item.get("qty") instanceof Number ? ((Number) item.get("qty")).intValue() : 0;
                if (lineQty <= 0) continue;
                String wh = str(item.get("warehouse"));
                if (wh.isEmpty()) wh = warehouse;
                int releaseQty = Math.min(lineQty, qty);
                if (releaseQty <= 0 || !hasAnyStock(pid)) continue;
                inventory("release", pid, wh, releaseQty, outboundId, "outbound", outboundId);
                released = true;
                break;
            }
        }
        if (!released && qty > 0 && hasAnyStock(productId)) {
            inventory("release", productId, warehouse, qty, outboundId, "outbound", outboundId);
        }
        out.put("reservation_released", Boolean.TRUE);
    }

    private boolean hasAnyStock(String productId) {
        for (Map<String, Object> row : store.rows("stock")) {
            if (productId.equals(str(row.get("product_id")))) return true;
        }
        return false;
    }

    // ===================== 生产模块 =====================

    public Map<String, Object> createWorkOrder(String orderId, String productId, int qty) {
        return createWorkOrder(orderId, productId, qty, null);
    }

    /** 创建生产工单：自动选择产品关联的主产线，按 BOM 检查缺料。 */
    public Map<String, Object> createWorkOrder(String orderId, String productId, int qty, String pipelineId) {
        String woId = Ids.next("WO");
        String lineId = pipelineId == null || pipelineId.isEmpty() ? primaryPipelineOf(productId) : pipelineId;
        // 产线必须真实存在，且必须支持该产品；不允许静默落到幽灵产线或任意 active 产线
        if (lineId.isEmpty() || "null".equals(lineId)) {
            throw AppError.badRequest("产品 " + productId + " 未维护产线关联，请先在产品主数据配置产线");
        }
        if (store.find("pipelines", "pipeline_id", lineId) == null) {
            throw AppError.notFound("流水线不存在：" + lineId);
        }
        if (!pipelineSupportsProduct(lineId, productId)) {
            throw pipelineProductError(lineId, productId, productNameOf(productId));
        }
        Map<String, Object> wo = Maps.of("workorder_id", woId, "order_id", orderId == null ? "" : orderId,
                "product_id", productId, "qty", qty, "status", "待生产", "pipeline_id", lineId,
                "created_at", Ids.nowIso());
        store.insert("work_orders", wo);

        // 按产品 BOM 展开缺料检查（生产资料类库存）
        Map<String, Integer> shortage = new LinkedHashMap<String, Integer>();
        for (Map<String, Object> b : bomOf(productId)) {
            String materialId = String.valueOf(b.get("material_id"));
            int per = b.get("qty_per_unit") == null ? 1 : ((Number) b.get("qty_per_unit")).intValue();
            int need = per * qty;
            Map<String, Object> s = store.find("stock", "product_id", materialId);
            int avail = s == null ? 0 : ((Number) s.get("on_hand")).intValue();
            if (avail < need) shortage.put(materialId, need - avail);
        }
        if (!shortage.isEmpty()) {
            bus.publish("production.material_shortage", Maps.of("workorder_id", woId, "materials", shortage));
        }
        bus.publish("production.workorder.created", Maps.of("workorder_id", woId,
                "product_id", productId, "qty", qty, "pipeline_id", lineId));
        bus.dispatchAll();
        return wo;
    }

    /** 取产品主产线；无关联时回退 PL001。 */
    private String primaryPipelineOf(String productId) {
        String primary = null;
        for (Map<String, Object> pp : store.rows("product_pipelines")) {
            if (!productId.equals(pp.get("product_id"))) continue;
            if (pp.get("is_primary") instanceof Number && ((Number) pp.get("is_primary")).intValue() == 1) {
                return String.valueOf(pp.get("pipeline_id"));
            }
            if (primary == null) primary = String.valueOf(pp.get("pipeline_id"));
        }
        if (primary != null) return primary;
        // 兼容未在关联表登记的老产品
        for (Map<String, Object> p : store.rows("pipelines")) {
            if ("active".equals(p.get("status"))) return String.valueOf(p.get("pipeline_id"));
        }
        return "PL001";
    }

    /** 产品 BOM：优先读 product_bom 表，回退到产品 extra.bom。 */
    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> bomOf(String productId) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> b : store.rows("product_bom")) {
            if (productId.equals(b.get("product_id"))) out.add(b);
        }
        if (!out.isEmpty()) return out;
        Map<String, Object> product = store.find("products", "product_id", productId);
        if (product != null && product.get("bom") instanceof List) {
            out.addAll((List<Map<String, Object>>) product.get("bom"));
        }
        return out;
    }

    public Map<String, Object> completeWorkOrder(String woId) {
        Map<String, Object> wo = store.find("work_orders", "workorder_id", woId);
        if (wo == null) throw AppError.notFound("工单不存在：" + woId);
        if ("已完工".equals(wo.get("status"))) throw AppError.invalidState("工单已完工");
        // 注意：状态必须在所有可能抛异常的操作（扣料/入库/flywheel）完成后再更新。
        // 之前在方法开头就 put 状态，会被扣料环节 inventory() 内部的 flush() 提前落库，
        // 导致入库失败时状态已变成"已完工"但库存没增加的数据不一致。
        int qty = ((Number) wo.get("qty")).intValue();
        String productId = String.valueOf(wo.get("product_id"));

        // 1) 按 BOM 扣减生产资料库存；缺料不再抛异常，缺口记录后继续完工。
        // 若已经过排产生成领用单并扣料，则不再重复扣减（避免双扣）。
        List<Map<String, Object>> deducted = new ArrayList<Map<String, Object>>();
        boolean alreadyIssued = false;
        for (Map<String, Object> mi : store.rows("material_issues")) {
            if (woId.equals(String.valueOf(mi.get("workorder_id")))) { alreadyIssued = true; break; }
        }
        if (!alreadyIssued) {
            for (Map<String, Object> b : bomOf(productId)) {
                String materialId = String.valueOf(b.get("material_id"));
                int per = b.get("qty_per_unit") == null ? 1 : ((Number) b.get("qty_per_unit")).intValue();
                int need = per * qty;
                deducted.add(inventory("deduct_force", materialId, null, need, woId));
            }
        }

        // 2) 成品完工入库：先建入库单，再入库存（category=finished）
        // 幂等：若上次完工在入库环节失败、已残留该工单的入库单，则复用而非重复创建。
        Map<String, Object> inbound = null;
        for (Map<String, Object> ib : store.rows("inbound_orders")) {
            if ("production".equals(ib.get("ref_type")) && woId.equals(ib.get("ref_id"))) {
                inbound = ib; break;
            }
        }
        if (inbound == null) {
            inbound = createInbound(Maps.of(
                    "ref_type", "production", "ref_id", woId, "product_id", productId,
                    "qty", qty, "warehouse", "上海仓", "category", "finished"));
        }
        Map<String, Object> inv = null;
        if (DocumentStatusRules.IN_DONE.equals(str(inbound.get("status")))) {
            // 幂等：历史残留的已完成入库单不再重复加库存
        } else if (qty > 0) {
            // 完工入库走入库单确认，库存流水 order_id/biz_id 均写入库单 ID
            Map<String, Object> confirmed = confirmInbound(str(inbound.get("inbound_id")), true);
            @SuppressWarnings("unchecked")
            Map<String, Object> posted = (Map<String, Object>) confirmed.get("inventory");
            inv = posted;
            @SuppressWarnings("unchecked")
            Map<String, Object> doneInbound = (Map<String, Object>) confirmed.get("inbound");
            inbound = doneInbound;
        }

        recordFlywheel("production", woId, Maps.of("product_id", productId, "qty", qty,
                "pipeline_id", wo.get("pipeline_id"), "date", LocalDate.now().toString(),
                "materials_deducted", deducted.size()));

        // 3) 所有可能失败的操作都成功后，才更新工单状态为已完工并落库。
        wo.put("status", "已完工");
        wo.put("completed_at", Ids.nowIso());
        store.flush();

        // 联动销售单状态（幂等重算）：全部工单完工且成品入库后推进到"已入库"
        String linkedOrder = String.valueOf(wo.getOrDefault("order_id", ""));
        if (!linkedOrder.isEmpty() && !"null".equals(linkedOrder)) refreshOrderStatus(linkedOrder);
        bus.publish("production.workorder.completed", Maps.of("workorder_id", woId,
                "product_id", productId, "qty", qty,
                "inventory_after", inv == null ? "" : inv.get("after"),
                "inbound_id", inbound.get("inbound_id"), "order_id", linkedOrder));
        bus.dispatchAll();
        return Maps.of("workorder", wo, "inventory", inv, "inbound", inbound, "materials_deducted", deducted);
    }

    public List<Map<String, Object>> listWorkOrders() {
        return new ArrayList<Map<String, Object>>(store.rows("work_orders"));
    }

    /**
     * 编辑生产工单（v4.5）：支持修改流水线（仅限支持该产品且在产线库存在的产线）、数量。
     * 约束：已完工工单不可编辑；数量必须为大于 1 的正整数；流水线必须能生产该产品。
     */
    public Map<String, Object> updateWorkOrder(String workorderId, Map<String, Object> body) {
        Map<String, Object> wo = store.find("work_orders", "workorder_id", workorderId);
        if (wo == null) throw AppError.notFound("工单不存在：" + workorderId);
        String st = String.valueOf(wo.getOrDefault("status", ""));
        if ("已完工".equals(st)) throw AppError.invalidState("工单已完工，不可编辑：" + workorderId);

        String productId = String.valueOf(wo.getOrDefault("product_id", ""));
        boolean changed = false;
        if (body.containsKey("pipeline_id")) {
            String lineId = String.valueOf(body.get("pipeline_id"));
            if (lineId.trim().isEmpty() || "null".equals(lineId)) {
                throw AppError.badRequest("必须选择流水线");
            }
            if (store.find("pipelines", "pipeline_id", lineId) == null) {
                throw AppError.badRequest("流水线不存在：" + lineId);
            }
            // 校验该产线支持生产该产品（统一走 product_pipelines 兼容性规则）
            if (!pipelineSupportsProduct(lineId, productId)) {
                throw pipelineProductError(lineId, productId, productNameOf(productId));
            }
            if (!lineId.equals(String.valueOf(wo.getOrDefault("pipeline_id", "")))) {
                wo.put("pipeline_id", lineId);
                changed = true;
            }
        }
        if (body.containsKey("qty")) {
            if (!(body.get("qty") instanceof Number)) throw AppError.badRequest("数量必须为数字");
            int qty = ((Number) body.get("qty")).intValue();
            if (qty <= 1) throw AppError.badRequest("生产数量必须为大于 1 的正整数");
            if (qty != ((Number) wo.getOrDefault("qty", 0)).intValue()) {
                wo.put("qty", qty);
                changed = true;
            }
        }
        if (changed) {
            wo.put("updated_at", Ids.nowIso());
            store.upsert("work_orders", "workorder_id", wo);
            bus.publish("production.workorder.updated", Maps.of("workorder_id", workorderId,
                    "pipeline_id", wo.get("pipeline_id"), "qty", wo.get("qty")));
            bus.dispatchAll();
        }
        return wo;
    }

    /**
     * 排产预览：按 BOM 生成可修改的领料清单（含可用库存/缺口），不写库、不扣库存。
     * 前端排产弹窗拿到后可修改数量，再调用 scheduleWorkOrder 生成领用单。
     */
    public Map<String, Object> schedulePreview(String workorderId) {
        Map<String, Object> wo = store.find("work_orders", "workorder_id", workorderId);
        if (wo == null) throw AppError.notFound("工单不存在：" + workorderId);
        String productId = String.valueOf(wo.get("product_id"));
        int qty = ((Number) wo.get("qty")).intValue();
        List<Map<String, Object>> lines = new ArrayList<Map<String, Object>>();
        int shortageKinds = 0;
        for (Map<String, Object> b : bomOf(productId)) {
            String materialId = String.valueOf(b.get("material_id"));
            int per = b.get("qty_per_unit") == null ? 1 : ((Number) b.get("qty_per_unit")).intValue();
            int need = per * qty;
            Map<String, Object> s = store.find("stock", "product_id", materialId);
            int available = s == null ? 0 : ((Number) s.get("on_hand")).intValue();
            if (available < need) shortageKinds++;
            lines.add(Maps.of("material_id", materialId, "need_qty", need, "qty", need,
                    "available", available, "shortage", Math.max(0, need - available),
                    "warehouse", s == null ? "上海仓" : s.get("warehouse")));
        }
        // 排产计划信息：产线（只读展示）+ 起止日期（可在此修改，提交后回写工单）
        String pipelineId = str(wo.get("pipeline_id"));
        String pipelineName = pipelineId.isEmpty() ? "" : pipelineNameOf(pipelineId);
        String plannedStart = wo.get("planned_start") == null ? "" : String.valueOf(wo.get("planned_start"));
        String plannedEnd = wo.get("planned_end") == null ? "" : String.valueOf(wo.get("planned_end"));
        if (plannedStart.isEmpty()) plannedStart = LocalDate.now().toString();

        // 产线-产品兼容性：预览即返回可支持的产线清单，前端可提前拦截不支持的工单
        List<Map<String, Object>> supportedPipelines = new ArrayList<Map<String, Object>>();
        int currentDaily = 0;
        for (Map<String, Object> pp : pipelinesOfProduct(productId)) {
            String lineId = str(pp.get("pipeline_id"));
            int daily = pp.get("daily_capacity") == null ? 0 : ((Number) pp.get("daily_capacity")).intValue();
            supportedPipelines.add(Maps.of("pipeline_id", lineId,
                    "pipeline_name", lineId.isEmpty() ? "" : pipelineNameOf(lineId),
                    "daily_capacity", daily));
            if (lineId.equals(pipelineId)) currentDaily = daily;
        }
        boolean pipelineSupported = pipelineSupportsProduct(pipelineId, productId);

        if (plannedEnd.isEmpty()) {
            // 默认结束日期 = 开始日期 + 按该产线日产量的预估天数（至少 1 天）
            int daily = currentDaily > 0 ? currentDaily : 100;
            plannedEnd = LocalDate.parse(plannedStart).plusDays(Math.max(1, (qty + daily - 1) / daily)).toString();
        }
        String compatibilityHint = pipelineId.isEmpty()
                ? "工单未指定产线，请先选择支持该产品（" + productId + "）的流水线"
                : (pipelineSupported
                    ? "产线与产品兼容校验通过；可修改领料数量、开始/结束日期，确认后生成领用单并同步扣减库存"
                    : "流水线 " + pipelineName + "（" + pipelineId + "）不支持产品 " + productNameOf(productId)
                        + "（" + productId + "），请先在产品主数据维护产线-产品关联，否则无法排产");
        return Maps.of("workorder", wo, "product_id", productId, "product_name", productNameOf(productId),
                "qty", qty, "pipeline_id", pipelineId, "pipeline_name", pipelineName,
                "pipeline_supported", pipelineSupported,
                "supported_pipelines", supportedPipelines,
                "planned_start", plannedStart, "planned_end", plannedEnd,
                "materials", lines, "shortage_kinds", shortageKinds,
                "hint", compatibilityHint);
    }

    /** 产线 ID → 名称（找不到时回退 ID）。 */
    private String pipelineNameOf(String pipelineId) {
        Map<String, Object> line = store.find("pipelines", "pipeline_id", pipelineId);
        if (line == null) return pipelineId;
        Object nm = line.get("name");
        return nm == null || String.valueOf(nm).isEmpty() ? pipelineId : String.valueOf(nm);
    }

    /** 解析小时级时间：支持 yyyy-MM-ddTHH:mm / yyyy-MM-dd HH:mm / yyyy-MM-dd。 */
    private LocalDateTime parseHourTime(String value) {
        if (value == null) return null;
        String text = value.trim();
        if (text.isEmpty() || "null".equals(text)) return null;
        text = text.replace(' ', 'T');
        try {
            if (text.length() == 16) {
                return LocalDateTime.parse(text, DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
            }
            if (text.length() == 10) {
                return LocalDate.parse(text).atStartOfDay();
            }
            return LocalDateTime.parse(text);
        } catch (Exception e) {
            return null;
        }
    }

    /** 格式化小时级排产时间，统一为 yyyy-MM-ddTHH:mm。 */
    private String formatHourTime(LocalDate date, double hour) {
        return date.atStartOfDay().plusHours((long) Math.max(0, Math.round(hour)))
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm"));
    }

    /**
     * 确认排产：按前端可修改的领料清单生成物料领用单，并同步扣减库存。
     * 缺料时使用 deduct_force（允许负库存 + 记录 shortage），不阻塞生产。
     */
    public Map<String, Object> scheduleWorkOrder(String workorderId, List<Map<String, Object>> materials) {
        return scheduleWorkOrder(workorderId, materials, Maps.of());
    }

    /** 确认排产（含用户可修改的产线/起止日期），日期与产线回写工单。 */
    public Map<String, Object> scheduleWorkOrder(String workorderId, List<Map<String, Object>> materials,
                                                 Map<String, Object> schedule) {
        Map<String, Object> wo = store.find("work_orders", "workorder_id", workorderId);
        if (wo == null) throw AppError.notFound("工单不存在：" + workorderId);
        if (DocumentStatusRules.isWorkOrderFinal(str(wo.get("status")))) {
            throw AppError.invalidState("工单已完工，不可排产：" + workorderId);
        }

        // 产线-产品兼容性前置校验：必须在回滚旧领料/扣减库存之前完成，避免无效投产污染库存
        String productId = str(wo.get("product_id"));
        String targetPipeline = schedule != null && schedule.containsKey("pipeline_id")
                ? str(schedule.get("pipeline_id")).trim() : str(wo.get("pipeline_id")).trim();
        if (targetPipeline.isEmpty() || "null".equals(targetPipeline)) {
            throw AppError.badRequest("工单 " + workorderId + " 尚未指定流水线，请先选择支持产品 " + productId + " 的流水线");
        }
        if (store.find("pipelines", "pipeline_id", targetPipeline) == null) {
            throw AppError.badRequest("流水线不存在：" + targetPipeline);
        }
        if (!pipelineSupportsProduct(targetPipeline, productId)) {
            throw pipelineProductError(targetPipeline, productId, productNameOf(productId));
        }

        // 重排时先按旧领用单反向回补库存，并取消旧出库单，再清理旧单，避免同一工单重复扣料
        for (Map<String, Object> old : new ArrayList<Map<String, Object>>(store.rows("material_issues"))) {
            if (workorderId.equals(String.valueOf(old.get("workorder_id")))) {
                String oldOutboundId = str(old.get("outbound_id"));
                Object mid = old.get("material_id"), mq = old.get("qty");
                if (mid != null && mq instanceof Number && ((Number) mq).intValue() > 0) {
                    String rollbackWarehouse = str(old.get("warehouse"));
                    if (rollbackWarehouse.isEmpty() && !oldOutboundId.isEmpty()) {
                        Map<String, Object> rollbackOutbound = findOutboundById(oldOutboundId);
                        if (rollbackOutbound != null) rollbackWarehouse = str(rollbackOutbound.get("warehouse"));
                    }
                    if (rollbackWarehouse.isEmpty()) rollbackWarehouse = "上海仓";
                    inventory("inbound", String.valueOf(mid), rollbackWarehouse,
                            ((Number) mq).intValue(), oldOutboundId.isEmpty()
                                    ? workorderId + "-reschedule-rollback" : oldOutboundId,
                            "outbound_reversal", oldOutboundId.isEmpty() ? workorderId : oldOutboundId);
                }
                if (!oldOutboundId.isEmpty()) {
                    Map<String, Object> oldOutbound = findOutboundById(oldOutboundId);
                    if (oldOutbound != null) {
                        oldOutbound.put("status", DocumentStatusRules.OUT_CANCELLED);
                        oldOutbound.put("remark", "工单重排自动取消");
                        oldOutbound.put("updated_at", Ids.nowIso());
                        store.upsert("outbound_orders", "outbound_id", oldOutbound);
                    }
                }
                store.remove("material_issues", "issue_id", String.valueOf(old.get("issue_id")));
            }
        }
        List<Map<String, Object>> issues = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> invResults = new ArrayList<Map<String, Object>>();
        int totalShortage = 0;
        if (materials != null) {
            for (Map<String, Object> m : materials) {
                Object midObj = m.get("material_id");
                if (midObj == null || String.valueOf(midObj).trim().isEmpty()) continue;
                String materialId = String.valueOf(midObj);
                int qty = m.get("qty") == null ? 0 : ((Number) m.get("qty")).intValue();
                if (qty <= 0) continue;
                Map<String, Object> s = store.find("stock", "product_id", materialId);
                int available = s == null ? 0 : ((Number) s.get("on_hand")).intValue();
                String warehouse = m.get("warehouse") == null ? "上海仓" : String.valueOf(m.get("warehouse"));
                Map<String, Object> issue = Maps.of("issue_id", Ids.next("MI"),
                        "workorder_id", workorderId, "product_id", wo.get("product_id"),
                        "material_id", materialId, "qty", qty, "available", available,
                        "warehouse", warehouse,
                        "status", available < qty ? "shortage" : "issued",
                        "operator", String.valueOf(m.getOrDefault("operator", "")),
                        "outbound_id", "", "outbound_no", "",
                        "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
                store.insert("material_issues", issue);

                // 每张领用单同步生成出库单；库存流水 order_id 写出库单 ID，biz_type/biz_id 指向出库单
                Map<String, Object> outCreated = createOutbound(Maps.of(
                        "source_type", "material_issue", "source_id", issue.get("issue_id"),
                        "product_id", materialId, "qty", qty, "warehouse", warehouse,
                        "operator", issue.get("operator"), "issue_id", issue.get("issue_id"),
                        "workorder_id", workorderId,
                        "remark", "工单 " + workorderId + " 排产领料自动出库"));
                @SuppressWarnings("unchecked")
                Map<String, Object> out = (Map<String, Object>) outCreated.get("outbound");
                String outboundId = str(out.get("outbound_id"));
                Map<String, Object> inv = inventory("deduct_force", materialId, warehouse,
                        qty, outboundId, "outbound", outboundId);
                int shortage = inv.get("shortage") == null ? 0 : ((Number) inv.get("shortage")).intValue();
                totalShortage += shortage;
                issue.put("outbound_id", outboundId);
                issue.put("outbound_no", str(out.get("outbound_no")));
                if (shortage > 0) issue.put("status", "shortage");
                store.upsert("material_issues", "issue_id", issue);
                issues.add(issue);
                invResults.add(inv);
            }
        }
        wo.put("status", "已排产");
        wo.put("scheduled_at", Ids.nowIso());
        // 排产确认页用户可修改的产线与起止日期（验收口径），回写工单后日历视图按此渲染
        if (schedule != null) {
            String start = schedule.get("planned_start") == null ? null : String.valueOf(schedule.get("planned_start"));
            String end = schedule.get("planned_end") == null ? null : String.valueOf(schedule.get("planned_end"));
            String line = schedule.get("pipeline_id") == null ? null : String.valueOf(schedule.get("pipeline_id"));
            if (start != null && !start.isEmpty()) wo.put("planned_start", start);
            if (end != null && !end.isEmpty()) wo.put("planned_end", end);
            if (line != null && !line.isEmpty()) wo.put("pipeline_id", line);
            // 排产确认页按“日期”提交时，清掉旧的小时级计划，避免日历继续读拖拽留下的旧时点
            wo.remove("planned_start_at");
            wo.remove("planned_end_at");
            wo.remove("start_hour");
            wo.remove("end_hour");
        }
        store.flush();
        // 联动销售单状态：工单进入排产 → 销售单推进到"已排产"并锁定禁止修改
        String linkedOrder = String.valueOf(wo.getOrDefault("order_id", ""));
        if (!linkedOrder.isEmpty() && !"null".equals(linkedOrder)) refreshOrderStatus(linkedOrder);
        bus.publish("production.workorder.scheduled", Maps.of("workorder_id", workorderId,
                "issues", issues.size(), "shortage_total", totalShortage,
                "planned_start", wo.get("planned_start"), "planned_end", wo.get("planned_end"),
                "order_id", linkedOrder));
        bus.dispatchAll();
        return Maps.of("workorder", wo, "issues", issues, "inventory", invResults,
                "shortage_total", totalShortage,
                "message", totalShortage > 0 ? "已生成领用单，存在缺料但已继续排产" : "已生成领用单并同步扣减库存");
    }

    /** 绝对小时轴：以 today 00:00 为 0，跨日按 24 小时累加，避免跨日/24点溢出。 */
    private double absHourOf(LocalDate today, LocalDate date, double hour) {
        return java.time.temporal.ChronoUnit.DAYS.between(today, date) * 24.0 + hour;
    }

    /** 绝对小时 → 日期。 */
    private LocalDate dateOfAbsHour(LocalDate today, double abs) {
        return today.plusDays((long) Math.floor(abs / 24.0));
    }

    /** 绝对小时 → 当天小时（0~23，整 24 点为次日 0 点）。 */
    private double hourOfAbs(double abs) {
        return Math.round((abs - Math.floor(abs / 24.0) * 24.0) * 60) / 60.0;
    }

    /** 自动排产时，返回与已占用区间冲突的最晚结束时刻；无冲突返回 -1。 */
    private double blockingEndOf(List<double[]> occupied, double start, double end) {
        double blocking = -1;
        for (double[] iv : occupied) {
            if (iv[0] < end && iv[1] > start) blocking = Math.max(blocking, iv[1]);
        }
        return blocking;
    }

    /**
     * 排产计划：按产线返回工单排产段（供日历视图渲染）。
     *
     * <p>规则：一条产线同时只生产一种产品，因此同一产线的工单按创建时间串行排布、互不重叠。
     * 有明确 planned_start/planned_end 的工单以其日期为准；否则从「今天或该产线已有排产的次日」
     * 开始，按 qty / 该产线生产该产品的日产量推算天数。</p>
     */
    public Map<String, Object> schedulePlan() {
        List<Map<String, Object>> segments = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> lines = store.rows("pipelines");
        LocalDate today = LocalDate.now();

        // 按产线分组待排工单（未完工）
        Map<String, List<Map<String, Object>>> byLine = new LinkedHashMap<String, List<Map<String, Object>>>();
        for (Map<String, Object> wo : store.rows("work_orders")) {
            if (DocumentStatusRules.isWorkOrderFinal(str(wo.get("status")))) continue;
            String lineId = String.valueOf(wo.getOrDefault("pipeline_id", ""));
            if (lineId.isEmpty() || "null".equals(lineId)) lineId = "未分配产线";
            if (!byLine.containsKey(lineId)) byLine.put(lineId, new ArrayList<Map<String, Object>>());
            byLine.get(lineId).add(wo);
        }

        for (Map.Entry<String, List<Map<String, Object>>> entry : byLine.entrySet()) {
            String lineId = entry.getKey();
            List<Map<String, Object>> wos = entry.getValue();
            // 同产线按创建时间排序（先创建的先排产）
            java.util.Collections.sort(wos, new Comparator<Map<String, Object>>() {
                @Override
                public int compare(Map<String, Object> a, Map<String, Object> b) {
                    String ca = String.valueOf(a.getOrDefault("created_at", ""));
                    String cb = String.valueOf(b.getOrDefault("created_at", ""));
                    return ca.compareTo(cb);
                }
            });
            // 小时级绝对时间轴：显式计划先占位，自动排产跳过所有已占用区间，避免拖拽后重叠
            double workHours = workHoursOf(lineId);
            double cursorAbs = 0; // 相对今天 00:00 的小时数
            List<double[]> occupied = new ArrayList<double[]>();
            for (Map<String, Object> wo : wos) {
                String productId = str(wo.get("product_id"));
                int qty = wo.get("qty") == null ? 0 : ((Number) wo.get("qty")).intValue();
                int cap = dailyCapacityOf(lineId, productId);
                double hourlyCap = cap / workHours;
                double needHours = Math.max(1, Math.ceil(qty / hourlyCap));

                String plannedStart = str(wo.get("planned_start"));
                String plannedEnd = str(wo.get("planned_end"));
                String plannedStartAt = str(wo.get("planned_start_at"));
                String plannedEndAt = str(wo.get("planned_end_at"));
                LocalDateTime sdt = parseHourTime(plannedStartAt);
                LocalDateTime edt = parseHourTime(plannedEndAt);
                boolean hasExplicitTimes = sdt != null && edt != null;
                boolean hasExplicitDates = !plannedStart.isEmpty() && !"null".equals(plannedStart)
                        && !plannedEnd.isEmpty() && !"null".equals(plannedEnd);

                double startAbs, endAbs;
                if (hasExplicitTimes) {
                    startAbs = absHourOf(today, sdt.toLocalDate(), sdt.getHour());
                    endAbs = absHourOf(today, edt.toLocalDate(), edt.getHour());
                } else if (hasExplicitDates) {
                    try {
                        LocalDate sd = LocalDate.parse(plannedStart.substring(0, 10));
                        LocalDate ed = LocalDate.parse(plannedEnd.substring(0, 10));
                        startAbs = absHourOf(today, sd, 0);
                        endAbs = absHourOf(today, ed, workHours);
                    } catch (Exception e) {
                        startAbs = cursorAbs;
                        endAbs = startAbs + needHours;
                    }
                } else {
                    startAbs = cursorAbs;
                    endAbs = startAbs + needHours;
                    double blocking = blockingEndOf(occupied, startAbs, endAbs);
                    while (blocking >= 0) {
                        startAbs = blocking;
                        endAbs = startAbs + needHours;
                        blocking = blockingEndOf(occupied, startAbs, endAbs);
                    }
                }
                if (endAbs <= startAbs) endAbs = startAbs + needHours;
                occupied.add(new double[]{startAbs, endAbs});
                cursorAbs = Math.max(cursorAbs, endAbs);

                LocalDate startDate = dateOfAbsHour(today, startAbs);
                LocalDate endDate = dateOfAbsHour(today, endAbs);
                double startHour = hourOfAbs(startAbs);
                double endHour = hourOfAbs(endAbs);
                Map<String, Object> product = store.find("products", "product_id", productId);
                Map<String, Object> line = store.find("pipelines", "pipeline_id", lineId);
                segments.add(Maps.of("workorder_id", wo.get("workorder_id"), "pipeline_id", lineId,
                        "pipeline_name", line == null ? lineId : line.get("name"),
                        "product_id", productId,
                        "product_name", product == null ? productId : product.get("name"),
                        "qty", qty, "daily_capacity", cap,
                        "work_hours", workHours, "hourly_capacity", hourlyCap,
                        "need_hours", needHours,
                        "start_hour", startHour, "end_hour", endHour,
                        "need_days", Math.max(1, (int) Math.ceil((endAbs - startAbs) / 24.0)),
                        "start_date", startDate.toString(), "end_date", endDate.toString(),
                        "start_at", formatHourTime(startDate, startHour), "end_at", formatHourTime(endDate, endHour),
                        "status", wo.getOrDefault("status", "待生产"),
                        "explicit_dates", hasExplicitDates, "explicit_times", hasExplicitTimes));
            }
        }

        // 汇总区间供前端自适应定位
        String minDate = null, maxDate = null;
        for (Map<String, Object> s : segments) {
            String st = String.valueOf(s.get("start_date"));
            String en = String.valueOf(s.get("end_date"));
            if (minDate == null || st.compareTo(minDate) < 0) minDate = st;
            if (maxDate == null || en.compareTo(maxDate) > 0) maxDate = en;
        }
        if (minDate == null) { minDate = today.toString(); maxDate = today.plusDays(14).toString(); }

        java.util.Collections.sort(segments, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                int c = String.valueOf(a.get("pipeline_id")).compareTo(String.valueOf(b.get("pipeline_id")));
                return c != 0 ? c : String.valueOf(a.get("start_date")).compareTo(String.valueOf(b.get("start_date")));
            }
        });
        return Maps.of("segments", segments, "lines", lines,
                "range_start", minDate, "range_end", maxDate, "today", today.toString(),
                "hint", "每条产线一行，时间精确到小时；可左右拖动区块，释放鼠标按小时重新排产");
    }

    /**
     * 甘特图拖拽改期：按小时回写工单计划开始/结束时间。
     * 只改计划，不改工单状态与领料；保持时间区间平移，不重新计算产能。
     */
    public Map<String, Object> rescheduleWorkOrder(Map<String, Object> body) {
        String workorderId = str(body.get("workorder_id"));
        Map<String, Object> wo = store.find("work_orders", "workorder_id", workorderId);
        if (wo == null) throw AppError.notFound("工单不存在：" + workorderId);
        if (DocumentStatusRules.isWorkOrderFinal(str(wo.get("status")))) {
            throw AppError.invalidState("工单已完工，不可改期：" + workorderId);
        }

        String productId = str(wo.get("product_id"));
        String existingLine = str(wo.get("pipeline_id"));
        String bodyLine = str(body.get("pipeline_id"));
        if (!bodyLine.isEmpty() && !bodyLine.equals(existingLine)) {
            throw AppError.badRequest("暂不支持跨产线拖拽改期，请先编辑工单切换产线");
        }
        String targetLine = existingLine;
        if (!targetLine.isEmpty() && !pipelineSupportsProduct(targetLine, productId)) {
            throw pipelineProductError(targetLine, productId, productNameOf(productId));
        }

        String rawStart = str(body.get("start_at"));
        String rawEnd = str(body.get("end_at"));
        if (!rawStart.matches("\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}.*")
                || !rawEnd.matches("\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}.*")) {
            throw AppError.badRequest("开始/结束时间必须精确到小时，格式为 yyyy-MM-ddTHH:mm");
        }
        LocalDateTime start = parseHourTime(rawStart);
        LocalDateTime end = parseHourTime(rawEnd);
        if (start == null || end == null) {
            throw AppError.badRequest("开始/结束时间必须精确到小时，格式为 yyyy-MM-ddTHH:mm");
        }
        if (!end.isAfter(start)) throw AppError.badRequest("结束时间必须晚于开始时间");
        if (start.getMinute() != 0 || end.getMinute() != 0) {
            throw AppError.badRequest("排产时间必须按整小时对齐，例如 09:00");
        }
        int qty = wo.get("qty") instanceof Number ? ((Number) wo.get("qty")).intValue() : 0;
        double workHours = workHoursOf(targetLine);
        int cap = dailyCapacityOf(targetLine, productId);
        double needHours = Math.max(1, Math.ceil(qty / (cap / workHours)));
        long durationHours = java.time.temporal.ChronoUnit.HOURS.between(start, end);
        if (durationHours < needHours) {
            throw AppError.badRequest("改期时长不足：工单 " + workorderId + " 至少需要 " + (long) needHours + " 小时");
        }

        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
        String startAt = start.format(fmt);
        String endAt = end.format(fmt);
        wo.put("planned_start", start.toLocalDate().toString());
        wo.put("planned_end", end.toLocalDate().toString());
        wo.put("planned_start_at", startAt);
        wo.put("planned_end_at", endAt);
        wo.put("start_hour", start.getHour());
        wo.put("end_hour", end.getHour());
        wo.put("updated_at", Ids.nowIso());
        store.upsert("work_orders", "workorder_id", wo);
        // 改期可能让开工日提前到今天/过去，销售订单状态需同步重算
        String linkedOrder = str(wo.get("order_id"));
        if (!linkedOrder.isEmpty() && !"null".equals(linkedOrder)) refreshOrderStatus(linkedOrder);
        bus.publish("production.workorder.rescheduled", Maps.of("workorder_id", workorderId,
                "pipeline_id", targetLine, "start_at", startAt, "end_at", endAt, "order_id", linkedOrder));
        bus.dispatchAll();
        return Maps.of("workorder", wo, "start_at", startAt, "end_at", endAt,
                "message", "已按小时重新排产");
    }

    /**
     * 归档异常工单：只标记异常并保留原状态，不再无库存动作直接置「已完工」。
     * 这样压测遗留数据不会伪造完工入库，也不会污染销售单状态重算。
     */
    public int archiveAbnormalWorkorders(int threshold) {
        int n = 0;
        for (Map<String, Object> wo : store.rows("work_orders")) {
            Object q = wo.get("qty");
            if (!(q instanceof Number)) continue;
            int qty = ((Number) q).intValue();
            String status = str(wo.get("status"));
            if (qty >= threshold && !DocumentStatusRules.isWorkOrderFinal(status)) {
                wo.put("abnormal_archived", Boolean.TRUE);
                wo.put("archive_flag", "异常已归档(未完工，未入库)");
                wo.put("archived_at", Ids.nowIso());
                wo.put("updated_at", Ids.nowIso());
                store.upsert("work_orders", "workorder_id", wo);
                n++;
            }
        }
        bus.publish("production.workorders.archived_abnormal", Maps.of("count", n, "threshold", threshold));
        return n;
    }

    /** 取产线每天工作小时；未配置或非法（存量库默认为0）时回退 8 小时。 */
    private double workHoursOf(String lineId) {
        Map<String, Object> line = store.find("pipelines", "pipeline_id", lineId);
        if (line != null && line.get("work_hours") instanceof Number) {
            double h = ((Number) line.get("work_hours")).doubleValue();
            if (h > 0) return h;
        }
        return 8.0;
    }

    /** 取产线生产某产品的日产量；未配置则回退 100。 */
    private int dailyCapacityOf(String lineId, String productId) {
        for (Map<String, Object> pp : store.rows("product_pipelines")) {
            if (lineId.equals(String.valueOf(pp.get("pipeline_id")))
                    && productId.equals(String.valueOf(pp.get("product_id")))
                    && pp.get("daily_capacity") instanceof Number) {
                int c = ((Number) pp.get("daily_capacity")).intValue();
                if (c > 0) return c;
            }
        }
        return 100;
    }

    // ===================== 采购模块 =====================

    /** 创建采购分类。 */
    public Map<String, Object> createPurchaseCategory(Map<String, Object> body) {
        String id = body.get("category_id") == null ? Ids.next("PC") : String.valueOf(body.get("category_id"));
        if (store.find("purchase_categories", "category_id", id) != null) {
            throw AppError.badRequest("分类ID已存在：" + id);
        }
        Map<String, Object> c = Maps.of("category_id", id, "name", body.getOrDefault("name", ""),
                "code", body.getOrDefault("code", ""), "description", body.getOrDefault("description", ""),
                "created_at", Ids.nowIso());
        store.insert("purchase_categories", c);
        return c;
    }

    public List<Map<String, Object>> listPurchaseCategories() {
        return new ArrayList<Map<String, Object>>(store.rows("purchase_categories"));
    }

    /**
     * 创建采购单。生产资料类（category=PC01 或 code=material）下单后联动库存：
     * 生成待入库记录（同步采购单到库存模块），实际入库仍走质检单→入库单。
     */
    public Map<String, Object> createPurchase(Map<String, Object> body) {
        String productId = String.valueOf(body.getOrDefault("product_id", ""));
        if (productId.isEmpty()) throw AppError.badRequest("product_id 不能为空");
        int qty = body.get("qty") == null ? 0 : ((Number) body.get("qty")).intValue();
        String category = String.valueOf(body.getOrDefault("category", ""));
        String supplier = String.valueOf(body.getOrDefault("supplier", ""));
        long unitPrice = body.get("unit_price") == null ? 0L : ((Number) body.get("unit_price")).longValue();

        boolean isMaterial = isMaterialCategory(category);
        Map<String, Object> po = Maps.of(
                "purchase_id", Ids.next("PO"), "product_id", productId, "qty", qty,
                "status", isMaterial ? "已下单(待入库)" : "已下单", "category", category,
                "supplier", supplier, "unit_price", unitPrice, "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("purchase_orders", po);

        Map<String, Object> result = Maps.of("purchase", po, "inventory_synced", false);
        if (isMaterial) {
            // 只建质检单：入库单在质检 pass 或收货确认时按 purchase_id + inspection_id 幂等创建，
            // 避免 CREATE PO 预建 pending 入库 + 质检再建入库造成双入库。
            Map<String, Object> insp = createInspection(Maps.of("purchase_id", po.get("purchase_id"),
                    "product_id", productId, "qty", qty));
            result.put("inventory_synced", true);
            result.put("pending_inbound", null);
            result.put("inspection", insp);
        }
        // 采购 → 财务：生成借贷单据（借 应付账款/原材料，贷 银行存款/应付暂估）
        Map<String, Object> ledger = writeLedger("purchase", String.valueOf(po.get("purchase_id")),
                qty * unitPrice, "");
        result.put("ledger", ledger);
        bus.publish("purchase.order.created", Maps.of("purchase_id", po.get("purchase_id"),
                "product_id", productId, "qty", qty, "category", category, "is_material", isMaterial));
        bus.dispatchAll();
        return result;
    }

    /** 判断采购分类是否为生产资料。 */
    private boolean isMaterialCategory(String category) {
        if (category == null || category.isEmpty()) return false;
        if ("material".equalsIgnoreCase(category) || "PC01".equalsIgnoreCase(category)) return true;
        for (Map<String, Object> c : store.rows("purchase_categories")) {
            if (category.equals(c.get("category_id")) || category.equals(c.get("code"))) {
                return "material".equals(String.valueOf(c.get("code")));
            }
        }
        return false;
    }

    public Map<String, Object> receivePurchase(String poId, String productId, int qty) {
        if (qty <= 0) throw AppError.badRequest("收货数量必须大于 0");
        Map<String, Object> po = store.find("purchase_orders", "purchase_id", poId);
        if (po == null) {
            po = Maps.of("purchase_id", poId, "product_id", productId, "qty", qty,
                    "status", "已收货", "created_at", Ids.nowIso(), "received_qty", qty);
            store.insert("purchase_orders", po);
        } else {
            // 终态保护：整单已收货不允许重复入库；「部分收货」是中间态，允许按本次数量继续收货
            String st = String.valueOf(po.getOrDefault("status", ""));
            if (DocumentStatusRules.isPurchaseTerminal(st)) {
                throw AppError.invalidState("采购单 " + poId + " 已" + st + "，请勿重复收货");
            }
            // 累计收货不得超过订单数量
            int orderQty = po.get("qty") instanceof Number ? ((Number) po.get("qty")).intValue() : qty;
            int receivedQty = po.get("received_qty") instanceof Number
                    ? ((Number) po.get("received_qty")).intValue() : 0;
            if (receivedQty + qty > orderQty) {
                throw AppError.invalidState("累计收货 " + (receivedQty + qty) + " 件超过采购数量 "
                        + orderQty + " 件，请核对");
            }
            po.put("received_qty", receivedQty + qty);
            po.put("status", receivedQty + qty >= orderQty ? "已收货" : "部分收货");
            store.flush();
        }
        // 收货入库必须挂入库单：按 purchase_id 幂等建单并确认，库存流水 order_id/biz_id 写入库单 ID
        Map<String, Object> inbound = findPendingInboundByPurchase(poId, qty);
        if (inbound == null) {
            String category = isMaterialCategory(str(po.get("category"))) ? "material" : "finished";
            inbound = createInbound(Maps.of("ref_type", "purchase", "ref_id", poId,
                    "product_id", productId, "qty", qty, "warehouse", "上海仓", "category", category));
        }
        Map<String, Object> confirmed = confirmInbound(str(inbound.get("inbound_id")), true);
        @SuppressWarnings("unchecked")
        Map<String, Object> inv = (Map<String, Object>) confirmed.get("inventory");
        @SuppressWarnings("unchecked")
        Map<String, Object> inboundDone = (Map<String, Object>) confirmed.get("inbound");
        long unitPrice = po.get("unit_price") == null ? 45L : ((Number) po.get("unit_price")).longValue();
        long amount = qty * unitPrice;
        store.insert("aps", Maps.of("ap_id", Ids.next("AP"), "purchase_id", poId, "amount", amount,
                "status", "待付款", "created_at", Ids.nowIso()));
        bus.publish("purchase.order.received", Maps.of("purchase_id", poId, "product_id", productId,
                "qty", qty, "inbound_id", inboundDone.get("inbound_id")));
        bus.dispatchAll();
        return Maps.of("purchase", po, "inventory", inv, "inbound", inboundDone, "ap_amount", amount);
    }

    public List<Map<String, Object>> listPurchaseOrders() {
        return new ArrayList<Map<String, Object>>(store.rows("purchase_orders"));
    }

    // ===================== 财务模块 =====================

    /**
     * 复式记账借贷分录。销售单：借 应收账款 / 贷 主营业务收入；
     * 采购单：借 原材料(或管理费用) / 贷 应付账款。每笔业务两条分录，借贷平衡。
     */
    public Map<String, Object> writeLedger(String refType, String refId, long amount, String counterparty) {
        String voucher = "V" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + "-" + Ids.next("").substring(0, 6);
        boolean sales = "sales".equals(refType);
        String debitAccount = sales ? "1122 应收账款" : "1403 原材料";
        String creditAccount = sales ? "6001 主营业务收入" : "2202 应付账款";
        String summary = (sales ? "销售确认收入" : "采购入库暂估") + " " + refId
                + (counterparty == null || counterparty.isEmpty() ? "" : " · " + counterparty);

        Map<String, Object> debit = Maps.of("entry_id", Ids.next("LE"), "voucher_no", voucher,
                "ref_type", refType, "ref_id", refId, "summary", summary,
                "account", debitAccount, "debit", amount, "credit", 0, "created_at", Ids.nowIso());
        Map<String, Object> credit = Maps.of("entry_id", Ids.next("LE"), "voucher_no", voucher,
                "ref_type", refType, "ref_id", refId, "summary", summary,
                "account", creditAccount, "debit", 0, "credit", amount, "created_at", Ids.nowIso());
        store.insert("ledger_entries", debit);
        store.insert("ledger_entries", credit);
        return Maps.of("voucher_no", voucher, "entries", Arrays.asList(debit, credit),
                "amount", amount, "balanced", true);
    }

    public List<Map<String, Object>> listLedger() {
        return new ArrayList<Map<String, Object>>(store.rows("ledger_entries"));
    }

    /** 发票登记：销售/采购开票记录。 */
    public Map<String, Object> createInvoice(Map<String, Object> body) {
        String id = body.get("invoice_id") == null ? Ids.next("INV") : String.valueOf(body.get("invoice_id"));
        if (store.find("invoices", "invoice_id", id) != null) throw AppError.badRequest("发票ID已存在：" + id);
        String refType = String.valueOf(body.getOrDefault("ref_type", "sales"));
        String refId = String.valueOf(body.getOrDefault("ref_id", ""));
        long amount = body.get("amount") == null ? 0L : ((Number) body.get("amount")).longValue();
        Map<String, Object> inv = Maps.of("invoice_id", id, "ref_type", refType, "ref_id", refId,
                "invoice_no", body.getOrDefault("invoice_no", ""), "title", body.getOrDefault("title", ""),
                "amount", amount, "status", body.getOrDefault("status", "draft"),
                "issued_at", body.getOrDefault("issued_at", ""),
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("invoices", inv);
        bus.publish("finance.invoice.created", Maps.of("invoice_id", id, "amount", amount));
        bus.dispatchAll();
        return inv;
    }

    public List<Map<String, Object>> listInvoices() {
        return new ArrayList<Map<String, Object>>(store.rows("invoices"));
    }

    public Map<String, Object> receivePayment(String orderId, long amount) {
        return receivePayment(orderId, amount, null);
    }

    /**
     * 收款入账。
     *
     * @param arId 可选：从指定应收单确认收款时传入，直接把该待收款单改为已收款，避免重复新增 AR 导致双计。
     */
    public Map<String, Object> receivePayment(String orderId, long amount, String arId) {
        Map<String, Object> order = getOrder(orderId);
        if (amount <= 0) throw AppError.badRequest("收款金额必须大于 0");
        String status = String.valueOf(order.getOrDefault("status", ""));
        if ("已完成".equals(status)) throw AppError.invalidState("订单已完成，请勿重复收款：" + orderId);
        if (SalesOrderStatusMachine.RETURNED.equals(status) || SalesOrderStatusMachine.CANCELLED.equals(status)) {
            throw AppError.invalidState("订单已" + status + "，不能收款：" + orderId);
        }
        // 校验累计收款不超过应收（仅统计「已收款」，排除订单确认时的「待收款」挂账）
        long total = order.get("total_amount") instanceof Number ? ((Number) order.get("total_amount")).longValue() : 0;
        long received = paidAmountOf(orderId);
        if (received + amount > total) {
            throw AppError.invalidState("累计收款 " + (received + amount) + " 分超过应收 " + total + " 分，请核对收款金额");
        }

        String settledArId;
        if (arId != null && !arId.trim().isEmpty()) {
            Map<String, Object> ar = store.find("ars", "ar_id", arId);
            if (ar == null) throw AppError.notFound("应收单不存在：" + arId);
            if (!orderId.equals(String.valueOf(ar.getOrDefault("order_id", "")))) {
                throw AppError.badRequest("应收单不属于该订单：" + arId);
            }
            String arStatus = String.valueOf(ar.getOrDefault("status", ""));
            if ("已收款".equals(arStatus) || "已冲销".equals(arStatus)) {
                throw AppError.invalidState("应收单已" + arStatus + "，请勿重复确认收款：" + arId);
            }
            long arAmount = ar.get("amount") instanceof Number ? ((Number) ar.get("amount")).longValue() : 0L;
            if (amount != arAmount) {
                throw AppError.badRequest("按应收单收款金额必须为 " + arAmount + " 分，实际为 " + amount + " 分");
            }
            ar.put("status", "已收款");
            ar.put("received_at", Ids.nowIso());
            store.upsert("ars", "ar_id", ar);
            settledArId = arId;
        } else {
            settledArId = Ids.next("AR");
            store.insert("ars", Maps.of("ar_id", settledArId, "order_id", orderId,
                    "amount", amount, "status", "已收款", "received_at", Ids.nowIso()));
        }
        // 状态由状态机统一重算：未交割前的收款仅记录应收，不提前置"已完成"
        refreshOrderStatus(orderId);
        Map<String, Object> updated = getOrder(orderId);
        bus.publish("finance.payment.received", Maps.of("order_id", orderId, "amount", amount, "ar_id", settledArId));
        bus.dispatchAll();
        return Maps.of("order_id", orderId, "amount", amount, "ar_id", settledArId,
                "status", updated.get("status"), "received_total", paidAmountOf(orderId), "total", total,
                "hint", "收款已入账；订单最终状态由交割与收款进度共同决定");
    }

    public List<Map<String, Object>> listArs() {
        return new ArrayList<Map<String, Object>>(store.rows("ars"));
    }

    public List<Map<String, Object>> listAps() {
        return new ArrayList<Map<String, Object>>(store.rows("aps"));
    }

    // ===================== 人事模块 =====================

    public Map<String, Object> updatePerformance(String employeeId, int delta) {
        Map<String, Object> emp = store.find("employees", "employee_id", employeeId);
        if (emp == null) throw AppError.notFound("员工不存在：" + employeeId);
        int perf = ((Number) emp.get("performance")).intValue() + delta;
        emp.put("performance", perf);
        store.flush();
        return Maps.of("employee_id", employeeId, "name", emp.get("name"), "performance", perf);
    }

    public List<Map<String, Object>> listEmployees() {
        return new ArrayList<Map<String, Object>>(store.rows("employees"));
    }

    /** 角色清单（权限管理预留）。 */
    public List<Map<String, Object>> listRoles() {
        return new ArrayList<Map<String, Object>>(store.rows("roles"));
    }

    public Map<String, Object> createRole(Map<String, Object> body) {
        String id = body.get("role_id") == null ? Ids.next("R") : String.valueOf(body.get("role_id"));
        if (store.find("roles", "role_id", id) != null) throw AppError.badRequest("角色ID已存在：" + id);
        Map<String, Object> role = Maps.of("role_id", id, "name", body.getOrDefault("name", ""),
                "code", body.getOrDefault("code", ""), "permissions", body.getOrDefault("permissions", Collections.emptyList()),
                "description", body.getOrDefault("description", ""), "created_at", Ids.nowIso());
        store.insert("roles", role);
        return role;
    }

    /** 给员工分配角色。 */
    public Map<String, Object> assignRole(String employeeId, String roleId) {
        Map<String, Object> emp = store.find("employees", "employee_id", employeeId);
        if (emp == null) throw AppError.notFound("员工不存在：" + employeeId);
        if (store.find("roles", "role_id", roleId) == null) throw AppError.notFound("角色不存在：" + roleId);
        emp.put("role_id", roleId);
        Map<String, Object> role = store.find("roles", "role_id", roleId);
        emp.put("role", role == null ? "" : role.get("name"));
        store.flush();
        return Maps.of("employee_id", employeeId, "role_id", roleId, "name", emp.get("name"));
    }

    // ===================== 客服模块（退货 Saga） =====================

    /** 工单类型清单。 */
    public List<Map<String, Object>> listTicketTypes() {
        return new ArrayList<Map<String, Object>>(store.rows("ticket_types"));
    }

    public Map<String, Object> createTicketType(Map<String, Object> body) {
        String id = body.get("type_id") == null ? Ids.next("TT") : String.valueOf(body.get("type_id"));
        if (store.find("ticket_types", "type_id", id) != null) throw AppError.badRequest("工单类型ID已存在：" + id);
        Map<String, Object> t = Maps.of("type_id", id, "name", body.getOrDefault("name", ""),
                "code", body.getOrDefault("code", ""), "description", body.getOrDefault("description", ""),
                "created_at", Ids.nowIso());
        store.insert("ticket_types", t);
        return t;
    }

    public List<Map<String, Object>> listTickets() {
        return new ArrayList<Map<String, Object>>(store.rows("tickets"));
    }

    public Map<String, Object> returnOrder(String orderId, int qty) {
        Map<String, Object> order = getOrder(orderId);
        String st = String.valueOf(order.getOrDefault("status", ""));
        if (SalesOrderStatusMachine.RETURNED.equals(st)) {
            throw AppError.invalidState("订单已退货，请勿重复退货：" + orderId);
        }
        if (SalesOrderStatusMachine.CANCELLED.equals(st)) {
            throw AppError.invalidState("订单已取消，不能退货：" + orderId);
        }
        if (qty <= 0) throw AppError.badRequest("退货数量必须大于 0");

        // 按订单明细逐行计算可退数量；历史退货 SAGA 若未记录产品，按明细顺序保守抵扣。
        List<Map<String, Object>> lines = new ArrayList<Map<String, Object>>();
        int orderQty = 0;
        Object itemsObj = order.get("items");
        if (itemsObj instanceof List) {
            for (Object o : (List<?>) itemsObj) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> line = (Map<?, ?>) o;
                Object pidObj = line.get("product_id");
                String pid = pidObj == null ? "" : String.valueOf(pidObj);
                if (pid.isEmpty() || "null".equals(pid)) continue;
                int lineQty = line.get("qty") instanceof Number ? ((Number) line.get("qty")).intValue() : 0;
                if (lineQty <= 0) continue;
                long unitPriceFen = line.get("price") instanceof Number
                        ? ((Number) line.get("price")).longValue() : 0L;
                Object whObj = line.get("warehouse");
                String wh = whObj == null ? "上海仓" : String.valueOf(whObj);
                if (wh.isEmpty() || "null".equals(wh)) wh = "上海仓";
                Map<String, Object> alloc = Maps.of("product_id", pid, "ordered", lineQty,
                        "returned", 0, "unit_price", unitPriceFen, "warehouse", wh);
                lines.add(alloc);
                orderQty += lineQty;
            }
        }
        if (lines.isEmpty()) throw AppError.invalidState("销售单 " + orderId + " 缺少有效产品明细，无法退货");
        int legacyReturned = 0;
        for (Map<String, Object> sg : store.rows("sagas")) {
            if (!"return".equals(str(sg.get("kind"))) || !orderId.equals(str(sg.get("order_id")))) continue;
            Object detail = sg.get("return_items");
            boolean matched = false;
            if (detail instanceof List) {
                for (Object d : (List<?>) detail) {
                    if (!(d instanceof Map)) continue;
                    String pid = str(((Map<?, ?>) d).get("product_id"));
                    int returned = ((Map<?, ?>) d).get("qty") instanceof Number
                            ? ((Number) ((Map<?, ?>) d).get("qty")).intValue() : 0;
                    for (Map<String, Object> alloc : lines) {
                        if (pid.equals(str(alloc.get("product_id")))) {
                            alloc.put("returned", ((Number) alloc.get("returned")).intValue() + returned);
                            matched = true;
                            break;
                        }
                    }
                }
            }
            if (!matched) {
                legacyReturned += sg.get("qty") instanceof Number ? ((Number) sg.get("qty")).intValue() : 0;
            }
        }
        int remaining = 0;
        for (Map<String, Object> alloc : lines) {
            int left = ((Number) alloc.get("ordered")).intValue() - ((Number) alloc.get("returned")).intValue();
            if (legacyReturned > 0) {
                int used = Math.min(legacyReturned, Math.max(0, left));
                left -= used;
                legacyReturned -= used;
            }
            alloc.put("available", Math.max(0, left));
            remaining += Math.max(0, left);
        }
        if (qty > remaining) {
            throw AppError.invalidState("可退货数量仅剩 " + remaining + " 件，申请退货 " + qty + " 件超出范围");
        }

        String sagaId = Ids.next("SAGA");
        List<Map<String, Object>> steps = new ArrayList<Map<String, Object>>();
        List<Map<String, Object>> returnItems = new ArrayList<Map<String, Object>>();
        int toReturn = qty;
        long refundAmount = 0L;
        Map<String, Object> lastInventory = null;
        for (Map<String, Object> alloc : lines) {
            if (toReturn <= 0) break;
            int lineQty = Math.min(toReturn, ((Number) alloc.get("available")).intValue());
            if (lineQty <= 0) continue;
            String pid = str(alloc.get("product_id"));
            String wh = str(alloc.get("warehouse"));
            long unitPriceFen = ((Number) alloc.get("unit_price")).longValue();
            Map<String, Object> inv = inventory("inbound", pid, wh, lineQty, orderId,
                    "sales_return", sagaId);
            lastInventory = inv;
            long lineRefund = lineQty * unitPriceFen;
            refundAmount += lineRefund;
            returnItems.add(Maps.of("product_id", pid, "warehouse", wh, "qty", lineQty,
                    "unit_price", unitPriceFen, "refund_amount", lineRefund));
            steps.add(Maps.of("step", returnItems.size(), "name", "库存回补", "status", "done",
                    "product_id", pid, "warehouse", wh, "qty", lineQty));
            toReturn -= lineQty;
        }
        steps.add(Maps.of("step", steps.size() + 1, "name", "财务退款", "status", "done",
                "amount", refundAmount));
        SalesOrderStatusMachine.assertTransition(st, SalesOrderStatusMachine.RETURNED);
        order.put("status", SalesOrderStatusMachine.RETURNED);
        store.upsert("sales_orders", "order_id", order);
        steps.add(Maps.of("step", steps.size() + 1, "name", "销售标记退货", "status", "done"));

        store.insert("sagas", Maps.of("saga_id", sagaId, "kind", "return", "status", "completed",
                "order_id", orderId, "qty", qty, "return_items", returnItems,
                "refund_amount", refundAmount, "steps", steps, "created_at", Ids.nowIso()));
        bus.publish("service.return.completed", Maps.of("order_id", orderId, "saga_id", sagaId,
                "qty", qty, "refund_amount", refundAmount, "return_items", returnItems));
        bus.dispatchAll();
        return Maps.of("saga_id", sagaId, "status", "completed", "steps", steps,
                "refund_amount", refundAmount, "return_items", returnItems,
                "inventory", lastInventory == null ? Maps.of() : lastInventory);
    }

    // ===================== AI 模型配置（按用户隔离，一人一条生效配置） =====================

    /** 模型配置中落 extra JSON 的字段白名单（含 Dify 专用字段）。 */
    private static final String[] EXTRA_CONFIG_KEYS = new String[]{
            "protocol", "web_search", "builtin_tools", "assistant_type",
            "dify_app_type", "dify_query_var", "dify_inputs", "dify_user",
            "dify_response_mode", "dify_conversation_id"
    };

    /** 当前用户可见的模型配置：只返回本人 active=1 的配置（管理员也无跨用户配置）。 */
    public List<Map<String, Object>> listModelConfigs() {
        String uid = AuthContext.userId();
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> c : store.rows("model_configs")) {
            if (uid.equals(str(c.get("user_id"))) && isActive(c)) out.add(maskKey(c));
        }
        return out;
    }

    /**
     * 保存当前用户的模型配置：每位用户只有一条生效配置。
     * 先把该用户历史配置 active=0（失效），再插入/复用一条 active=1 的新配置。
     * 不再接收 temperature / max_tokens / system_prompt / enabled。
     */
    public Map<String, Object> saveModelConfig(Map<String, Object> body) {
        String uid = AuthContext.userId();
        // 1. 先确定本次 config_id（支持传入复用=PATCH 语义），以便失效旧配置时排除自身
        String id = body.get("config_id") == null || str(body.get("config_id")).isEmpty()
                ? Ids.next("MC") : str(body.get("config_id"));

        // 2. 定位已有配置：既用于 API Key 掩码保护，也用于扩展字段继承（切换助理类型时不丢 Dify 配置）。
        Map<String, Object> existing = store.find("model_configs", "config_id", id);
        if (existing != null && !uid.equals(str(existing.get("user_id")))) {
            throw AppError.forbidden("无权修改其他用户的配置");
        }
        // API Key 掩码保护：前端编辑配置时会把脱敏串（含 ****）原样回传。
        // 若直接写库会把真实密钥覆盖成掩码，导致后续真实模型鉴权失败。
        String apiKey = str(body.get("api_key"));
        if (isMasked(apiKey)) {
            if (existing == null) {
                throw AppError.badRequest("API Key 为脱敏串，无法定位原配置，请重新填写完整 API Key");
            }
            apiKey = str(existing.get("api_key"));
        }

        // 3. 该用户其他配置失效。**必须先 flush 落库并清除脏标记**：
        //    rows() 会把这些行纳入 MysqlStore.tracked，若与新配置 upsert 同批 flush，
        //    旧快照（active=0）会覆盖刚写入的新配置（active=1），导致所有配置 active=0、
        //    /agent/models/active 返回空——即"保存了配置但读不到模型"。
        for (Map<String, Object> old : store.rows("model_configs")) {
            if (uid.equals(str(old.get("user_id"))) && isActive(old)
                    && !id.equals(str(old.get("config_id")))) {
                old.put("active", 0);
            }
        }
        store.flush();

        // 4. 写入本次生效配置（active=1）。upsert 直接落库、不经 tracked，之后不再 flush，
        //    避免任何旧快照把它覆盖回 active=0。
        Map<String, Object> c = Maps.of(
                "config_id", id,
                "user_id", uid,
                "name", body.getOrDefault("name", "default"),
                "provider", body.getOrDefault("provider", "mock"),
                "model", body.getOrDefault("model", ""),
                "base_url", body.getOrDefault("base_url", ""),
                "api_key", apiKey,
                "active", 1,
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        // 扩展字段（落 extra JSON，TableSpecs 不声明）：
        // - protocol=auto/responses/chat/dify；web_search/builtin_tools 供 Responses API 内置工具
        // - assistant_type 角色化助理（决定专业提示词与工具白名单）
        // - Dify 专用：dify_app_type=chat/workflow、dify_query_var、dify_inputs(JSON)、
        //   dify_user、dify_response_mode=blocking/streaming、dify_conversation_id
        // 复用配置时未在 body 中提交的字段沿用旧值，避免切换助理类型等操作丢失 Dify 配置。
        for (String key : EXTRA_CONFIG_KEYS) {
            if (body.containsKey(key)) c.put(key, body.get(key));
            else if (existing != null && existing.containsKey(key)) c.put(key, existing.get(key));
        }
        if (!c.containsKey("assistant_type")) c.put("assistant_type", AssistantSkills.GENERAL);
        store.upsert("model_configs", "config_id", c);
        return maskKey(c);
    }

    /** 兼容旧 PATCH：视为按用户重新保存一条生效配置。 */
    public Map<String, Object> updateModelConfig(String configId, Map<String, Object> body) {
        Map<String, Object> existing = store.find("model_configs", "config_id", configId);
        if (existing == null) throw AppError.notFound("模型配置不存在：" + configId);
        String uid = AuthContext.userId();
        if (!uid.equals(str(existing.get("user_id")))) throw AppError.forbidden("无权修改其他用户的配置");
        body.put("config_id", configId);
        // 掩码 key 不覆盖真实密钥
        if (body.get("api_key") != null && isMasked(str(body.get("api_key")))) {
            body.put("api_key", existing.get("api_key"));
        }
        return saveModelConfig(body);
    }

    public boolean deleteModelConfig(String configId) {
        Map<String, Object> existing = store.find("model_configs", "config_id", configId);
        if (existing == null) return false;
        String uid = AuthContext.userId();
        if (!uid.equals(str(existing.get("user_id")))) throw AppError.forbidden("无权删除其他用户的配置");
        return store.remove("model_configs", "config_id", configId);
    }

    /** 当前用户生效的模型配置（AI 助理实际调用用）；无配置返回 null。 */
    public Map<String, Object> activeModelConfig() {
        String uid = AuthContext.userId();
        for (Map<String, Object> c : store.rows("model_configs")) {
            if (uid.equals(str(c.get("user_id"))) && isActive(c)) return c;
        }
        return null;
    }

    private static boolean isActive(Map<String, Object> c) {
        Object a = c.get("active");
        if (a == null) return false;
        if (a instanceof Number) return ((Number) a).intValue() == 1;
        return Boolean.TRUE.equals(a) || "1".equals(String.valueOf(a));
    }

    /** 判断是否为脱敏后的 key（含 ****），避免点击保存时把掩码写回真实密钥。 */
    private static boolean isMasked(String value) {
        return value != null && value.contains("****");
    }

    /** API Key 脱敏：只展示前后各 4 位（对外暴露给 Controller）。 */
    public Map<String, Object> maskConfig(Map<String, Object> c) {
        return maskKey(c);
    }

    /** API Key 脱敏：只展示前后各 4 位。 */
    private Map<String, Object> maskKey(Map<String, Object> c) {
        Map<String, Object> copy = new LinkedHashMap<String, Object>(c);
        Object key = c.get("api_key");
        if (key != null && String.valueOf(key).length() > 8) {
            String s = String.valueOf(key);
            copy.put("api_key", s.substring(0, 4) + "****" + s.substring(s.length() - 4));
        }
        return copy;
    }

    // ===================== AI 助理聊天记录（按用户隔离） =====================

    /** 保存一条聊天消息。 */
    public Map<String, Object> saveChatMessage(String sessionId, String role, String content,
                                               String requestId, String intent, Map<String, Object> meta) {
        String uid = AuthContext.userId();
        String sid = sessionId == null ? "default" : sessionId;
        // 会话归属校验：防止用户猜测/复用他人 session_id 后把消息写进别人的会话摘要。
        Map<String, Object> existingSession = store.find("chat_sessions", "session_id", sid);
        if (existingSession != null && !uid.equals(str(existingSession.get("user_id")))) {
            throw AppError.forbidden("会话不属于当前用户：" + sid);
        }
        Map<String, Object> m = Maps.of(
                "message_id", Ids.next("MSG"),
                "session_id", sid,
                "user_id", uid,
                "role", role,
                "content", content == null ? "" : content,
                "request_id", requestId == null ? "" : requestId,
                "intent", intent == null ? "" : intent,
                "meta", meta == null ? Maps.of() : meta,
                "created_at", Ids.nowIso());
        store.insert("chat_messages", m);
        // 同步会话摘要
        Map<String, Object> session = existingSession;
        String preview = str(content).replace("\n", " ");
        if (preview.length() > 100) preview = preview.substring(0, 100);
        if (session == null) {
            store.insert("chat_sessions", Maps.of(
                    "session_id", sid, "user_id", uid,
                    "title", "user".equals(role) ? preview : "新会话",
                    "last_message", preview,
                    "created_at", Ids.nowIso(), "updated_at", Ids.nowIso()));
        } else {
            session.put("last_message", preview);
            session.put("updated_at", Ids.nowIso());
        }
        return m;
    }

    /** 当前用户的会话列表（按更新时间倒序）。 */
    public List<Map<String, Object>> listChatSessions() {
        String uid = AuthContext.userId();
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> s : store.rows("chat_sessions")) {
            if (uid.equals(str(s.get("user_id")))) out.add(s);
        }
        java.util.Collections.sort(out, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                return str(b.get("updated_at")).compareTo(str(a.get("updated_at")));
            }
        });
        return out;
    }

    /** 某会话的消息列表（按时间正序），校验归属。 */
    public List<Map<String, Object>> listChatMessages(String sessionId) {
        String uid = AuthContext.userId();
        Map<String, Object> session = store.find("chat_sessions", "session_id", sessionId);
        if (session != null && !uid.equals(str(session.get("user_id")))) {
            return new ArrayList<Map<String, Object>>();
        }
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> m : store.rows("chat_messages")) {
            if (sessionId.equals(str(m.get("session_id"))) && uid.equals(str(m.get("user_id")))) out.add(m);
        }
        java.util.Collections.sort(out, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                return str(a.get("created_at")).compareTo(str(b.get("created_at")));
            }
        });
        return out;
    }

    /** 删除会话及其全部消息（仅本人）。 */
    public int deleteChatSession(String sessionId) {
        String uid = AuthContext.userId();
        Map<String, Object> session = store.find("chat_sessions", "session_id", sessionId);
        if (session == null) return 0;
        if (!uid.equals(str(session.get("user_id")))) throw AppError.forbidden("无权删除其他用户的会话");
        int n = 0;
        for (Map<String, Object> m : new ArrayList<Map<String, Object>>(store.rows("chat_messages"))) {
            if (sessionId.equals(str(m.get("session_id"))) && uid.equals(str(m.get("user_id")))) {
                store.remove("chat_messages", "message_id", str(m.get("message_id")));
                n++;
            }
        }
        store.remove("chat_sessions", "session_id", sessionId);
        return n;
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }

    // ===================== 数据飞轮 =====================

    public void recordFlywheel(String kind, String refId, Map<String, Object> metrics) {
        Map<String, Object> record = Maps.of("id", Ids.next("FW"), "kind", kind, "ref_id", refId,
                "metrics", metrics, "recorded_at", Ids.nowIso());
        store.insert("flywheel", record);
    }

    // ===================== 事件订阅注册 =====================

    /** 注册所有跨模块联动规则（DDD 领域事件驱动）。 */
    public void registerEventHandlers() {
        // 订单确认 → 库存预留 + 生产工单 + 财务应收 + 人事业绩
        bus.subscribe("sales.order.confirmed", "inventory-on-order", event -> {
            Map<String, Object> p = payload(event);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) p.get("items");
            for (Map<String, Object> item : items) {
                String reserveWh = str(item.get("warehouse"));
                if (reserveWh.isEmpty()) reserveWh = "上海仓";
                inventory("reserve", String.valueOf(item.get("product_id")), reserveWh,
                        ((Number) item.get("qty")).intValue(), String.valueOf(p.get("order_id")));
            }
        });
        bus.subscribe("sales.order.confirmed", "production-on-order", event -> {
            Map<String, Object> p = payload(event);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) p.get("items");
            for (Map<String, Object> item : items) {
                createWorkOrder(String.valueOf(p.get("order_id")), String.valueOf(item.get("product_id")),
                        ((Number) item.get("qty")).intValue());
            }
        });
        bus.subscribe("sales.order.confirmed", "finance-on-order", event -> {
            Map<String, Object> p = payload(event);
            store.insert("ars", Maps.of("ar_id", Ids.next("AR"), "order_id", p.get("order_id"),
                    "amount", p.get("total_amount"), "status", "待收款", "created_at", Ids.nowIso()));
        });
        bus.subscribe("sales.order.confirmed", "hr-on-order", event -> {
            updatePerformance("E001", 1);
        });

        // 订单取消 → 释放库存台账上的预留（ ManufacturingGateService 同时释放 reservations 表 ）
        bus.subscribe("sales.order.cancelled", "inventory-release-on-cancel", event -> {
            Map<String, Object> p = payload(event);
            String oid = str(p.get("order_id"));
            Map<String, Object> order = store.find("sales_orders", "order_id", oid);
            if (order != null && order.get("items") instanceof List) {
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> items = (List<Map<String, Object>>) order.get("items");
                for (Map<String, Object> item : items) {
                    String pid = str(item.get("product_id"));
                    int qty = item.get("qty") instanceof Number ? ((Number) item.get("qty")).intValue() : 0;
                    if (pid.isEmpty() || qty <= 0 || store.find("stock", "product_id", pid) == null) continue;
                    String cancelWh = str(item.get("warehouse"));
                    if (cancelWh.isEmpty()) cancelWh = "上海仓";
                    inventory("release", pid, cancelWh, qty, oid, "sales_cancel", oid);
                }
            }
        });

        // 物料短缺 → 自动生成采购单
        bus.subscribe("production.material_shortage", "procurement-on-shortage", event -> {
            Map<String, Object> p = payload(event);
            @SuppressWarnings("unchecked")
            Map<String, Object> materials = (Map<String, Object>) p.get("materials");
            for (Map.Entry<String, Object> e : materials.entrySet()) {
                int shortage = ((Number) e.getValue()).intValue();
                if (shortage > 0) {
                    store.insert("purchase_orders", Maps.of("purchase_id", Ids.next("PO"),
                            "product_id", e.getKey(), "qty", shortage * 2, "status", "已下单",
                            "created_at", Ids.nowIso()));
                }
            }
        });

        // 工单完工 → 人事业绩
        bus.subscribe("production.workorder.completed", "hr-on-complete", event -> {
            updatePerformance("E002", 1);
        });
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> payload(Map<String, Object> event) {
        Object p = event.get("payload");
        return p instanceof Map ? (Map<String, Object>) p : Maps.of();
    }
}
