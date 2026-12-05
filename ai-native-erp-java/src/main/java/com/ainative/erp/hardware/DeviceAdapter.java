package com.ainative.erp.hardware;

import com.ainative.erp.common.Maps;

import java.util.Map;

/**
 * 硬件设备适配器接口（业界标准能力模型）。
 *
 * <p>真实设备（串口/TCP/MQTT/Modbus）与模拟设备都实现此接口，上层业务只依赖抽象，
 * 切换协议不改业务代码。Java 8 default 方法保证历史适配器源码兼容。</p>
 *
 * <h3>能力分层</h3>
 * <ul>
 *   <li>连接生命周期：connect / disconnect / reconnect / isConnected；</li>
 *   <li>数据读写：read（采集）/ command（命令下发，可选能力）；</li>
 *   <li>可观测性：heartbeat（心跳）/ health（健康度）/ getStatus（状态快照）；</li>
 *   <li>配置治理：validateConfig（接入前配置校验，返回错误信息）。</li>
 * </ul>
 */
public interface DeviceAdapter {

    String getDeviceId();

    String getType();

    String getProtocol();

    /** 建立连接。 */
    boolean connect();

    /** 断开连接。 */
    void disconnect();

    boolean isConnected();

    /** 采集一次数据，返回结构化读数。 */
    Map<String, Object> read();

    /** 状态快照（供设备台账展示）。 */
    Map<String, Object> getStatus();

    // ---------- 以下为 v4.1 新增能力，default 保证兼容 ----------

    /** 心跳探测：返回 true 表示设备存活。默认用连接状态近似。 */
    default boolean heartbeat() {
        return isConnected();
    }

    /** 健康度：online / degraded / offline。 */
    default String health() {
        return isConnected() ? "online" : "offline";
    }

    /**
     * 命令下发：默认不支持，返回 not_supported。
     * 支持命令的设备（AGV/PLC/RFID）覆写此方法。
     */
    default Map<String, Object> command(String command, Map<String, Object> params) {
        return Maps.of("ok", false, "error", "not_supported", "device_id", getDeviceId());
    }

    /** 是否支持命令下发（能力声明，供 API 目录展示）。 */
    default boolean supportsCommand() {
        return false;
    }

    /** 配置校验：返回 null 表示合法，否则返回错误描述。 */
    default String validateConfig(Map<String, Object> config) {
        return null;
    }

    /** 自动重连：默认断开后重连一次。 */
    default boolean reconnect() {
        disconnect();
        return connect();
    }
}
