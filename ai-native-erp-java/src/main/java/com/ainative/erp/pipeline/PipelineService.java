package com.ainative.erp.pipeline;

import com.ainative.erp.common.AppError;
import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.infra.RecordStore;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 流水线管理服务：自定义流水线（工位/工序/流转规则），
 * 3D 组件组装（从物料库拖入组件，保存布局 JSON），与生产工单联动。
 */
@Service
public class PipelineService {
    private final RecordStore store;

    public PipelineService(RecordStore store) {
        this.store = store;
    }

    public List<Map<String, Object>> list() {
        return new ArrayList<Map<String, Object>>(store.rows("pipelines"));
    }

    public Map<String, Object> get(String pipelineId) {
        Map<String, Object> p = store.find("pipelines", "pipeline_id", pipelineId);
        if (p == null) throw AppError.notFound("流水线不存在：" + pipelineId);
        return p;
    }

    /** 创建/更新流水线。components 为 3D 组件组装布局。 */
    public Map<String, Object> save(Map<String, Object> body) {
        String id = body.get("pipeline_id") == null ? Ids.next("PL") : String.valueOf(body.get("pipeline_id"));
        Map<String, Object> p = new LinkedHashMap<String, Object>();
        p.put("pipeline_id", id);
        p.put("name", str(body.get("name"), "未命名流水线"));
        p.put("description", str(body.get("description"), ""));
        p.put("status", str(body.get("status"), "draft"));
        // 每天工作小时（默认8），排产时用于把日产量换算为小时产能
        Object wh = body.get("work_hours");
        double workHours = 8.0;
        if (wh instanceof Number && ((Number) wh).doubleValue() > 0) workHours = ((Number) wh).doubleValue();
        else if (wh != null && !String.valueOf(wh).isEmpty()) {
            try { double v = Double.parseDouble(String.valueOf(wh)); if (v > 0) workHours = v; } catch (NumberFormatException ignored) { }
        }
        p.put("work_hours", workHours);
        p.put("stations", body.get("stations") == null ? new ArrayList<Map<String, Object>>() : body.get("stations"));
        p.put("components", body.get("components") == null ? new ArrayList<Map<String, Object>>() : body.get("components"));
        p.put("layout", body.get("layout") == null ? Maps.of("grid", 20, "width", 40, "depth", 12) : body.get("layout"));
        p.put("created_at", body.get("created_at") == null ? Ids.nowIso() : body.get("created_at"));
        p.put("updated_at", Ids.nowIso());
        store.upsert("pipelines", "pipeline_id", p);
        return p;
    }

    /**
     * 删除流水线：存在生产工单或设备绑定时拒绝，避免留下孤儿引用；
     * 仅级联清理「产品-产线」关联，因为该关联可由主数据重新维护。
     */
    public boolean delete(String pipelineId) {
        get(pipelineId);
        List<String> refs = new ArrayList<String>();
        for (Map<String, Object> wo : store.rows("work_orders")) {
            if (pipelineId.equals(str(wo.get("pipeline_id"), ""))) {
                refs.add("生产工单 " + str(wo.get("workorder_id"), ""));
            }
        }
        for (Map<String, Object> d : store.rows("devices")) {
            if (pipelineId.equals(str(d.get("pipeline_id"), ""))) {
                refs.add("设备 " + str(d.get("device_id"), ""));
            }
        }
        if (!refs.isEmpty()) {
            throw AppError.invalidState("流水线已被引用，不能删除：" + String.join("、", refs));
        }
        for (Map<String, Object> pp : new ArrayList<Map<String, Object>>(store.rows("product_pipelines"))) {
            if (pipelineId.equals(str(pp.get("pipeline_id"), ""))) {
                store.remove("product_pipelines", "id", String.valueOf(pp.get("id")));
            }
        }
        return store.remove("pipelines", "pipeline_id", pipelineId);
    }

    /** 上线/下线流水线。 */
    public Map<String, Object> changeStatus(String pipelineId, String status) {
        Map<String, Object> p = get(pipelineId);
        p.put("status", status);
        p.put("updated_at", Ids.nowIso());
        store.upsert("pipelines", "pipeline_id", p);
        return Maps.of("pipeline_id", pipelineId, "status", status);
    }

    /** 3D 组件库：可用于组装流水线的组件定义。 */
    public List<Map<String, Object>> componentLibrary() {
        List<Map<String, Object>> lib = new ArrayList<Map<String, Object>>();
        lib.add(comp("conveyor", "传送带", "conveyor", "#5b8def", 3, 1, 1));
        lib.add(comp("robot_arm", "机械臂", "robot_arm", "#f5a623", 1, 2, 1));
        lib.add(comp("feeder", "上料机", "feeder", "#7ed321", 2, 1.5, 2));
        lib.add(comp("injection", "注塑机", "injection", "#bd10e0", 2, 2, 2));
        lib.add(comp("vision", "视觉质检", "vision", "#50e3c2", 1, 1.5, 1));
        lib.add(comp("packer", "包装机", "packer", "#f8e71c", 2, 1.5, 1.5));
        lib.add(comp("warehouse", "仓储货架", "warehouse", "#4a90d9", 2, 3, 1));
        lib.add(comp("sensor", "传感器", "sensor", "#ff5a5f", 0.5, 1, 0.5));
        lib.add(comp("worker", "工人", "worker", "#9b9b9b", 0.6, 1.7, 0.6));
        lib.add(comp("agv", "AGV小车", "agv", "#00b8d9", 1, 0.5, 1));
        return lib;
    }

    private Map<String, Object> comp(String key, String name, String type, String color, double w, double h, double d) {
        return Maps.of("key", key, "name", name, "type", type, "color", color,
                "size", Maps.of("w", w, "h", h, "d", d));
    }

    private static String str(Object o, String def) {
        return o == null ? def : String.valueOf(o);
    }
}
