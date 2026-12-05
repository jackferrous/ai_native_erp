package com.ainative.erp.hardware;

import com.ainative.erp.common.Maps;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 传感器适配器：监测温度/震动/计数/湿度/压力，超阈值告警。
 * 支持配置化阈值（config.threshold）、指标类型（config.metric），协议由 ProtocolHandler 驱动。
 */
public class SensorAdapter extends AbstractDeviceAdapter {

    private volatile double currentValue = 0;
    private final AtomicInteger alertCount = new AtomicInteger(0);
    private final String station;
    private final String metric;
    private final double threshold;

    public SensorAdapter(String deviceId, String protocol, String location, String station, String metric) {
        this(deviceId, protocol, location, station, metric, Maps.of());
    }

    public SensorAdapter(String deviceId, String protocol, String location, String station, String metric,
                         Map<String, Object> config) {
        super(deviceId, "sensor", protocol, location, config);
        this.station = station == null ? "" : station;
        this.metric = config.containsKey("metric") ? cfgStr("metric", metric) : (metric == null ? "temperature" : metric);
        this.threshold = cfgNum("threshold", defaultThreshold(this.metric));
    }

    @Override
    protected Map<String, Object> doRead() {
        double v;
        if ("temperature".equals(metric)) {
            v = 40 + ThreadLocalRandom.current().nextDouble() * 40;      // 40~80 ℃
        } else if ("vibration".equals(metric)) {
            v = ThreadLocalRandom.current().nextDouble() * 5;            // 0~5 mm/s
        } else if ("humidity".equals(metric)) {
            v = 30 + ThreadLocalRandom.current().nextDouble() * 50;      // 30~80 %RH
        } else if ("pressure".equals(metric)) {
            v = 80 + ThreadLocalRandom.current().nextDouble() * 40;      // 80~120 kPa
        } else if ("counter".equals(metric)) {
            v = ThreadLocalRandom.current().nextInt(0, 100);             // pcs
        } else {
            v = ThreadLocalRandom.current().nextDouble() * 100;
        }
        currentValue = Math.round(v * 100) / 100.0;
        boolean alert = currentValue > threshold;
        if (alert) alertCount.incrementAndGet();
        return Maps.of("device_id", deviceId, "station", station, "metric", metric,
                "value", currentValue, "unit", unit(), "threshold", threshold, "alert", alert,
                "sampled_at", com.ainative.erp.common.Ids.nowIso(), "idem_key", eventIdempotencyKey());
    }

    @Override
    public String validateConfig(Map<String, Object> config) {
        String m = String.valueOf(config.getOrDefault("metric", metric));
        if (!java.util.Arrays.asList("temperature", "vibration", "humidity", "pressure", "counter").contains(m)) {
            return "不支持的传感器指标：" + m;
        }
        return null;
    }

    @Override
    protected void fillStatus(Map<String, Object> status) {
        status.put("metric", metric);
        status.put("station", station);
        status.put("current_value", currentValue);
        status.put("threshold", threshold);
        status.put("alert_count", alertCount.get());
    }

    private String unit() {
        if ("temperature".equals(metric)) return "℃";
        if ("vibration".equals(metric)) return "mm/s";
        if ("humidity".equals(metric)) return "%RH";
        if ("pressure".equals(metric)) return "kPa";
        if ("counter".equals(metric)) return "pcs";
        return "";
    }

    private static double defaultThreshold(String metric) {
        if ("temperature".equals(metric)) return 70;
        if ("vibration".equals(metric)) return 3.5;
        if ("humidity".equals(metric)) return 75;
        if ("pressure".equals(metric)) return 110;
        return 100;
    }
}
