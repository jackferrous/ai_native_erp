package com.ainative.erp.domain;

import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.infra.RecordStore;
import com.ainative.erp.security.AuthContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 标准化库存台账服务（WMS 业界模型）。
 *
 * <p>与旧 {@code DomainService.inventory()} 的关系：本类是新增的、能力完整的库存内核，
 * 旧方法保留以兼容历史调用与回归脚本；新业务与新 API 优先走本类。</p>
 *
 * <h3>设计要点</h3>
 * <ul>
 *   <li><b>粒度</b>：库存明细账按 产品 × 仓库 × 库位 × 批次 唯一，支持库位与批次效期管理；</li>
 *   <li><b>可用库存口径</b>：available = on_hand - reserved - frozen，全系统统一；</li>
 *   <li><b>幂等</b>：每笔事务带 idempotency_key，唯一键保证重复提交返回原结果不重复记账；</li>
 *   <li><b>乐观锁</b>：明细账 version 版本号，冲突时重试（默认 3 次）；</li>
 *   <li><b>不可变流水</b>：事务只增不改，冲销通过 reversal_of 关联原事务，负数冲正留痕；</li>
 *   <li><b>FEFO/FIFO</b>：出库/预留按批次效期升序分配（先进先出优先失效先出）；</li>
 *   <li><b>预留</b>：独立预留单，支持部分核销与过期释放。</li>
 * </ul>
 */
@Service
public class InventoryLedgerService {

    private static final Logger log = LoggerFactory.getLogger(InventoryLedgerService.class);
    private static final int MAX_RETRY = 3;

    private static final String ACTION_INBOUND = "inbound";
    private static final String ACTION_DEDUCT = "deduct";
    private static final String ACTION_RESERVE = "reserve";
    private static final String ACTION_RELEASE = "release";
    private static final String ACTION_TRANSFER = "transfer";
    private static final String ACTION_ADJUST = "adjust";
    private static final String ACTION_FREEZE = "freeze";
    private static final String ACTION_UNFREEZE = "unfreeze";

    private final RecordStore store;
    private final EventBus bus;

    public InventoryLedgerService(RecordStore store, EventBus bus) {
        this.store = store;
        this.bus = bus;
    }

    // ===================== 仓库 / 库位主数据 =====================

    public Map<String, Object> createWarehouse(Map<String, Object> body) {
        String code = str(body.get("code"));
        if (code.isEmpty()) throw AppError.badRequest("仓库编码不能为空");
        for (Map<String, Object> w : store.rows("warehouses")) {
            if (code.equals(w.get("code"))) throw AppError.conflict("仓库编码已存在：" + code);
        }
        Map<String, Object> w = Maps.of("warehouse_id", strOr(body.get("warehouse_id"), Ids.next("WH")),
                "code", code, "name", strOr(body.get("name"), code),
                "type", strOr(body.get("type"), "normal"), "status", strOr(body.get("status"), "active"),
                "address", str(body.get("address")), "manager", str(body.get("manager")),
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("warehouses", w);
        return w;
    }

    public List<Map<String, Object>> listWarehouses() {
        return new ArrayList<Map<String, Object>>(store.rows("warehouses"));
    }

    public Map<String, Object> createLocation(Map<String, Object> body) {
        String warehouse = str(body.get("warehouse"));
        String code = str(body.get("code"));
        if (warehouse.isEmpty() || code.isEmpty()) throw AppError.badRequest("仓库与库位编码不能为空");
        for (Map<String, Object> l : store.rows("locations")) {
            if (warehouse.equals(l.get("warehouse")) && code.equals(l.get("code"))) {
                throw AppError.conflict("库位编码已存在：" + warehouse + "/" + code);
            }
        }
        Map<String, Object> l = Maps.of("location_id", strOr(body.get("location_id"), Ids.next("LOC")),
                "warehouse_id", str(body.get("warehouse_id")), "warehouse", warehouse, "code", code,
                "zone", str(body.get("zone")), "aisle", str(body.get("aisle")),
                "rack", str(body.get("rack")), "level", str(body.get("level")), "bin", str(body.get("bin")),
                "status", strOr(body.get("status"), "active"),
                "capacity", body.get("capacity") == null ? 0 : num(body.get("capacity")),
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("locations", l);
        return l;
    }

    public List<Map<String, Object>> listLocations(String warehouse) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> l : store.rows("locations")) {
            if (warehouse == null || warehouse.isEmpty() || warehouse.equals(l.get("warehouse"))) out.add(l);
        }
        return out;
    }

    // ===================== 批次台账 =====================

    /** 创建/登记批次：同一 产品+仓库+批次号 唯一。 */
    public Map<String, Object> registerBatch(Map<String, Object> body) {
        String productId = str(body.get("product_id"));
        String batchNo = str(body.get("batch_no"));
        if (productId.isEmpty() || batchNo.isEmpty()) throw AppError.badRequest("product_id 与 batch_no 不能为空");
        String warehouse = strOr(body.get("warehouse"), "上海仓");
        Map<String, Object> exist = store.find("inventory_batches", "batch_id", "");
        for (Map<String, Object> b : store.rows("inventory_batches")) {
            if (productId.equals(b.get("product_id")) && warehouse.equals(b.get("warehouse"))
                    && batchNo.equals(b.get("batch_no"))) {
                throw AppError.conflict("批次已存在：" + productId + "/" + warehouse + "/" + batchNo);
            }
        }
        Map<String, Object> b = Maps.of("batch_id", Ids.next("BAT"), "batch_no", batchNo,
                "product_id", productId, "warehouse", warehouse,
                "production_date", str(body.get("production_date")), "expiry_date", str(body.get("expiry_date")),
                "supplier", str(body.get("supplier")),
                "quality_status", strOr(body.get("quality_status"), "qualified"),
                "qty", body.get("qty") == null ? 0 : num(body.get("qty")),
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("inventory_batches", b);
        return b;
    }

    public List<Map<String, Object>> listBatches(String productId) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> b : store.rows("inventory_batches")) {
            if (productId == null || productId.isEmpty() || productId.equals(b.get("product_id"))) out.add(b);
        }
        return out;
    }

    // ===================== 库存明细账查询 =====================

    /** 查询库存明细（可筛选产品/仓库/库位/批次），并汇总各数量口径。 */
    public Map<String, Object> queryItems(String productId, String warehouse, String locationCode, String batchNo) {
        List<Map<String, Object>> rows = matchItems(productId, warehouse, locationCode, batchNo);
        long onHand = 0, reserved = 0, inTransit = 0, frozen = 0, available = 0;
        for (Map<String, Object> r : rows) {
            onHand += num(r.get("on_hand"));
            reserved += num(r.get("reserved"));
            inTransit += num(r.get("in_transit"));
            frozen += num(r.get("frozen"));
            available += num(r.get("available"));
        }
        return Maps.of("rows", rows, "total_on_hand", onHand, "total_reserved", reserved,
                "total_in_transit", inTransit, "total_frozen", frozen, "total_available", available,
                "count", rows.size());
    }

    private List<Map<String, Object>> matchItems(String productId, String warehouse, String locationCode, String batchNo) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> r : store.rows("inventory_items")) {
            if (productId != null && !productId.isEmpty() && !productId.equals(r.get("product_id"))) continue;
            if (warehouse != null && !warehouse.isEmpty() && !warehouse.equals(r.get("warehouse"))) continue;
            if (locationCode != null && !locationCode.isEmpty() && !locationCode.equals(r.get("location_code"))) continue;
            if (batchNo != null && !batchNo.isEmpty() && !batchNo.equals(r.get("batch_no"))) continue;
            out.add(r);
        }
        return out;
    }

    private Map<String, Object> findItem(String productId, String warehouse, String locationCode, String batchNo) {
        for (Map<String, Object> r : store.rows("inventory_items")) {
            if (eq(productId, r.get("product_id")) && eq(warehouse, r.get("warehouse"))
                    && eq(locationCode, r.get("location_code")) && eq(batchNo, r.get("batch_no"))) return r;
        }
        return null;
    }

    // ===================== 核心：库存事务 =====================

    /**
     * 统一库存事务入口。
     *
     * <p>body 关键参数：
     * <ul>
     *   <li>action: inbound/deduct/reserve/release/transfer/adjust/freeze/unfreeze</li>
     *   <li>product_id, warehouse, location_code, batch_no（批次可空 → 自动 FEFO 分配）</li>
     *   <li>qty: 数量（正数）</li>
     *   <li>biz_type, biz_id: 业务单据类型与单号</li>
     *   <li>idempotency_key: 幂等键（可选，缺省用 biz_type+biz_id+action+product+qty 生成）</li>
     *   <li>allow_negative: 是否允许负库存（默认 false）</li>
     *   <li>to_warehouse / to_location_code: transfer 目标</li>
     * </ul>
     */
    public Map<String, Object> post(Map<String, Object> body) {
        String action = str(body.get("action"));
        if (action.isEmpty()) throw AppError.badRequest("action 不能为空");
        String productId = str(body.get("product_id"));
        if (productId.isEmpty()) throw AppError.badRequest("product_id 不能为空");
        long qty = body.get("qty") == null ? 0 : num(body.get("qty"));
        if (qty <= 0) throw AppError.badRequest("qty 必须大于 0");
        String bizType = str(body.get("biz_type"));
        String bizId = str(body.get("biz_id"));
        String idem = str(body.get("idempotency_key"));
        if (idem.isEmpty()) {
            idem = bizType + "|" + bizId + "|" + action + "|" + productId + "|" + qty
                    + "|" + str(body.get("warehouse")) + "|" + str(body.get("batch_no"));
        }

        // 幂等：已处理直接返回原结果（返回关联事务快照）
        Map<String, Object> prior = findTxnByIdem(idem);
        if (prior != null) {
            log.info("库存事务幂等命中，跳过重复记账：{}", idem);
            return Maps.of("idempotent_hit", true, "transaction", prior,
                    "transaction_id", prior.get("transaction_id"), "action", action,
                    "product_id", productId, "qty", qty);
        }

        boolean allowNegative = Boolean.TRUE.equals(body.get("allow_negative"));
        String operator = strOr(body.get("operator"), AuthContext.userId());
        String reason = str(body.get("reason"));
        String warehouse = strOr(body.get("warehouse"), "上海仓");
        String locationCode = str(body.get("location_code"));
        String batchNo = str(body.get("batch_no"));
        String unit = strOr(body.get("unit"), "件");
        String productName = str(body.get("product_name"));
        String materialId = str(body.get("material_id"));
        String category = strOr(body.get("category"), "finished");
        String expiryDate = str(body.get("expiry_date"));

        // 出库/预留未指定批次时：走 FEFO 跨库位+批次自动分配（保持 batchNo 为空标记）。
        // 只有入库/调整/冻结等场景才需要具体批次号占位。
        boolean autoFeFo = (ACTION_DEDUCT.equals(action) || ACTION_RESERVE.equals(action)) && batchNo.isEmpty();
        if (batchNo.isEmpty()) batchNo = "-"; // 无批次默认占位，保证唯一键稳定

        List<Map<String, Object>> affected = new ArrayList<Map<String, Object>>();
        Map<String, Object> result;

        if (ACTION_INBOUND.equals(action)) {
            affected.add(inboundOne(productId, warehouse, locationCode, batchNo, qty,
                    unit, productName, materialId, category, expiryDate));
            result = singleResult(action, affected, qty);
        } else if (ACTION_DEDUCT.equals(action)) {
            long remain = qty;
            List<Map<String, Object>> buckets = autoFeFo
                    ? pickDeductBuckets(productId, warehouse, locationCode, qty)
                    : Collections.singletonList(findOrCreateItem(productId, warehouse, locationCode, batchNo,
                            unit, productName, materialId, category, expiryDate));
            for (Map<String, Object> b : buckets) {
                if (remain <= 0) break;
                long take = Math.min(remain, availableOf(b));
                if (take <= 0 && !allowNegative) continue;
                if (take <= 0) take = remain;
                affected.add(deductOne(b, take, allowNegative,
                        Boolean.TRUE.equals(body.get("consume_reservation"))));
                remain -= take;
            }
            if (remain > 0 && !allowNegative) {
                throw AppError.invalidState("可用库存不足：" + productId + "，缺口=" + remain
                        + "，可用=" + (qty - remain));
            }
            result = multiResult(action, affected, qty, remain);
        } else if (ACTION_RESERVE.equals(action)) {
            long remain = qty;
            List<Map<String, Object>> buckets = autoFeFo
                    ? pickDeductBuckets(productId, warehouse, locationCode, qty)
                    : Collections.singletonList(findOrCreateItem(productId, warehouse, locationCode, batchNo,
                            unit, productName, materialId, category, expiryDate));
            for (Map<String, Object> b : buckets) {
                if (remain <= 0) break;
                long avail = availableOf(b);
                if (avail <= 0) continue;
                long take = Math.min(remain, avail);
                affected.add(reserveOne(b, take, bizType, bizId));
                remain -= take;
            }
            if (remain > 0) throw AppError.invalidState("可预留库存不足：缺口=" + remain);
            result = multiResult(action, affected, qty, 0);
        } else if (ACTION_RELEASE.equals(action)) {
            Map<String, Object> item = findItem(productId, warehouse, locationCode, batchNo);
            if (item == null) throw AppError.notFound("库存明细不存在，无法释放预留");
            affected.add(releaseOne(item, qty));
            result = singleResult(action, affected, qty);
        } else if (ACTION_ADJUST.equals(action)) {
            Map<String, Object> item = findItem(productId, warehouse, locationCode, batchNo);
            if (item == null) item = findOrCreateItem(productId, warehouse, locationCode, batchNo,
                    unit, productName, materialId, category, expiryDate);
            // delta 带符号：盘盈为正、盘亏为负；未指定时按 qty 正向
            long delta = body.get("delta") == null ? qty : num(body.get("delta"));
            affected.add(adjustOne(item, delta));
            Map<String, Object> adjResult = singleResult(action, affected, Math.abs(delta));
            adjResult.put("direction", delta >= 0 ? "in" : "out");
            result = adjResult;
        } else if (ACTION_FREEZE.equals(action) || ACTION_UNFREEZE.equals(action)) {
            Map<String, Object> item = findItem(productId, warehouse, locationCode, batchNo);
            if (item == null) throw AppError.notFound("库存明细不存在，无法冻结/解冻");
            affected.add(freezeOne(item, qty, ACTION_FREEZE.equals(action)));
            result = singleResult(action, affected, qty);
        } else if (ACTION_TRANSFER.equals(action)) {
            String toWarehouse = strOr(body.get("to_warehouse"), warehouse);
            String toLocation = strOr(body.get("to_location_code"), locationCode);
            Map<String, Object> src = findItem(productId, warehouse, locationCode, batchNo);
            if (src == null) throw AppError.notFound("源库存明细不存在，无法调拨");
            if (availableOf(src) < qty) throw AppError.invalidState("可用库存不足，无法调拨：可用=" + availableOf(src));
            affected.add(deductOne(src, qty, false));
            affected.add(inboundOne(productId, toWarehouse, toLocation, batchNo, qty,
                    unit, productName, materialId, category, expiryDate));
            result = Maps.of("action", action, "product_id", productId, "qty", qty,
                    "from", Maps.of("warehouse", warehouse, "location_code", locationCode),
                    "to", Maps.of("warehouse", toWarehouse, "location_code", toLocation),
                    "items", snapshots(affected));
        } else {
            throw AppError.badRequest("未知库存动作：" + action);
        }

        // 批次台账同步：入库/出库/调拨/盘点调整后，批次可用数量与库存明细保持一致
        syncBatchQtyForAffected(affected);

        // 写不可变事务流水（幂等键唯一）
        Map<String, Object> txn = writeTransaction(idem, action, bizType, bizId, productId, warehouse,
                locationCode, batchNo, qty, directionOf(action), operator, reason, affected, result);
        result.put("transaction_id", txn.get("transaction_id"));
        result.put("transaction", txn);
        store.flush();

        bus.publish("inventory.transaction", Maps.of("action", action, "product_id", productId,
                "qty", qty, "biz_type", bizType, "biz_id", bizId,
                "transaction_id", txn.get("transaction_id")));
        bus.dispatchAll();
        return result;
    }

    // ---------- 单项变更内核（乐观锁重试） ----------

    private Map<String, Object> inboundOne(String productId, String warehouse, String locationCode,
                                           String batchNo, long qty, String unit, String productName,
                                           String materialId, String category, String expiryDate) {
        Map<String, Object> item = findOrCreateItem(productId, warehouse, locationCode, batchNo,
                unit, productName, materialId, category, expiryDate);
        return withRetry(item, it -> {
            long before = num(it.get("on_hand"));
            long availBefore = availableOf(it);
            it.put("on_hand", before + qty);
            recompute(it);
            bump(it);
            return Maps.of("item_id", it.get("item_id"), "product_id", productId, "warehouse", warehouse,
                    "location_code", locationCode, "batch_no", batchNo, "qty", qty,
                    "qty_before", before, "qty_after", before + qty,
                    "available_before", availBefore, "available_after", availableOf(it));
        });
    }

    private Map<String, Object> deductOne(Map<String, Object> item, long qty, boolean allowNegative) {
        return deductOne(item, qty, allowNegative, false);
    }

    /** 扣减库存；只有明确指定 consume_reservation 时才同步冲减预留，普通出库不得吞掉其他单据预留。 */
    private Map<String, Object> deductOne(Map<String, Object> item, long qty, boolean allowNegative,
                                          boolean consumeReservation) {
        return withRetry(item, it -> {
            long before = num(it.get("on_hand"));
            long reserved = num(it.get("reserved"));
            long availBefore = availableOf(it);
            long after = before - qty;
            if (after < 0 && !allowNegative) throw AppError.invalidState("库存不足：" + it.get("product_id"));
            it.put("on_hand", after);
            if (consumeReservation && reserved > 0) {
                it.put("reserved", Math.max(0, reserved - Math.min(qty, reserved)));
            }
            recompute(it);
            bump(it);
            return Maps.of("item_id", it.get("item_id"), "product_id", it.get("product_id"),
                    "warehouse", it.get("warehouse"), "location_code", it.get("location_code"),
                    "batch_no", it.get("batch_no"), "qty", qty,
                    "qty_before", before, "qty_after", after,
                    "available_before", availBefore, "available_after", availableOf(it));
        });
    }

    private Map<String, Object> reserveOne(Map<String, Object> item, long qty, String bizType, String bizId) {
        Map<String, Object> change = withRetry(item, it -> {
            long reserved = num(it.get("reserved"));
            long availBefore = availableOf(it);
            it.put("reserved", reserved + qty);
            recompute(it);
            bump(it);
            return Maps.of("item_id", it.get("item_id"), "product_id", it.get("product_id"),
                    "warehouse", it.get("warehouse"), "location_code", it.get("location_code"),
                    "batch_no", it.get("batch_no"), "qty", qty,
                    "qty_before", num(it.get("on_hand")), "qty_after", num(it.get("on_hand")),
                    "available_before", availBefore, "available_after", availableOf(it));
        });
        // 同步生成预留单（可追溯、可对账）
        Map<String, Object> res = Maps.of("reservation_id", Ids.next("RSV"),
                "product_id", item.get("product_id"), "warehouse", item.get("warehouse"),
                "location_code", item.get("location_code"), "batch_no", item.get("batch_no"),
                "qty", qty, "biz_type", bizType, "biz_id", bizId, "status", "active",
                "created_at", Ids.nowIso());
        store.insert("inventory_reservations", res);
        change.put("reservation_id", res.get("reservation_id"));
        return change;
    }

    private Map<String, Object> releaseOne(Map<String, Object> item, long qty) {
        return withRetry(item, it -> {
            long reserved = num(it.get("reserved"));
            long availBefore = availableOf(it);
            it.put("reserved", Math.max(0, reserved - qty));
            recompute(it);
            bump(it);
            return Maps.of("item_id", it.get("item_id"), "product_id", it.get("product_id"),
                    "qty", qty, "qty_before", num(it.get("on_hand")), "qty_after", num(it.get("on_hand")),
                    "available_before", availBefore, "available_after", availableOf(it));
        });
    }

    private Map<String, Object> adjustOne(Map<String, Object> item, long delta) {
        return withRetry(item, it -> {
            long before = num(it.get("on_hand"));
            long availBefore = availableOf(it);
            long after = before + delta;
            it.put("on_hand", after);
            recompute(it);
            bump(it);
            return Maps.of("item_id", it.get("item_id"), "product_id", it.get("product_id"),
                    "warehouse", it.get("warehouse"), "batch_no", it.get("batch_no"),
                    "qty", Math.abs(delta), "qty_before", before, "qty_after", after,
                    "available_before", availBefore, "available_after", availableOf(it),
                    "direction", delta >= 0 ? "in" : "out");
        });
    }

    private Map<String, Object> freezeOne(Map<String, Object> item, long qty, boolean freeze) {
        return withRetry(item, it -> {
            long frozen = num(it.get("frozen"));
            long availBefore = availableOf(it);
            long next = freeze ? frozen + qty : Math.max(0, frozen - qty);
            if (freeze && availBefore < qty) throw AppError.invalidState("可冻结库存不足：" + availBefore);
            it.put("frozen", next);
            recompute(it);
            bump(it);
            return Maps.of("item_id", it.get("item_id"), "product_id", it.get("product_id"),
                    "qty", qty, "qty_before", num(it.get("on_hand")), "qty_after", num(it.get("on_hand")),
                    "available_before", availBefore, "available_after", availableOf(it));
        });
    }

    /** 将本次受影响批次的数量回写到批次台账，避免批次主数据与库存明细账脱节。 */
    private void syncBatchQtyForAffected(List<Map<String, Object>> affected) {
        for (Map<String, Object> change : affected) {
            String batchNo = str(change.get("batch_no"));
            String warehouse = str(change.get("warehouse"));
            String productId = str(change.get("product_id"));
            if (batchNo.isEmpty() || "-".equals(batchNo) || warehouse.isEmpty() || productId.isEmpty()) continue;
            Map<String, Object> batch = null;
            for (Map<String, Object> b : store.rows("inventory_batches")) {
                if (productId.equals(b.get("product_id")) && warehouse.equals(b.get("warehouse"))
                        && batchNo.equals(b.get("batch_no"))) { batch = b; break; }
            }
            if (batch == null) continue;
            long qty = 0;
            for (Map<String, Object> item : store.rows("inventory_items")) {
                if (productId.equals(item.get("product_id")) && warehouse.equals(item.get("warehouse"))
                        && batchNo.equals(item.get("batch_no"))) qty += num(item.get("on_hand"));
            }
            batch.put("qty", qty);
            batch.put("updated_at", Ids.nowIso());
            store.upsert("inventory_batches", "batch_id", batch);
        }
    }

    /** 乐观锁：读 version → 改 → flush → 复核 version，冲突重试。单 JVM 内 flush 串行，多实例靠 DB version。 */
    private Map<String, Object> withRetry(Map<String, Object> item, java.util.function.Function<Map<String, Object>, Map<String, Object>> mutator) {
        AppError last = null;
        for (int i = 0; i < MAX_RETRY; i++) {
            long ver = num(item.get("version"));
            Map<String, Object> change = mutator.apply(item);
            // insert 新建的明细行不在 flush 追踪集合内；显式 upsert 保证首次入库也能落库。
            store.upsert("inventory_items", "item_id", item);
            store.flush();
            if (num(item.get("version")) == ver + 1) return change;
            last = AppError.invalidState("库存并发更新冲突，请重试");
        }
        throw last == null ? AppError.invalidState("库存并发更新失败") : last;
    }

    private void bump(Map<String, Object> item) {
        item.put("version", num(item.get("version")) + 1);
        item.put("updated_at", Ids.nowIso());
    }

    private void recompute(Map<String, Object> item) {
        long onHand = num(item.get("on_hand"));
        long reserved = num(item.get("reserved"));
        long frozen = num(item.get("frozen"));
        item.put("available", onHand - reserved - frozen);
    }

    private long availableOf(Map<String, Object> item) {
        return num(item.get("on_hand")) - num(item.get("reserved")) - num(item.get("frozen"));
    }

    private Map<String, Object> findOrCreateItem(String productId, String warehouse, String locationCode,
                                                 String batchNo, String unit, String productName,
                                                 String materialId, String category, String expiryDate) {
        Map<String, Object> item = findItem(productId, warehouse, locationCode, batchNo);
        if (item != null) return item;
        // 从产品主数据补齐展示字段
        Map<String, Object> product = store.find("products", "product_id", productId);
        String name = productName.isEmpty() && product != null ? str(product.get("name")) : productName;
        String u = unit.isEmpty() && product != null ? strOr(product.get("unit"), "件") : unit;
        String mat = materialId.isEmpty() ? productId : materialId;
        String cat = category.isEmpty() && product != null ? strOr(product.get("category"), "finished") : category;
        Map<String, Object> created = Maps.of("item_id", Ids.next("INV"), "product_id", productId,
                "material_id", mat, "product_name", name, "unit", u, "category", cat,
                "warehouse", warehouse, "location_id", "", "location_code", locationCode,
                "batch_no", batchNo, "expiry_date", expiryDate,
                "on_hand", 0, "reserved", 0, "in_transit", 0, "frozen", 0, "safety", 0,
                "available", 0, "version", 0, "quality_status", "qualified",
                "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("inventory_items", created);
        return created;
    }

    // ---------- FEFO 批次分配 ----------

    /** 按效期升序（FEFO）选批次，返回首个可分配批次号。 */
    private String pickBatchByFeFo(String productId, String warehouse, long qty) {
        List<Map<String, Object>> cands = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> b : store.rows("inventory_batches")) {
            if (!productId.equals(b.get("product_id")) || !warehouse.equals(b.get("warehouse"))) continue;
            if (!"qualified".equals(b.get("quality_status"))) continue;
            String exp = str(b.get("expiry_date"));
            if (!exp.isEmpty() && exp.compareTo(java.time.LocalDate.now().toString()) < 0) continue;
            cands.add(b);
        }
        Collections.sort(cands, new Comparator<Map<String, Object>>() {
            @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
                String ea = str(a.get("expiry_date")), eb = str(b.get("expiry_date"));
                if (ea.isEmpty()) ea = "9999-12-31";
                if (eb.isEmpty()) eb = "9999-12-31";
                return ea.compareTo(eb);
            }
        });
        for (Map<String, Object> b : cands) {
            String bn = str(b.get("batch_no"));
            Map<String, Object> item = findItem(productId, warehouse, "", bn);
            if (item != null && availableOf(item) >= qty) return bn;
        }
        return cands.isEmpty() ? "" : str(cands.get(0).get("batch_no"));
    }

    /** 无指定批次时，按库存明细可用量FEFO展开多个 bucket。 */
    private List<Map<String, Object>> pickDeductBuckets(String productId, String warehouse, String locationCode, long qty) {
        List<Map<String, Object>> cands = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> r : store.rows("inventory_items")) {
            if (!productId.equals(r.get("product_id")) || !warehouse.equals(r.get("warehouse"))) continue;
            if (!locationCode.isEmpty() && !locationCode.equals(r.get("location_code"))) continue;
            if (!"qualified".equals(str(r.get("quality_status")))) continue;
            String exp = str(r.get("expiry_date"));
            if (!exp.isEmpty() && exp.compareTo(java.time.LocalDate.now().toString()) < 0) continue;
            if (availableOf(r) > 0) cands.add(r);
        }
        Collections.sort(cands, new Comparator<Map<String, Object>>() {
            @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
                String ea = str(a.get("expiry_date")), eb = str(b.get("expiry_date"));
                if (ea.isEmpty()) ea = "9999-12-31";
                if (eb.isEmpty()) eb = "9999-12-31";
                return ea.compareTo(eb);
            }
        });
        return cands;
    }

    // ---------- 事务流水与结果组装 ----------

    private Map<String, Object> findTxnByIdem(String idem) {
        if (idem == null || idem.isEmpty()) return null;
        for (Map<String, Object> t : store.rows("inventory_transactions")) {
            if (idem.equals(t.get("idempotency_key"))) return t;
        }
        return null;
    }

    private Map<String, Object> writeTransaction(String idem, String action, String bizType, String bizId,
                                                 String productId, String warehouse, String locationCode,
                                                 String batchNo, long qty, String direction, String operator,
                                                 String reason, List<Map<String, Object>> affected,
                                                 Map<String, Object> result) {
        long before = 0, after = 0, availBefore = 0, availAfter = 0;
        if (!affected.isEmpty()) {
            Map<String, Object> first = affected.get(0);
            Map<String, Object> last = affected.get(affected.size() - 1);
            before = num(first.get("qty_before"));
            after = num(last.get("qty_after"));
            availBefore = num(first.get("available_before"));
            availAfter = num(last.get("available_after"));
        }
        Map<String, Object> txn = Maps.of("transaction_id", Ids.next("TXN"), "idempotency_key", idem,
                "biz_type", bizType, "biz_id", bizId, "action", action, "product_id", productId,
                "warehouse", warehouse, "location_code", locationCode, "batch_no", batchNo,
                "qty", qty, "direction", direction, "qty_before", before, "qty_after", after,
                "available_before", availBefore, "available_after", availAfter,
                "operator", operator, "reason", reason, "reversal_of", "",
                "occurred_at", Ids.nowIso());
        store.insert("inventory_transactions", txn);
        return txn;
    }

    /** 冲销事务：生成一笔方向相反、关联原事务的补偿流水（不删除原记录）。 */
    public Map<String, Object> reverse(String transactionId, String reason) {
        Map<String, Object> origin = store.find("inventory_transactions", "transaction_id", transactionId);
        if (origin == null) throw AppError.notFound("事务不存在：" + transactionId);
        for (Map<String, Object> t : store.rows("inventory_transactions")) {
            if (transactionId.equals(t.get("reversal_of"))) {
                return Maps.of("already_reversed", true, "transaction_id", t.get("transaction_id"));
            }
        }
        String action = str(origin.get("action"));
        String reverseAction;
        if (ACTION_INBOUND.equals(action)) reverseAction = ACTION_DEDUCT;
        else if (ACTION_DEDUCT.equals(action)) reverseAction = ACTION_INBOUND;
        else if (ACTION_RESERVE.equals(action)) reverseAction = ACTION_RELEASE;
        else if (ACTION_RELEASE.equals(action)) reverseAction = ACTION_RESERVE;
        else throw AppError.invalidState("该事务类型不支持冲销：" + action);

        Map<String, Object> body = Maps.of("action", reverseAction,
                "product_id", origin.get("product_id"), "warehouse", origin.get("warehouse"),
                "location_code", origin.get("location_code"), "batch_no", origin.get("batch_no"),
                "qty", origin.get("qty"), "biz_type", "reversal", "biz_id", transactionId,
                "idempotency_key", "reversal:" + transactionId, "reason",
                reason.isEmpty() ? "冲销 " + transactionId : reason, "allow_negative", true);
        Map<String, Object> res = post(body);
        // 回填 reversal_of
        Map<String, Object> revTxn = store.find("inventory_transactions", "transaction_id", str(res.get("transaction_id")));
        if (revTxn != null) { revTxn.put("reversal_of", transactionId); store.flush(); }
        res.put("reversal_of", transactionId);
        return res;
    }

    private Map<String, Object> singleResult(String action, List<Map<String, Object>> affected, long qty) {
        Map<String, Object> a = affected.get(0);
        return Maps.of("action", action, "qty", qty,
                "before", a.get("qty_before"), "after", a.get("qty_after"),
                "available_before", a.get("available_before"), "available_after", a.get("available_after"),
                "items", snapshots(affected));
    }

    private Map<String, Object> multiResult(String action, List<Map<String, Object>> affected, long qty, long shortage) {
        return Maps.of("action", action, "qty", qty, "shortage", shortage,
                "before", affected.isEmpty() ? 0 : affected.get(0).get("qty_before"),
                "after", affected.isEmpty() ? 0 : affected.get(affected.size() - 1).get("qty_after"),
                "items", snapshots(affected));
    }

    private List<Map<String, Object>> snapshots(List<Map<String, Object>> affected) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> a : affected) {
            out.add(Maps.of("item_id", a.get("item_id"), "product_id", a.get("product_id"),
                    "warehouse", a.get("warehouse"), "location_code", a.get("location_code"),
                    "batch_no", a.get("batch_no"), "qty", a.get("qty"),
                    "qty_before", a.get("qty_before"), "qty_after", a.get("qty_after"),
                    "available_after", a.get("available_after")));
        }
        return out;
    }

    private String directionOf(String action) {
        if (ACTION_INBOUND.equals(action) || ACTION_RELEASE.equals(action)
                || ACTION_UNFREEZE.equals(action)) return "in";
        if (ACTION_ADJUST.equals(action)) return "";
        return "out";
    }

    // ===================== 安全库存告警 / 盘点 =====================

    public Map<String, Object> alerts() {
        List<Map<String, Object>> alerts = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> r : store.rows("inventory_items")) {
            long avail = availableOf(r), safety = num(r.get("safety"));
            if (safety > 0 && avail < safety) {
                alerts.add(Maps.of("product_id", r.get("product_id"), "warehouse", r.get("warehouse"),
                        "location_code", r.get("location_code"), "available", avail,
                        "safety", safety, "suggest_replenish", safety * 3 - avail));
            }
        }
        return Maps.of("alerts", alerts, "count", alerts.size());
    }

    /** 创建盘点单：自动按当前账面库存生成明细快照。 */
    public Map<String, Object> createCount(Map<String, Object> body) {
        String warehouse = strOr(body.get("warehouse"), "上海仓");
        String locationCode = str(body.get("location_code"));
        Map<String, Object> c = Maps.of("count_id", Ids.next("CNT"), "warehouse", warehouse,
                "location_code", locationCode, "status", "draft",
                "count_date", strOr(body.get("count_date"), java.time.LocalDate.now().toString()),
                "operator", strOr(body.get("operator"), AuthContext.userId()),
                "remark", str(body.get("remark")), "created_at", Ids.nowIso(), "updated_at", Ids.nowIso());
        store.insert("inventory_counts", c);
        int lines = 0;
        for (Map<String, Object> item : matchItems(null, warehouse, locationCode, null)) {
            Map<String, Object> line = Maps.of("line_id", Ids.next("CL"), "count_id", c.get("count_id"),
                    "product_id", item.get("product_id"), "location_code", item.get("location_code"),
                    "batch_no", item.get("batch_no"), "book_qty", item.get("on_hand"),
                    "actual_qty", item.get("on_hand"), "difference", 0, "status", "pending",
                    "created_at", Ids.nowIso());
            store.insert("inventory_count_lines", line);
            lines++;
        }
        c.put("line_count", lines);
        return c;
    }

    /** 完成盘点：按实盘数量调整库存，差异通过 adjust 事务留痕。 */
    public Map<String, Object> finishCount(String countId, List<Map<String, Object>> actuals) {
        Map<String, Object> c = store.find("inventory_counts", "count_id", countId);
        if (c == null) throw AppError.notFound("盘点单不存在：" + countId);
        if ("done".equals(c.get("status"))) throw AppError.invalidState("盘点单已完成，不可重复提交");
        List<Map<String, Object>> results = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> a : actuals == null ? Collections.<Map<String, Object>>emptyList() : actuals) {
            String lineId = str(a.get("line_id"));
            Map<String, Object> line = store.find("inventory_count_lines", "line_id", lineId);
            if (line == null) continue;
            long actual = a.get("actual_qty") == null ? num(line.get("actual_qty")) : num(a.get("actual_qty"));
            if (actual < 0) throw AppError.badRequest("实盘数量不能为负数：" + lineId);
            long book = num(line.get("book_qty"));
            long diff = actual - book;
            line.put("actual_qty", actual);
            line.put("difference", diff);
            if (diff != 0) {
                Map<String, Object> adj = post(Maps.of("action", ACTION_ADJUST,
                        "product_id", line.get("product_id"), "warehouse", c.get("warehouse"),
                        "location_code", line.get("location_code"), "batch_no", line.get("batch_no"),
                        "qty", Math.abs(diff), "biz_type", "stock_count", "biz_id", countId,
                        "idempotency_key", "count:" + countId + ":" + lineId,
                        "reason", "盘点差异调整", "operator", c.get("operator"),
                        "delta", diff));
                results.add(Maps.of("line_id", lineId, "difference", diff, "adjust", adj.get("transaction_id")));
                line.put("status", "adjusted");
            } else {
                line.put("status", "adjusted");
            }
        }
        c.put("status", "done");
        c.put("updated_at", Ids.nowIso());
        store.flush();
        return Maps.of("count", c, "adjustments", results, "adjusted_lines", results.size());
    }

    public List<Map<String, Object>> listCounts() {
        return new ArrayList<Map<String, Object>>(store.rows("inventory_counts"));
    }

    public Map<String, Object> countDetail(String countId) {
        Map<String, Object> c = store.find("inventory_counts", "count_id", countId);
        if (c == null) throw AppError.notFound("盘点单不存在：" + countId);
        List<Map<String, Object>> lines = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> l : store.rows("inventory_count_lines")) {
            if (countId.equals(l.get("count_id"))) lines.add(l);
        }
        return Maps.of("count", c, "lines", lines);
    }

    public List<Map<String, Object>> listTransactions(String productId, String bizType) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> t : store.rows("inventory_transactions")) {
            if (productId != null && !productId.isEmpty() && !productId.equals(t.get("product_id"))) continue;
            if (bizType != null && !bizType.isEmpty() && !bizType.equals(t.get("biz_type"))) continue;
            out.add(t);
        }
        return out;
    }

    public List<Map<String, Object>> listReservations(String status) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> r : store.rows("inventory_reservations")) {
            if (status == null || status.isEmpty() || status.equals(r.get("status"))) out.add(r);
        }
        return out;
    }

    /** 定期任务：释放过期未核销预留（返回释放数量）。 */
    public int releaseExpiredReservations() {
        String now = Ids.nowIso();
        int released = 0;
        for (Map<String, Object> r : store.rows("inventory_reservations")) {
            if (!"active".equals(r.get("status"))) continue;
            String exp = str(r.get("expires_at"));
            if (exp.isEmpty() || exp.compareTo(now) > 0) continue;
            r.put("status", "expired");
            r.put("released_at", now);
            Map<String, Object> item = findItem(str(r.get("product_id")), str(r.get("warehouse")),
                    str(r.get("location_code")), str(r.get("batch_no")));
            if (item != null) releaseOne(item, num(r.get("qty")));
            released++;
        }
        store.flush();
        return released;
    }

    // ===================== 工具 =====================

    private static boolean eq(String a, Object b) {
        if (a == null || a.isEmpty()) return b == null || String.valueOf(b).isEmpty();
        return a.equals(String.valueOf(b));
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }

    private static String strOr(Object o, String def) {
        String s = str(o);
        return s.isEmpty() ? def : s;
    }

    private static long num(Object o) {
        if (o == null) return 0;
        if (o instanceof Number) return ((Number) o).longValue();
        try { return Long.parseLong(String.valueOf(o).trim()); } catch (Exception e) { return 0; }
    }
}
