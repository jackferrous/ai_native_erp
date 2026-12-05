package com.ainative.erp.hardware.protocol;

import com.ainative.erp.common.Maps;
import com.ainative.erp.hardware.ProtocolHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.Charset;
import java.util.Map;

/**
 * TCP Socket 协议处理器（真实可操作）：网口扫码枪、PLC 网关、串口服务器常用。
 *
 * <p>配置参数：host（必填）、port（必填）、charset（默认 UTF-8）、
 * timeout_ms（默认 3000）、framing（line=按行 / raw=单帧）。</p>
 *
 * <p>read() 按行读取一帧并解析为 Map：若内容是 key=value&key2=value2 形式则拆成字段，
 * 否则放入 raw 字段，由上层设备适配器进一步解析。</p>
 */
public class TcpProtocolHandler implements ProtocolHandler {

    private static final Logger log = LoggerFactory.getLogger(TcpProtocolHandler.class);

    private String host;
    private int port;
    private Charset charset = Charset.forName("UTF-8");
    private int timeoutMs = 3000;
    private Socket socket;
    private BufferedReader reader;
    private BufferedWriter writer;

    @Override public String protocol() { return "tcp"; }

    @Override
    public void configure(Map<String, Object> config) {
        this.host = config.get("host") == null ? "" : String.valueOf(config.get("host"));
        this.port = config.get("port") == null ? 0 : Integer.parseInt(String.valueOf(config.get("port")));
        String cs = config.get("charset") == null ? "UTF-8" : String.valueOf(config.get("charset"));
        this.charset = Charset.forName(cs);
        if (config.get("timeout_ms") != null) {
            this.timeoutMs = Integer.parseInt(String.valueOf(config.get("timeout_ms")));
        }
    }

    @Override
    public boolean open() {
        if (host == null || host.isEmpty() || port <= 0) {
            log.warn("TCP 配置不完整：host={}, port={}", host, port);
            return false;
        }
        try {
            socket = new Socket();
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            socket.setSoTimeout(timeoutMs);
            reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), charset));
            writer = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), charset));
            log.info("TCP 连接成功：{}:{}", host, port);
            return true;
        } catch (Exception e) {
            log.warn("TCP 连接失败：{}:{} - {}", host, port, e.getMessage());
            close();
            return false;
        }
    }

    @Override
    public void close() {
        try { if (reader != null) reader.close(); } catch (Exception ignored) { }
        try { if (writer != null) writer.close(); } catch (Exception ignored) { }
        try { if (socket != null) socket.close(); } catch (Exception ignored) { }
        reader = null; writer = null; socket = null;
    }

    @Override public boolean isOpen() { return socket != null && socket.isConnected() && !socket.isClosed(); }

    @Override
    public Map<String, Object> write(Map<String, Object> frame) {
        if (!isOpen()) return Maps.of("ok", false, "error", "not_connected");
        try {
            String payload = frame.get("payload") == null
                    ? String.valueOf(frame.getOrDefault("command", "")) : String.valueOf(frame.get("payload"));
            writer.write(payload);
            writer.newLine();
            writer.flush();
            return Maps.of("ok", true, "protocol", "tcp", "bytes", payload.length());
        } catch (Exception e) {
            log.warn("TCP 写失败：{}", e.getMessage());
            return Maps.of("ok", false, "error", e.getMessage());
        }
    }

    @Override
    public Map<String, Object> read() {
        if (!isOpen()) return null;
        try {
            String line = reader.readLine();
            if (line == null || line.trim().isEmpty()) return null;
            return parseFrame(line.trim());
        } catch (java.net.SocketTimeoutException e) {
            return null; // 无数据，正常轮询
        } catch (Exception e) {
            log.warn("TCP 读失败：{}", e.getMessage());
            close();
            return null;
        }
    }

    @Override public boolean ping() { return isOpen(); }

    /** 解析设备上报帧：key=value&k2=v2 拆字段，否则放 raw。 */
    private Map<String, Object> parseFrame(String line) {
        Map<String, Object> frame = Maps.of("raw", line, "protocol", "tcp", "ts", System.currentTimeMillis());
        if (line.contains("=")) {
            for (String pair : line.split("&")) {
                int idx = pair.indexOf('=');
                if (idx > 0) frame.put(pair.substring(0, idx), pair.substring(idx + 1));
            }
        }
        return frame;
    }
}
