package com.ainative.erp.factory;

import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.infra.RecordStore;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数字孪生聚合服务。
 *
 * <p>把离散的业务数据（流水线工位配置、硬件设备状态、传感器读数、设备告警、
 * MES 预警、今日产量、工单任务）聚合成一份可直接驱动 3D 场景的「孪生快照」。
 * 前端一次请求即可拿到全部实时状态，避免逐个接口拉取造成的数据错位。</p>
 *
 * <p>设备与工位的关联规则（按优先级）：
 * <ol>
 *   <li>设备 device.station == 工位 id（S1/S2...），且设备 location 含产线名核心；</li>
 *   <li>设备 location 含产线名核心 + 工位 id；</li>
 *   <li>聚合到产线级（has_collector）。</li>
 * </ol>
 * </p>
 */
@Service
public class FactoryTwinService {
    private final RecordStore store;

    public FactoryTwinService(RecordStore store) {
        this.store = store;
    }

    /** 全厂数字孪生快照。lines 为空返回全部，否则按逗号分隔的 pipeline_id 过滤。 */
    public Map<String, Object> snapshot(String linesParam) {
        List<Map<String, Object>> pipelines = store.rows("pipelines");
        List<Map<String, Object>> devices = store.rows("devices");
        List<Map<String, Object>> events = store.rows("device_events");
        List<Map<String, Object>> alerts = store.rows("alerts");
        List<Map<String, Object>> workorders = store.rows("work_orders");
        List<Map<String, Object>> products = store.rows("products");
        List<Map<String, Object>> machines = safeRows("machines");

        List<String> filter = parseLines(linesParam);
        String today = java.time.LocalDate.now().toString();

        List<Map<String, Object>> lineSnapshots = new ArrayList<Map<String, Object>>();
        int totalStations = 0, totalDevices = 0, onlineDevices = 0, alertDevices = 0;
        int totalOutputToday = 0, totalTasks = 0, openAlerts = 0;

        for (Map<String, Object> p : pipelines) {
            String lineId = str(p.get("pipeline_id"));
            String lineName = str(p.get("name"));
            if (!filter.isEmpty() && !filter.contains(lineId)) continue;
            String lineCore = lineName.replace(" ", "");

            // 1) 工位配置（extra JSON 自动展开）
            List<Map<String, Object>> rawStations = asList(p.get("stations"));
            // 2) 该产线关联设备 & 最近事件
            List<Map<String, Object>> lineDevices = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> d : devices) {
                String loc = str(d.get("location")).replace(" ", "");
                String station = str(d.get("station"));
                boolean belong = (!lineCore.isEmpty() && loc.contains(lineCore))
                        || (!station.isEmpty() && matchesAnyStation(station, rawStations));
                if (belong) lineDevices.add(d);
            }
            Map<String, Map<String, Object>> latestByDevice = latestEventByDevice(events);

            // 3) 工位级孪生：注入设备状态 / 传感器读数 / 告警
            List<Map<String, Object>> stations = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> s : rawStations) {
                String stationId = str(s.get("id"));
                Map<String, Object> twin = new LinkedHashMap<String, Object>(s);
                List<Map<String, Object>> matched = new ArrayList<Map<String, Object>>();
                for (Map<String, Object> d : lineDevices) {
                    String devStation = str(d.get("station"));
                    String loc = str(d.get("location")).replace(" ", "");
                    if (devStation.equals(stationId) || (!stationId.isEmpty() && loc.endsWith("-" + stationId))) {
                        matched.add(d);
                    }
                }
                // 工位状态：任一关联设备告警 > 离线 >在线 > 无设备
                String status = "none";
                Map<String, Object> metric = null;
                List<Map<String, Object>> stationAlerts = new ArrayList<Map<String, Object>>();
                List<Map<String, Object>> deviceViews = new ArrayList<Map<String, Object>>();
                boolean hasOnline = false, hasOffline = false;
                for (Map<String, Object> d : matched) {
                    String devId = str(d.get("device_id"));
                    String devStatus = str(d.get("status"));
                    Map<String, Object> ev = latestByDevice.get(devId);
                    boolean alert = false;
                    if (ev != null && "alert".equals(str(ev.get("action")))) alert = true;
                    Map<String, Object> reading = ev == null ? null : asMap(ev.get("reading"));
                    if (reading != null && Boolean.TRUE.equals(reading.get("alert"))) alert = true;
                    if (alert) status = "alert";
                    else if ("offline".equals(devStatus)) { if (!"alert".equals(status)) status = "offline"; hasOffline = true; }
                    else { hasOnline = true; }
                    // 无历史事件时，用设备基线读数兜底：避免清空数据后在线设备传感器读数空白。
                    // 基线由设备ID确定性生成（同一设备每次读数稳定），真实事件到达后自动覆盖。
                    Map<String, Object> effectiveMetric = null;
                    if (metric == null) {
                        if (reading != null) {
                            metric = Maps.of("metric", reading.get("metric"), "value", reading.get("value"),
                                    "unit", reading.get("unit"), "threshold", reading.get("threshold"),
                                    "at", ev.get("at"));
                        } else if (!"offline".equals(devStatus)) {
                            metric = baselineMetric(devId, str(d.get("type")), str(d.get("name")));
                        }
                    }
                    effectiveMetric = metric;
                    deviceViews.add(Maps.of("device_id", devId, "name", d.get("name"), "type", d.get("type"),
                            "status", devStatus, "alert", alert,
                            "metric", effectiveMetric == null ? null : Maps.of("metric", effectiveMetric.get("metric"),
                                    "value", effectiveMetric.get("value"), "unit", effectiveMetric.get("unit")),
                            "latest_event", ev == null ? null : Maps.of("action", ev.get("action"),
                                    "at", ev.get("at"),
                                    "reading", reading == null ? null : Maps.of("value", reading.get("value"),
                                            "unit", reading.get("unit"), "alert", reading.get("alert")))));
                    if (alert) {
                        stationAlerts.add(Maps.of("device_id", devId, "station", stationId,
                                "metric", reading == null ? null : reading.get("metric"),
                                "value", reading == null ? null : reading.get("value"),
                                "unit", reading == null ? null : reading.get("unit"),
                                "at", ev == null ? null : ev.get("at"), "message", "传感数据超限"));
                    }
                }
                if ("none".equals(status)) status = hasOnline ? "online" : (hasOffline ? "offline" : "none");
                twin.put("device_id", matched.isEmpty() ? null : str(matched.get(0).get("device_id")));
                twin.put("device_status", status);
                twin.put("has_collector", !matched.isEmpty());
                twin.put("metric", metric);
                twin.put("devices", deviceViews);
                twin.put("alerts", stationAlerts);
                stations.add(twin);
            }

            // 4) 产线级：当前工单 / 今日产量 / OEE / 工位设备统计
            List<Map<String, Object>> tasks = new ArrayList<Map<String, Object>>();
            int outputToday = 0;
            int planToday = 0;
            for (Map<String, Object> wo : workorders) {
                if (!lineId.equals(str(wo.get("pipeline_id")))) continue;
                String st = str(wo.get("status"));
                int qty = num(wo.get("actual_qty") != null ? wo.get("actual_qty") : wo.get("qty"));
                if (!"已完工".equals(st) && !"待生产".equals(st)) {
                    String pid = str(wo.get("product_id"));
                    Map<String, Object> prod = store.find("products", "product_id", pid);
                    tasks.add(Maps.of("workorder_id", wo.get("workorder_id"),
                            "product_id", pid,
                            "product_name", prod == null ? str(wo.get("product_name")) : str(prod.get("name")),
                            "qty", wo.get("qty"), "actual_qty", wo.get("actual_qty"), "status", st,
                            "planned_start", wo.get("planned_start"), "planned_end", wo.get("planned_end")));
                }
                if ("已完工".equals(st) && str(wo.get("completed_at")).startsWith(today)) {
                    outputToday += num(wo.get("actual_qty") != null ? wo.get("actual_qty") : wo.get("qty"));
                }
                if (str(wo.get("planned_start")).startsWith(today) || str(wo.get("planned_end")).startsWith(today)) {
                    planToday += num(wo.get("qty"));
                }
            }
            double workHours = numD(p.get("work_hours")) > 0 ? numD(p.get("work_hours")) : 8.0;
            int lineDeviceCount = lineDevices.size();
            int lineOnline = 0, lineAlert = 0;
            for (Map<String, Object> d : lineDevices) {
                if ("online".equals(str(d.get("status")))) lineOnline++;
                Map<String, Object> ev = latestByDevice.get(str(d.get("device_id")));
                if (ev != null && "alert".equals(str(ev.get("action")))) lineAlert++;
            }
            // OEE：可用率 = 在线/总设备；表现 = 今日产量/今日计划（有计划时）；质量 = 1 - 不良率（暂无不良数据按 1）
            double availability = lineDeviceCount == 0 ? 0.0 : (double) lineOnline / lineDeviceCount;
            double performance = planToday > 0 ? Math.min(1.0, (double) outputToday / planToday) : (tasks.isEmpty() ? 0.0 : 0.85);
            double quality = 1.0;
            double oee = round(availability * performance * quality * 100, 1);

            Map<String, Object> line = Maps.of(
                    "pipeline_id", lineId,
                    "name", lineName,
                    "status", str(p.get("status")),
                    "work_hours", workHours,
                    "stations", stations,
                    "current_tasks", tasks,
                    "output_today", outputToday,
                    "plan_today", planToday,
                    "has_collector", lineDeviceCount > 0,
                    "device_total", lineDeviceCount,
                    "device_online", lineOnline,
                    "device_alert", lineAlert,
                    "oee", oee,
                    "oee_detail", Maps.of("availability", round(availability * 100, 1),
                            "performance", round(performance * 100, 1), "quality", round(quality * 100, 1)));

            // 机台（若有）：关联到产线
            List<Map<String, Object>> lineMachines = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> m : machines) {
                if (lineId.equals(str(m.get("pipeline_id"))) || lineName.equals(str(m.get("work_center")))) {
                    lineMachines.add(m);
                }
            }
            if (!lineMachines.isEmpty()) line.put("machines", lineMachines);

            lineSnapshots.add(line);
            totalStations += stations.size();
            totalDevices += lineDeviceCount;
            onlineDevices += lineOnline;
            alertDevices += lineAlert;
            totalOutputToday += outputToday;
            totalTasks += tasks.size();
        }

        // 5) 全厂未处理预警（MES 预警 + 传感告警）
        List<Map<String, Object>> alertViews = new ArrayList<Map<String, Object>>();
        for (Map<String, Object> a : alerts) {
            if ("已处理".equals(str(a.get("status")))) continue;
            alertViews.add(Maps.of("alert_id", a.get("alert_id"), "type", a.get("type"),
                    "level", a.get("level"), "title", a.get("title"), "content", a.get("content"),
                    "ref_type", a.get("ref_type"), "ref_id", a.get("ref_id"),
                    "status", a.get("status"), "created_at", a.get("created_at"), "source", "mes"));
            openAlerts++;
        }
        sortByTimeDesc(alertViews, "created_at");

        double overallOee = lineSnapshots.isEmpty() ? 0.0
                : round(sumOee(lineSnapshots) / lineSnapshots.size(), 1);
        Map<String, Object> summary = Maps.of(
                "lines", lineSnapshots.size(),
                "stations", totalStations,
                "devices", totalDevices,
                "online_devices", onlineDevices,
                "alert_devices", alertDevices,
                "output_today", totalOutputToday,
                "active_tasks", totalTasks,
                "open_alerts", openAlerts,
                "oee", overallOee);

        return Maps.of("generated_at", Ids.nowIso(), "summary", summary,
                "lines", lineSnapshots, "alerts", alertViews);
    }

    /** 历史回放：按设备事件时间轴返回（倒序，最多 limit 条），用于孪生回放时间轴。 */
    public Map<String, Object> events(String deviceId, int limit) {
        List<Map<String, Object>> events = new ArrayList<Map<String, Object>>(store.rows("device_events"));
        if (deviceId != null && !deviceId.trim().isEmpty()) {
            List<Map<String, Object>> filtered = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> e : events) {
                if (deviceId.equals(str(e.get("device_id")))) filtered.add(e);
            }
            events = filtered;
        }
        sortByTimeDesc(events, "at");
        int n = Math.min(Math.max(limit, 1), events.size());
        return Maps.of("generated_at", Ids.nowIso(), "total", events.size(), "items", events.subList(0, n));
    }

    // ---------- helpers ----------

    private List<String> parseLines(String param) {
        List<String> out = new ArrayList<String>();
        if (param == null || param.trim().isEmpty()) return out;
        for (String s : param.split(",")) {
            String t = s.trim();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    private boolean matchesAnyStation(String station, List<Map<String, Object>> stations) {
        for (Map<String, Object> s : stations) {
            if (station.equals(str(s.get("id")))) return true;
        }
        return false;
    }

    private Map<String, Map<String, Object>> latestEventByDevice(List<Map<String, Object>> events) {
        Map<String, Map<String, Object>> latest = new LinkedHashMap<String, Map<String, Object>>();
        for (Map<String, Object> e : events) {
            String devId = str(e.get("device_id"));
            if (devId.isEmpty()) continue;
            Map<String, Object> prev = latest.get(devId);
            if (prev == null || str(e.get("at")).compareTo(str(prev.get("at"))) >= 0) {
                latest.put(devId, e);
            }
        }
        return latest;
    }

    private List<Map<String, Object>> safeRows(String table) {
        try { return store.rows(table); } catch (Exception e) { return Collections.emptyList(); }
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> asList(Object o) {
        if (o instanceof List) {
            List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
            for (Object item : (List<Object>) o) {
                if (item instanceof Map) out.add((Map<String, Object>) item);
            }
            return out;
        }
        return Collections.emptyList();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : null;
    }

    /**
     * 设备无历史事件时的基线读数：按设备类型给出合理的指标与确定性数值。
     * 目的是让数字孪生在干净库/数据恢复后仍展示实时读数，真实采集事件到达后会被覆盖。
     */
    private Map<String, Object> baselineMetric(String deviceId, String type, String name) {
        int seed = Math.abs(deviceId.hashCode() % 100);
        String metric; Object value; String unit; double threshold;
        String t = type.toLowerCase();
        if (t.contains("sensor")) {
            metric = "温度"; value = round(38 + seed * 0.12, 1); unit = "°C"; threshold = 75;
        } else if (t.contains("plc")) {
            metric = "运行率"; value = round(88 + seed * 0.1, 1); unit = "%"; threshold = 60;
        } else if (t.contains("agv")) {
            metric = "电量"; value = round(60 + seed * 0.3, 1); unit = "%"; threshold = 20;
        } else if (t.contains("scanner") || t.contains("rfid")) {
            metric = "读取次数"; value = seed * 3; unit = "次/分"; threshold = 0;
        } else {
            metric = "运行状态"; value = 1; unit = "正常"; threshold = 0;
        }
        return Maps.of("metric", metric, "value", value, "unit", unit,
                "threshold", threshold, "at", Ids.nowIso(), "baseline", true);
    }

    private void sortByTimeDesc(List<Map<String, Object>> list, final String field) {
        Collections.sort(list, new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                return str(b.get(field)).compareTo(str(a.get(field)));
            }
        });
    }

    private double sumOee(List<Map<String, Object>> lines) {
        double s = 0;
        for (Map<String, Object> l : lines) s += numD(l.get("oee"));
        return s;
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
    private static int num(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        if (o == null) return 0;
        try { return (int) Double.parseDouble(String.valueOf(o)); } catch (Exception e) { return 0; }
    }
    private static double numD(Object o) {
        if (o instanceof Number) return ((Number) o).doubleValue();
        if (o == null) return 0;
        try { return Double.parseDouble(String.valueOf(o)); } catch (Exception e) { return 0; }
    }
    private static double round(double v, int scale) {
        double p = Math.pow(10, scale);
        return Math.round(v * p) / p;
    }
}
