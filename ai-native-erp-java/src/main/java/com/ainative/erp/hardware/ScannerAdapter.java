package com.ainative.erp.hardware;

import com.ainative.erp.common.Maps;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 扫码设备适配器：支持扫码枪上报条码，解析为出入库事务。
 *
 * <p>条码格式：产品ID|数量|方向（如 P001|300|in）。真实设备通过 tcp 协议
 * 从网口扫码枪读取帧；mock 协议用 simulateScan 注入。支持配置化格式分隔符。</p>
 */
public class ScannerAdapter extends AbstractDeviceAdapter {

    private final AtomicReference<String> lastScan = new AtomicReference<String>("");
    private final AtomicInteger scanCount = new AtomicInteger(0);
    private final String separator;

    public ScannerAdapter(String deviceId, String protocol, String location) {
        this(deviceId, protocol, location, Maps.of());
    }

    public ScannerAdapter(String deviceId, String protocol, String location, Map<String, Object> config) {
        super(deviceId, "scanner", protocol, location, config);
        this.separator = cfgStr("separator", "\\|");
    }

    /** 解析条码为结构化出入库数据。 */
    public Map<String, Object> simulateScan(String code) {
        String[] parts = code.split(separator);
        String productId = parts.length > 0 ? parts[0] : code;
        int qty = parts.length > 1 ? parseInt(parts[1], 1) : 1;
        String direction = parts.length > 2 ? parts[2] : "in";
        String batchNo = parts.length > 3 ? parts[3] : "";
        lastScan.set(code);
        scanCount.incrementAndGet();
        return Maps.of("device_id", deviceId, "product_id", productId, "qty", qty,
                "direction", direction, "batch_no", batchNo, "raw_code", code,
                "scanned_at", com.ainative.erp.common.Ids.nowIso(), "idem_key", eventIdempotencyKey());
    }

    @Override
    protected Map<String, Object> doRead() {
        String code = lastScan.get();
        if (code.isEmpty()) code = "P001|1|in";
        return simulateScan(code);
    }

    @Override
    protected Map<String, Object> doReadFromFrame(Map<String, Object> frame) {
        String raw = frame.get("raw") == null ? String.valueOf(frame.getOrDefault("code", "")) : String.valueOf(frame.get("raw"));
        if (raw.isEmpty()) return doRead();
        return simulateScan(raw);
    }

    @Override
    protected void fillStatus(Map<String, Object> status) {
        status.put("scan_count", scanCount.get());
        status.put("last_scan", lastScan.get());
    }

    private static int parseInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
    }
}
