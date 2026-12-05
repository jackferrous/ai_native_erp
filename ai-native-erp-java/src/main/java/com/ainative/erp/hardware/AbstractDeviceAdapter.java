package com.ainative.erp.hardware;

import com.ainative.erp.common.Maps;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 设备适配器抽象基类：封装连接生命周期、心跳、重连、健康度与幂等统计。
 *
 * <p>具体设备适配器（传感器/扫码/AGV/PLC/RFID）继承本类，只需实现
 * {@link #doRead()} 与可选的 {@link #doCommand(String, Map)}，不再重复实现连接与可观测性逻辑。</p>
 */
public abstract class AbstractDeviceAdapter implements DeviceAdapter {

    protected final String deviceId;
    protected final String type;
    protected final String protocol;
    protected final String location;
    /** 结构化设备配置（extra.config），驱动协议处理器。 */
    protected final Map<String, Object> config;
    /** 协议处理器：组合而非继承，切换协议不改设备逻辑。 */
    protected final ProtocolHandler handler;

    private volatile boolean connected = false;
    private final AtomicLong lastHeartbeat = new AtomicLong(0);
    private final AtomicInteger errorCount = new AtomicInteger(0);
    private final AtomicInteger reconnectCount = new AtomicInteger(0);
    private final AtomicInteger eventSeq = new AtomicInteger(0);

    protected AbstractDeviceAdapter(String deviceId, String type, String protocol, String location,
                                    Map<String, Object> config) {
        this.deviceId = deviceId;
        this.type = type;
        this.protocol = protocol == null || protocol.isEmpty() ? "mock" : protocol;
        this.location = location == null ? "" : location;
        this.config = config == null ? Maps.of() : config;
        this.handler = ProtocolRegistry.create(this.protocol);
        this.handler.configure(this.config);
    }

    @Override public String getDeviceId() { return deviceId; }
    @Override public String getType() { return type; }
    @Override public String getProtocol() { return protocol; }

    @Override
    public boolean connect() {
        boolean ok = handler.open();
        connected = ok;
        if (ok) {
            lastHeartbeat.set(System.currentTimeMillis());
        } else {
            errorCount.incrementAndGet();
        }
        return ok;
    }

    @Override
    public void disconnect() {
        handler.close();
        connected = false;
    }

    @Override public boolean isConnected() { return connected && handler.isOpen(); }

    @Override
    public boolean reconnect() {
        disconnect();
        reconnectCount.incrementAndGet();
        return connect();
    }

    @Override
    public boolean heartbeat() {
        boolean ok = isConnected() && handler.ping();
        if (ok) {
            lastHeartbeat.set(System.currentTimeMillis());
        } else {
            errorCount.incrementAndGet();
            connected = false;
        }
        return ok;
    }

    @Override
    public String health() {
        if (!isConnected()) return "offline";
        long idle = System.currentTimeMillis() - lastHeartbeat.get();
        if (idle > 60_000) return "degraded";
        return "online";
    }

    @Override
    public Map<String, Object> read() {
        // 优先读取协议层上报帧；无帧时由设备自身生成（传感器模拟采样等）
        Map<String, Object> frame = handler.read();
        Map<String, Object> data = frame == null ? doRead() : doReadFromFrame(frame);
        if (data == null) data = doRead();
        eventSeq.incrementAndGet();
        return data;
    }

    /** 设备自身产生读数（模拟采样/内部状态）。 */
    protected abstract Map<String, Object> doRead();

    /** 把协议帧翻译为业务读数；默认透传加设备标识。 */
    protected Map<String, Object> doReadFromFrame(Map<String, Object> frame) {
        Map<String, Object> data = new java.util.LinkedHashMap<String, Object>(frame);
        data.put("device_id", deviceId);
        data.put("station", location);
        data.put("sampled_at", com.ainative.erp.common.Ids.nowIso());
        return data;
    }

    @Override
    public Map<String, Object> command(String command, Map<String, Object> params) {
        if (!supportsCommand()) {
            return Maps.of("ok", false, "error", "not_supported", "device_id", deviceId);
        }
        Map<String, Object> result = doCommand(command, params);
        if (Boolean.TRUE.equals(result.get("ok"))) {
            try { handler.write(Maps.of("command", command, "payload", result.getOrDefault("wire", command))); }
            catch (Exception ignored) { }
        }
        return result;
    }

    /** 设备特有命令逻辑；不支持命令的设备无需覆写。 */
    protected Map<String, Object> doCommand(String command, Map<String, Object> params) {
        return Maps.of("ok", false, "error", "not_supported", "device_id", deviceId);
    }

    @Override
    public Map<String, Object> getStatus() {
        Map<String, Object> status = Maps.of("device_id", deviceId, "type", type, "protocol", protocol,
                "location", location, "connected", isConnected(), "status", health(),
                "last_heartbeat", lastHeartbeat.get(), "error_count", errorCount.get(),
                "reconnect_count", reconnectCount.get(), "event_seq", eventSeq.get(),
                "supports_command", supportsCommand());
        fillStatus(status);
        return status;
    }

    /** 子类补充自身状态字段。 */
    protected void fillStatus(Map<String, Object> status) { }

    /** 生成设备事件幂等键：deviceId + 序号，保证同一事件不重复处理。 */
    protected String eventIdempotencyKey() {
        return deviceId + ":evt:" + eventSeq.get();
    }

    protected Map<String, Object> cfg() { return config; }

    protected String cfgStr(String key, String def) {
        Object v = config.get(key);
        return v == null || String.valueOf(v).isEmpty() ? def : String.valueOf(v);
    }

    protected double cfgNum(String key, double def) {
        Object v = config.get(key);
        if (v == null) return def;
        try { return Double.parseDouble(String.valueOf(v)); } catch (Exception e) { return def; }
    }
}
