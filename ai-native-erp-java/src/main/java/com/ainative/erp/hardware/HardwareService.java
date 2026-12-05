package com.ainative.erp.hardware;

import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.domain.DomainService;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.infra.RecordStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 硬件接入服务（高可用架构）。
 *
 * <p>职责：设备注册/生命周期、适配器工厂调度、心跳监测、命令下发、事件幂等落账。
 * 所有硬件事件进入领域事件总线并参与数据飞轮统计。</p>
 *
 * <h3>高可用特性</h3>
 * <ul>
 *   <li>数据驱动：DeviceAdapterFactory 注册表替代 if-else；</li>
 *   <li>事件幂等：processed key 去重，重复上报不重复触发库存动作；</li>
 *   <li>健康监测：heartbeat + health，失败自动重连（reconnect）；</li>
 *   <li>命令通道：command() 统一下发并落 device_commands 记录，ACK 回填；</li>
 *   <li>结构化配置：config 存于 extra.config，校验后再接入。</li>
 * </ul>
 */
@Service
public class HardwareService {

    private static final Logger log = LoggerFactory.getLogger(HardwareService.class);

    private final RecordStore store;
    private final EventBus bus;
    private final DomainService domain;
    private final DeviceAdapterFactory factory;
    private final Map<String, DeviceAdapter> adapters = new ConcurrentHashMap<String, DeviceAdapter>();

    public HardwareService(RecordStore store, EventBus bus, DomainService domain, DeviceAdapterFactory factory) {
        this.store = store;
        this.bus = bus;
        this.domain = domain;
        this.factory = factory;
        initAdapters();
    }

    private void initAdapters() {
        ensureAdapters();
    }

    /** 适配器与 devices 表同步（种子数据可能晚于本服务初始化）。 */
    private void ensureAdapters() {
        for (Map<String, Object> d : store.rows("devices")) {
            String id = String.valueOf(d.get("device_id"));
            if (!adapters.containsKey(id)) registerAdapter(d);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> deviceConfig(Map<String, Object> d) {
        Object cfg = d.get("config");
        if (cfg instanceof Map) return (Map<String, Object>) cfg;
        // 兼容旧数据：把 station/metric 等字段作为配置
        Map<String, Object> c = Maps.of();
        if (d.get("station") != null) c.put("station", d.get("station"));
        return c;
    }

    private void registerAdapter(Map<String, Object> d) {
        String id = String.valueOf(d.get("device_id"));
        String type = String.valueOf(d.getOrDefault("type", "sensor"));
        String protocol = String.valueOf(d.getOrDefault("protocol", "mock"));
        String location = d.get("location") == null ? "" : String.valueOf(d.get("location"));
        Map<String, Object> config = deviceConfig(d);
        DeviceAdapter adapter = factory.create(type, id, protocol, location, config);
        String cfgError = adapter.validateConfig(config);
        if (cfgError != null) {
            log.warn("设备 {} 配置校验未通过：{}（仍以降级模式注册）", id, cfgError);
        }
        adapter.connect();
        adapters.put(id, adapter);
        upsertDeviceType(type);
    }

    /** 首次见到某类型时，把能力目录写入 device_types 表（数据驱动自描述）。 */
    private void upsertDeviceType(String type) {
        if (store.find("device_types", "code", type) != null) return;
        Map<String, Object> catalog = factory.catalog();
        @SuppressWarnings("unchecked")
        Map<String, Object> info = (Map<String, Object>) ((Map<String, Object>) catalog.get("device_types")).get(type);
        if (info == null) return;
        store.insert("device_types", Maps.of("type_id", Ids.next("DT"), "code", type,
                "name", info.get("name"), "category", info.get("category"),
                "protocols", info.get("protocols"), "capabilities", info.get("capabilities"),
                "description", "自动生成（设备首次注册）", "created_at", Ids.nowIso()));
    }

    // ===================== 设备注册与管理 =====================

    /** 注册/更新设备：配置校验 → 创建适配器 → 落库。 */
    public Map<String, Object> registerDevice(Map<String, Object> body) {
        String id = str(body.get("device_id"));
        if (id.isEmpty()) id = Ids.next("DEV");
        String type = strOr(body.get("type"), "sensor");
        if (!factory.supports(type)) throw AppError.badRequest("不支持的设备类型：" + type + "，支持：" + factory.types());
        String protocol = strOr(body.get("protocol"), "mock");
        if (!ProtocolRegistry.supports(protocol)) throw AppError.badRequest("不支持的协议：" + protocol);

        Map<String, Object> config = new LinkedHashMap<String, Object>();
        Object cfg = body.get("config");
        if (cfg instanceof Map) config.putAll((Map<String, Object>) cfg);

        String location = strOr(body.get("location"), "");
        Map<String, Object> existing = store.find("devices", "device_id", id);
        Map<String, Object> d = existing == null ? Maps.of() : existing;
        d.put("device_id", id);
        d.put("type", type);
        d.put("name", strOr(body.get("name"), String.valueOf(d.getOrDefault("name", id))));
        d.put("location", location);
        d.put("protocol", protocol);
        d.put("station", strOr(body.get("station"), ""));
        d.put("config", config);

        DeviceAdapter probe = factory.create(type, id, protocol, location, config);
        String cfgError = probe.validateConfig(config);
        if (cfgError != null) throw AppError.badRequest("设备配置校验失败：" + cfgError);

        if (existing == null) {
            d.put("status", "offline");
            d.put("created_at", Ids.nowIso());
            store.insert("devices", d);
        } else {
            d.put("updated_at", Ids.nowIso());
            store.flush();
        }
        adapters.remove(id);
        registerAdapter(d);
        return statusOf(id); // 返回最新状态
    }

    public List<Map<String, Object>> listDevices() {
        ensureAdapters();
        List<Map<String, Object>> result = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> d : store.rows("devices")) {
            result.add(statusOf(String.valueOf(d.get("device_id"))));
        }
        return result;
    }

    public Map<String, Object> deviceStatus(String deviceId) {
        ensureAdapters();
        if (!adapters.containsKey(deviceId)) throw AppError.notFound("设备不存在：" + deviceId);
        return statusOf(deviceId);
    }

    private Map<String, Object> statusOf(String id) {
        DeviceAdapter a = adapters.get(id);
        Map<String, Object> d = store.find("devices", "device_id", id);
        Map<String, Object> status = a == null
                ? Maps.of("device_id", id, "status", "offline", "connected", false)
                : new LinkedHashMap<String, Object>(a.getStatus());
        if (d != null) {
            status.put("name", d.get("name"));
            status.put("location", d.getOrDefault("location", a == null ? "" : a.getProtocol()));
            status.put("type", d.getOrDefault("type", a == null ? "" : a.getType()));
            status.put("protocol", d.getOrDefault("protocol", a == null ? "" : a.getProtocol()));
            if (d.get("config") != null) status.put("config", d.get("config"));
        }
        return status;
    }

    // ===================== 心跳 / 重连 / 命令 =====================

    /** 单设备心跳探测，记录心跳并更新在线状态。 */
    public Map<String, Object> heartbeat(String deviceId) {
        ensureAdapters();
        DeviceAdapter a = adapters.get(deviceId);
        if (a == null) throw AppError.notFound("设备不存在：" + deviceId);
        boolean ok = a.heartbeat();
        Map<String, Object> hb = Maps.of("heartbeat_id", Ids.next("HB"), "device_id", deviceId,
                "status", a.health(), "latency_ms", 1, "metrics", a.getStatus(), "occurred_at", Ids.nowIso());
        store.insert("device_heartbeats", hb);
        Map<String, Object> d = store.find("devices", "device_id", deviceId);
        if (d != null) { d.put("status", a.health()); d.put("updated_at", Ids.nowIso()); store.flush(); }
        // 失败自动重连
        if (!ok && a.health().equals("offline")) {
            log.info("设备 {} 心跳失败，尝试自动重连", deviceId);
            a.reconnect();
        }
        return Maps.of("device_id", deviceId, "alive", ok, "health", a.health(), "heartbeat", hb);
    }

    /** 批量心跳（运维tick）。 */
    public Map<String, Object> heartbeatAll() {
        ensureAdapters();
        List<Map<String, Object>> results = new ArrayList<Map<String, Object>>();
        int online = 0;
        for (String id : adapters.keySet()) {
            Map<String, Object> r = heartbeat(id);
            results.add(r);
            if (Boolean.TRUE.equals(r.get("alive"))) online++;
        }
        return Maps.of("devices", results, "total", results.size(), "online", online);
    }

    /** 命令下发：校验能力 → 落命令记录 → 调适配器 → 回填结果。 */
    public Map<String, Object> sendCommand(String deviceId, String command, Map<String, Object> params) {
        ensureAdapters();
        DeviceAdapter a = adapters.get(deviceId);
        if (a == null) throw AppError.notFound("设备不存在：" + deviceId);
        if (!a.supportsCommand()) throw AppError.badRequest("设备不支持命令下发：" + deviceId + "/" + a.getType());
        String cmdId = Ids.next("CMD");
        Map<String, Object> rec = Maps.of("command_id", cmdId, "device_id", deviceId, "command", command,
                "params", params == null ? Maps.of() : params,
                "priority", strOr(params == null ? null : params.get("priority"), "normal"),
                "status", "pending", "issued_at", Ids.nowIso(), "created_at", Ids.nowIso());
        store.insert("device_commands", rec);
        Map<String, Object> result;
        try {
            result = a.command(command, params);
            boolean ok = Boolean.TRUE.equals(result.get("ok"));
            rec.put("status", ok ? "acked" : "failed");
            rec.put("result", result);
            rec.put("acked_at", Ids.nowIso());
            if (!ok) rec.put("error", str(result.get("error")));
        } catch (Exception e) {
            rec.put("status", "failed");
            rec.put("error", e.getMessage());
            result = Maps.of("ok", false, "error", e.getMessage());
        }
        store.flush();
        bus.publish("hardware.command", Maps.of("device_id", deviceId, "command", command,
                "command_id", cmdId, "status", rec.get("status")));
        bus.dispatchAll();
        return Maps.of("command_id", cmdId, "result", result, "status", rec.get("status"));
    }

    public List<Map<String, Object>> listCommands(String deviceId) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> c : store.rows("device_commands")) {
            if (deviceId == null || deviceId.isEmpty() || deviceId.equals(c.get("device_id"))) out.add(c);
        }
        return out;
    }

    public List<Map<String, Object>> listHeartbeats(String deviceId) {
        List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> h : store.rows("device_heartbeats")) {
            if (deviceId == null || deviceId.isEmpty() || deviceId.equals(h.get("device_id"))) out.add(h);
        }
        return out;
    }

    /** 设备能力目录（供前端动态渲染操作按钮）。 */
    public Map<String, Object> capabilityCatalog() {
        return factory.catalog();
    }

    // ===================== 事件处理（幂等） =====================

    /** 幂等检查：同一 deviceId + code 的扫码事件只处理一次。 */
    private boolean alreadyProcessed(String key) {
        for (Map<String, Object> e : store.rows("device_events")) {
            if (key.equals(e.get("event_id"))) return true;
        }
        return false;
    }

    /** 扫码触发出入库：解析 → 调用标准化库存事务 → 记录硬件事件（幂等）。 */
    public Map<String, Object> scan(String deviceId, String code) {
        ensureAdapters();
        DeviceAdapter a = adapters.get(deviceId);
        if (a == null) throw AppError.notFound("设备不存在：" + deviceId);
        if (!"scanner".equals(a.getType())) throw AppError.badRequest("设备不是扫码机：" + deviceId);

        String evtKey = "SCAN:" + deviceId + ":" + code + ":" + java.time.LocalDate.now();
        if (alreadyProcessed(evtKey)) {
            return Maps.of("idempotent_hit", true, "event_id", evtKey, "message", "重复扫码已忽略");
        }

        Map<String, Object> parsed = ((ScannerAdapter) a).simulateScan(code);
        String productId = String.valueOf(parsed.get("product_id"));
        int qty = ((Number) parsed.get("qty")).intValue();
        String direction = String.valueOf(parsed.get("direction"));
        String batchNo = String.valueOf(parsed.getOrDefault("batch_no", ""));

        String action = "out".equals(direction) ? "deduct" : "inbound";
        Map<String, Object> inv = domain.inventory(action, productId, null, qty, deviceId);

        Map<String, Object> event = Maps.of("event_id", evtKey, "device_id", deviceId,
                "device_type", "scanner", "action", "scan", "code", code, "parsed", parsed,
                "inventory", Maps.of("action", action, "before", inv.get("before"), "after", inv.get("after")),
                "at", Ids.nowIso());
        store.insert("device_events", event);
        bus.publish("hardware.scan", Maps.of("device_id", deviceId, "product_id", productId,
                "qty", qty, "direction", direction, "batch_no", batchNo));

        domain.recordFlywheel("logistics", evtKey, Maps.of("device_id", deviceId, "product_id", productId,
                "qty", qty, "direction", direction, "date", java.time.LocalDate.now().toString()));
        bus.dispatchAll();
        return Maps.of("scan", parsed, "inventory", inv, "event", event);
    }

    /** 传感器采样一次，超限产生告警事件。 */
    public Map<String, Object> sample(String deviceId) {
        ensureAdapters();
        DeviceAdapter a = adapters.get(deviceId);
        if (a == null) throw AppError.notFound("设备不存在：" + deviceId);
        if (!"sensor".equals(a.getType())) throw AppError.badRequest("设备不是传感器：" + deviceId);
        Map<String, Object> reading = a.read();
        boolean alert = Boolean.TRUE.equals(reading.get("alert"));

        String evtId = Ids.next("HE");
        Map<String, Object> event = Maps.of("event_id", evtId, "device_id", deviceId,
                "device_type", "sensor", "action", alert ? "alert" : "sample", "reading", reading, "at", Ids.nowIso());
        store.insert("device_events", event);
        if (alert) {
            bus.publish("hardware.sensor.alert", Maps.of("device_id", deviceId,
                    "station", reading.get("station"), "metric", reading.get("metric"), "value", reading.get("value")));
        }
        bus.dispatchAll();
        return Maps.of("reading", reading, "event", event);
    }

    /** 通用设备读取（AGV/PLC/RFID 等）。 */
    public Map<String, Object> read(String deviceId) {
        ensureAdapters();
        DeviceAdapter a = adapters.get(deviceId);
        if (a == null) throw AppError.notFound("设备不存在：" + deviceId);
        Map<String, Object> reading = a.read();
        Map<String, Object> event = Maps.of("event_id", Ids.next("HE"), "device_id", deviceId,
                "device_type", a.getType(), "action", "read", "reading", reading, "at", Ids.nowIso());
        store.insert("device_events", event);
        return Maps.of("reading", reading, "event", event);
    }

    /** 批量采样所有传感器（模拟器 tick）。 */
    public Map<String, Object> tickAll() {
        ensureAdapters();
        List<Map<String, Object>> results = new ArrayList<Map<String, Object>>();
        int alerts = 0;
        for (Map.Entry<String, DeviceAdapter> e : adapters.entrySet()) {
            if ("sensor".equals(e.getValue().getType())) {
                Map<String, Object> r = sample(e.getKey());
                results.add(r);
                if (Boolean.TRUE.equals(((Map<?, ?>) r.get("reading")).get("alert"))) alerts++;
            }
        }
        return Maps.of("samples", results, "count", results.size(), "alerts", alerts);
    }

    public List<Map<String, Object>> listDeviceEvents() {
        return new ArrayList<Map<String, Object>>(store.rows("device_events"));
    }

    public List<Map<String, Object>> listDeviceTypes() {
        return new ArrayList<Map<String, Object>>(store.rows("device_types"));
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
    private static String strOr(Object o, String def) {
        String s = str(o);
        return s.isEmpty() ? def : s;
    }
}
