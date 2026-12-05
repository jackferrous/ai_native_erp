package com.ainative.erp.hardware;

import java.util.Map;

/**
 * 协议处理器：把"字节级通信"与"设备业务语义"解耦。
 *
 * <p>设备适配器（ScannerAdapter/SensorAdapter/AgvAdapter 等）只处理业务语义，
 * 具体的数据收发交给 ProtocolHandler。新增协议只需实现本接口并在 ProtocolRegistry 注册，
 * 不改动任何设备适配器或业务代码——这是高扩展性的核心。</p>
 *
 * <h3>实现矩阵</h3>
 * <ul>
 *   <li>mock：本地模拟，Demo/测试用；</li>
 *   <li>tcp：Java Socket 长连接，网口扫码枪/PLC 网关常用；</li>
 *   <li>serial：RS-232/485 串口（jSerialComm）；</li>
 *   <li>mqtt：发布订阅，IoT 传感器常用；</li>
 *   <li>http-webhook：设备主动推送，平台被动接收；</li>
 *   <li>modbus-tcp：工业 PLC 标准协议。</li>
 * </ul>
 */
public interface ProtocolHandler {

    /** 协议标识：mock/tcp/serial/mqtt/http-webhook/modbus-tcp。 */
    String protocol();

    /** 用配置初始化处理器（host/port/topic/endpoint 等）。 */
    void configure(Map<String, Object> config);

    /** 打开连接/会话。 */
    boolean open();

    /** 关闭连接/会话。 */
    void close();

    /** 是否可用。 */
    boolean isOpen();

    /** 向设备写一帧/一条消息（命令下发通道）。 */
    Map<String, Object> write(Map<String, Object> frame);

    /** 从设备读一帧/一条消息（返回 null 表示无数据）。 */
    Map<String, Object> read();

    /** 心跳探测。 */
    default boolean ping() {
        return isOpen();
    }
}
