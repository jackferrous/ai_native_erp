package com.ainative.erp.hardware;

import com.ainative.erp.common.Maps;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * RFID 读写器适配器：资产/物料标签识别，区别于条码（可写、可批量）。
 *
 * <p>支持命令：readTag（读标签）、writeTag（写标签）、inventory（盘点标签）。</p>
 */
public class RfidAdapter extends AbstractDeviceAdapter {

    private final AtomicReference<String> lastTag = new AtomicReference<String>("");
    private final AtomicInteger readCount = new AtomicInteger(0);
    private final Map<String, String> tagStore = new java.util.concurrent.ConcurrentHashMap<String, String>();

    public RfidAdapter(String deviceId, String protocol, String location, Map<String, Object> config) {
        super(deviceId, "rfid", protocol, location, config);
    }

    @Override public boolean supportsCommand() { return true; }

    @Override
    protected Map<String, Object> doRead() {
        String tag = lastTag.get();
        if (tag.isEmpty()) tag = "E2801170000001";
        return Maps.of("device_id", deviceId, "epc", tag, "data", tagStore.get(tag),
                "sampled_at", com.ainative.erp.common.Ids.nowIso(), "idem_key", eventIdempotencyKey());
    }

    @Override
    protected Map<String, Object> doCommand(String command, Map<String, Object> params) {
        Map<String, Object> p = params == null ? Maps.of() : params;
        if ("readTag".equals(command)) {
            String epc = String.valueOf(p.getOrDefault("epc", lastTag.get()));
            lastTag.set(epc);
            readCount.incrementAndGet();
            return Maps.of("ok", true, "device_id", deviceId, "epc", epc, "data", tagStore.get(epc));
        }
        if ("writeTag".equals(command)) {
            String epc = String.valueOf(p.getOrDefault("epc", ""));
            if (epc.isEmpty()) return Maps.of("ok", false, "error", "epc_required");
            tagStore.put(epc, String.valueOf(p.getOrDefault("data", "")));
            lastTag.set(epc);
            return Maps.of("ok", true, "device_id", deviceId, "epc", epc, "data", p.getOrDefault("data", ""));
        }
        if ("inventory".equals(command)) {
            return Maps.of("ok", true, "device_id", deviceId, "tags",
                    new java.util.ArrayList<String>(tagStore.keySet()));
        }
        return Maps.of("ok", false, "error", "unknown_command:" + command, "device_id", deviceId);
    }

    @Override
    protected void fillStatus(Map<String, Object> status) {
        status.put("last_tag", lastTag.get());
        status.put("read_count", readCount.get());
        status.put("tag_count", tagStore.size());
    }
}
