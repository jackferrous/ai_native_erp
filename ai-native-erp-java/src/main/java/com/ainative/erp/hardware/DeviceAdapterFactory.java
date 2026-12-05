package com.ainative.erp.hardware;

import com.ainative.erp.common.Maps;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 设备适配器工厂（数据驱动注册表）。
 *
 * <p>消除 HardwareService 中的 if-else 硬编码：新增设备类型只需实现 DeviceAdapter
 * 并在此 register 一次，业务代码零改动。同时作为"能力目录"对外暴露支持的类型/协议/命令。</p>
 */
@Component
public class DeviceAdapterFactory {

    public interface Creator {
        DeviceAdapter create(String deviceId, String protocol, String location, Map<String, Object> config);
    }

    private final Map<String, Creator> creators = new LinkedHashMap<String, Creator>();
    private final Map<String, Map<String, Object>> capabilities = new LinkedHashMap<String, Map<String, Object>>();

    public DeviceAdapterFactory() {
        register("scanner", caps("扫码设备", "识别类",
                new String[]{"mock", "tcp", "serial"}, new String[]{"read"}),
                (id, p, loc, cfg) -> new ScannerAdapter(id, p, loc, cfg));
        register("sensor", caps("传感器", "传感类",
                new String[]{"mock", "mqtt", "modbus-tcp"}, new String[]{"read", "heartbeat"}),
                (id, p, loc, cfg) -> new SensorAdapter(id, p, loc,
                        cfg.get("station") == null ? "" : String.valueOf(cfg.get("station")),
                        cfg.get("metric") == null ? "temperature" : String.valueOf(cfg.get("metric")), cfg));
        register("agv", caps("AGV运输车", "运输类",
                new String[]{"mock", "tcp", "mqtt"}, new String[]{"read", "heartbeat", "command"}),
                (id, p, loc, cfg) -> new AgvAdapter(id, p, loc, cfg));
        register("plc", caps("PLC控制器", "控制类",
                new String[]{"mock", "modbus-tcp", "opc-ua"}, new String[]{"read", "heartbeat", "command"}),
                (id, p, loc, cfg) -> new PlcAdapter(id, p, loc, cfg));
        register("rfid", caps("RFID读写器", "识别类",
                new String[]{"mock", "tcp"}, new String[]{"read", "command"}),
                (id, p, loc, cfg) -> new RfidAdapter(id, p, loc, cfg));
    }

    private static Map<String, Object> caps(String name, String category, String[] protocols, String[] abilities) {
        return Maps.of("name", name, "category", category,
                "protocols", new ArrayList<String>(java.util.Arrays.asList(protocols)),
                "capabilities", new ArrayList<String>(java.util.Arrays.asList(abilities)));
    }

    public synchronized void register(String type, Map<String, Object> capability, Creator creator) {
        creators.put(type, creator);
        capabilities.put(type, capability);
    }

    /** 创建适配器：type 未注册时回退到 sensor（兼容历史未知类型数据）。 */
    public DeviceAdapter create(String type, String deviceId, String protocol, String location,
                                Map<String, Object> config) {
        Creator c = creators.get(type);
        if (c == null) {
            c = creators.get("sensor");
        }
        return c.create(deviceId, protocol, location, config == null ? Maps.of() : config);
    }

    public boolean supports(String type) {
        return creators.containsKey(type);
    }

    /** 设备能力目录（供前端/文档展示）。 */
    public Map<String, Object> catalog() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Map<String, Object>> e : capabilities.entrySet()) {
            Map<String, Object> item = new LinkedHashMap<String, Object>(e.getValue());
            item.put("type", e.getKey());
            out.put(e.getKey(), item);
        }
        return Maps.of("device_types", out, "protocols", ProtocolRegistry.catalog().get("protocols"));
    }

    public List<String> types() {
        return new ArrayList<String>(creators.keySet());
    }
}
