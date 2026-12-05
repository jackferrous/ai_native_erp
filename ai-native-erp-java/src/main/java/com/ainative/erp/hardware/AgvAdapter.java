package com.ainative.erp.hardware;

import com.ainative.erp.common.Maps;

import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * AGV / 运输车适配器：物流自动化核心设备。
 *
 * <p>支持命令：moveTo（前往目标点）、pickUp（取货）、dropOff（卸货）、
 * charge（回充）、stop（急停）、status（状态查询）。</p>
 *
 * <p>状态机：idle 待命 → moving 运输中 → loading 装卸 → charging 充电 → fault 故障。</p>
 */
public class AgvAdapter extends AbstractDeviceAdapter {

    private final AtomicReference<String> state = new AtomicReference<String>("idle");
    private final AtomicReference<String> task = new AtomicReference<String>("");
    private final AtomicReference<double[]> position = new AtomicReference<double[]>(new double[]{0, 0});

    public AgvAdapter(String deviceId, String protocol, String location, Map<String, Object> config) {
        super(deviceId, "agv", protocol, location, config);
    }

    @Override
    public boolean supportsCommand() { return true; }

    @Override
    protected Map<String, Object> doRead() {
        double[] p = position.get();
        return Maps.of("device_id", deviceId, "state", state.get(), "task", task.get(),
                "x", p[0], "y", p[1], "battery", batteryLevel(),
                "sampled_at", com.ainative.erp.common.Ids.nowIso(), "idem_key", eventIdempotencyKey());
    }

    @Override
    protected Map<String, Object> doCommand(String command, Map<String, Object> params) {
        Map<String, Object> p = params == null ? Maps.of() : params;
        if ("moveTo".equals(command)) {
            String target = String.valueOf(p.getOrDefault("target", ""));
            double x = toDouble(p.get("x")), y = toDouble(p.get("y"));
            state.set("moving");
            task.set("moveTo:" + target);
            position.set(new double[]{x, y});
            return Maps.of("ok", true, "device_id", deviceId, "state", state.get(), "target", target,
                    "wire", "GOTO," + x + "," + y);
        }
        if ("pickUp".equals(command) || "dropOff".equals(command)) {
            state.set("loading");
            task.set(command + ":" + p.getOrDefault("station", ""));
            return Maps.of("ok", true, "device_id", deviceId, "state", state.get(), "task", task.get(),
                    "wire", command.toUpperCase());
        }
        if ("charge".equals(command)) {
            state.set("charging");
            task.set("charging");
            return Maps.of("ok", true, "device_id", deviceId, "state", "charging", "wire", "CHARGE");
        }
        if ("stop".equals(command)) {
            state.set("idle");
            task.set("");
            return Maps.of("ok", true, "device_id", deviceId, "state", "idle", "wire", "STOP");
        }
        if ("status".equals(command)) {
            return Maps.of("ok", true, "device_id", deviceId, "state", state.get(), "task", task.get());
        }
        return Maps.of("ok", false, "error", "unknown_command:" + command, "device_id", deviceId);
    }

    @Override
    public String validateConfig(Map<String, Object> config) {
        if (!ProtocolRegistry.supports(String.valueOf(config.getOrDefault("protocol", "mock")))) {
            return "不支持的协议";
        }
        return null;
    }

    @Override
    protected void fillStatus(Map<String, Object> status) {
        status.put("state", state.get());
        status.put("task", task.get());
        double[] p = position.get();
        status.put("x", p[0]);
        status.put("y", p[1]);
        status.put("battery", batteryLevel());
    }

    private int batteryLevel() {
        return 60 + Math.abs((int) (System.currentTimeMillis() / 1000) % 40);
    }

    private static double toDouble(Object o) {
        if (o == null) return 0;
        try { return Double.parseDouble(String.valueOf(o)); } catch (Exception e) { return 0; }
    }
}
