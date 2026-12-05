package com.ainative.erp.hardware.protocol;

import com.ainative.erp.common.Maps;
import com.ainative.erp.hardware.ProtocolHandler;

import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * 模拟协议处理器：Demo/测试用，内存队列模拟设备收发。
 * 支持写入若干预设响应帧，read() 依次返回（用于模拟扫码/传感器数据）。
 */
public class MockProtocolHandler implements ProtocolHandler {

    private final ConcurrentLinkedQueue<Map<String, Object>> inbound =
            new ConcurrentLinkedQueue<Map<String, Object>>();
    private volatile boolean open = false;

    @Override public String protocol() { return "mock"; }

    @Override public void configure(Map<String, Object> config) {
        // mock 无需外部连接参数
    }

    @Override public boolean open() { open = true; return true; }

    @Override public void close() { open = false; }

    @Override public boolean isOpen() { return open; }

    @Override
    public Map<String, Object> write(Map<String, Object> frame) {
        if (!open) return Maps.of("ok", false, "error", "handler_closed");
        // 模拟回显：把写入内容作为设备应答入队
        inbound.add(Maps.of("echo", frame, "ts", System.currentTimeMillis()));
        return Maps.of("ok", true, "protocol", "mock", "echo", frame);
    }

    @Override
    public Map<String, Object> read() {
        return inbound.poll();
    }

    @Override public boolean ping() { return open; }

    /** 供模拟器注入一帧设备上报数据。 */
    public void push(Map<String, Object> frame) {
        if (open) inbound.add(frame);
    }
}
