package com.ainative.erp.hardware;

import com.ainative.erp.common.Maps;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * PLC 适配器：工业控制设备（Modbus TCP / OPC UA 抽象）。
 *
 * <p>支持命令：readRegister（读寄存器）、writeRegister（写寄存器）、
 * startLine（启动产线）、stopLine（停机）、setSpeed（调速）。</p>
 *
 * <p>寄存器空间用内存 Map 模拟；真实接入时通过 modbus-tcp ProtocolHandler
 * 读写保持寄存器（见《硬件接入文档》Modbus 帧说明）。</p>
 */
public class PlcAdapter extends AbstractDeviceAdapter {

    private final Map<String, Object> registers = new ConcurrentHashMap<String, Object>();
    private volatile String lineState = "stopped";

    public PlcAdapter(String deviceId, String protocol, String location, Map<String, Object> config) {
        super(deviceId, "plc", protocol, location, config);
        registers.put("temperature", 25.0);
        registers.put("speed", 0);
        registers.put("counter", 0);
    }

    @Override public boolean supportsCommand() { return true; }

    @Override
    protected Map<String, Object> doRead() {
        Map<String, Object> snapshot = new LinkedHashMap<String, Object>(registers);
        snapshot.put("device_id", deviceId);
        snapshot.put("line_state", lineState);
        snapshot.put("sampled_at", com.ainative.erp.common.Ids.nowIso());
        snapshot.put("idem_key", eventIdempotencyKey());
        return snapshot;
    }

    @Override
    protected Map<String, Object> doCommand(String command, Map<String, Object> params) {
        Map<String, Object> p = params == null ? Maps.of() : params;
        if ("readRegister".equals(command)) {
            String addr = String.valueOf(p.getOrDefault("address", "temperature"));
            return Maps.of("ok", true, "device_id", deviceId, "address", addr, "value", registers.get(addr));
        }
        if ("writeRegister".equals(command)) {
            String addr = String.valueOf(p.getOrDefault("address", ""));
            if (addr.isEmpty()) return Maps.of("ok", false, "error", "address_required");
            registers.put(addr, p.get("value"));
            return Maps.of("ok", true, "device_id", deviceId, "address", addr, "value", p.get("value"));
        }
        if ("startLine".equals(command)) {
            lineState = "running";
            registers.put("speed", p.getOrDefault("speed", 100));
            return Maps.of("ok", true, "device_id", deviceId, "line_state", lineState,
                    "wire", "START:" + registers.get("speed"));
        }
        if ("stopLine".equals(command)) {
            lineState = "stopped";
            registers.put("speed", 0);
            return Maps.of("ok", true, "device_id", deviceId, "line_state", lineState, "wire", "STOP");
        }
        if ("setSpeed".equals(command)) {
            registers.put("speed", p.getOrDefault("speed", 0));
            return Maps.of("ok", true, "device_id", deviceId, "speed", registers.get("speed"),
                    "wire", "SPEED:" + registers.get("speed"));
        }
        return Maps.of("ok", false, "error", "unknown_command:" + command, "device_id", deviceId);
    }

    @Override
    protected void fillStatus(Map<String, Object> status) {
        status.put("line_state", lineState);
        status.put("registers", new LinkedHashMap<String, Object>(registers));
    }
}
