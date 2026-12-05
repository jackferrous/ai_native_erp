package com.ainative.erp.hardware;

import com.ainative.erp.hardware.protocol.MockProtocolHandler;
import com.ainative.erp.hardware.protocol.TcpProtocolHandler;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 协议处理器注册表：协议名 → 处理器工厂。
 * 新增协议只需 register 一次，全系统可用（高扩展性）。
 */
public final class ProtocolRegistry {

    private static final Map<String, Factory> REGISTRY = new LinkedHashMap<String, Factory>();

    public interface Factory {
        ProtocolHandler create();
    }

    static {
        register("mock", MockProtocolHandler::new);
        register("tcp", TcpProtocolHandler::new);
        // 串口/MQTT/Modbus/OPC UA 的接入模板见《硬件接入文档》，可按同方式注册实现。
    }

    public static synchronized void register(String protocol, Factory factory) {
        REGISTRY.put(protocol, factory);
    }

    public static ProtocolHandler create(String protocol) {
        Factory f = REGISTRY.get(protocol == null ? "mock" : protocol);
        if (f == null) throw new IllegalArgumentException("不支持的协议：" + protocol);
        return f.create();
    }

    public static boolean supports(String protocol) {
        return REGISTRY.containsKey(protocol);
    }

    public static Map<String, Object> catalog() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("protocols", new java.util.ArrayList<String>(REGISTRY.keySet()));
        return out;
    }

    private ProtocolRegistry() {}
}
