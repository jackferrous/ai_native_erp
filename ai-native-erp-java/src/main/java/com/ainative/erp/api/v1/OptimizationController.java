package com.ainative.erp.api.v1;

import com.ainative.erp.common.Ids;
import com.ainative.erp.common.Maps;
import com.ainative.erp.event.EventBus;
import com.ainative.erp.infra.RecordStore;
import com.ainative.erp.opt.OptimizationCatalog;
import com.ainative.erp.opt.OptimizationService;
import com.ainative.erp.security.PermissionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 50轮优化能力统一 API。
 *
 * <p>/api/v1/opt/modules 返回 86 个能力模块；/api/v1/opt/{module} 提供统一 CRUD；
 * /api/v1/opt/calc/* 提供 ATP、MRP、齐套、OEE、SPC、毛利等可验证计算。</p>
 */
@RestController
@RequestMapping("/api/v1/opt")
public class OptimizationController {

    private static final String PERM = "optimization:module";

    private final RecordStore store;
    private final PermissionService permissionService;
    private final EventBus eventBus;
    private final OptimizationService service;

    public OptimizationController(RecordStore store, PermissionService permissionService,
                                  EventBus eventBus, OptimizationService service) {
        this.store = store;
        this.permissionService = permissionService;
        this.eventBus = eventBus;
        this.service = service;
    }

    @GetMapping("/modules")
    public Map<String, Object> modules() {
        permissionService.require(PERM + ":list");
        List<Map<String, Object>> items = new ArrayList<Map<String, Object>>(OptimizationCatalog.modules());
        return V1Response.ok(Maps.of("items", items, "total", items.size()));
    }

    @GetMapping("/{module}")
    public Map<String, Object> list(@PathVariable String module,
                                    @RequestParam(defaultValue = "1") int page,
                                    @RequestParam(defaultValue = "20") int pageSize,
                                    @RequestParam(required = false) String sortBy,
                                    @RequestParam(required = false) String sortOrder,
                                    @RequestParam(required = false) String keyword) {
        permissionService.require(PERM + ":list");
        Map<String, Object> meta = requireModule(module);
        List<Map<String, Object>> rows = store.rows(module);
        return V1Response.paged(rows, page, pageSize, sortBy, sortOrder, keyword,
                "code", "name", "status", "ref_id", "ref_type");
    }

    @GetMapping("/{module}/{id}")
    public Map<String, Object> get(@PathVariable String module, @PathVariable String id) {
        permissionService.require(PERM + ":list");
        Map<String, Object> meta = requireModule(module);
        Map<String, Object> row = store.find(module, String.valueOf(meta.get("id_field")), id);
        if (row == null) return V1Response.error(V1Response.Code.NOT_FOUND, "记录不存在");
        return V1Response.ok(row);
    }

    @PostMapping("/{module}")
    public ResponseEntity<Map<String, Object>> create(@PathVariable String module,
                                                      @RequestBody Map<String, Object> body) {
        permissionService.require(PERM + ":create");
        Map<String, Object> meta = requireModule(module);
        String idField = String.valueOf(meta.get("id_field"));
        String id = str(body.get(idField));
        if (id.isEmpty()) id = Ids.next(str(meta.get("prefix")));
        body.put(idField, id);
        body.put("round_no", meta.get("round"));
        if (str(body.get("status")).isEmpty()) body.put("status", "正常");
        store.upsert(module, idField, body);
        eventBus.publish("optimization.record.created", Maps.of("module", module, "id", id));
        return ResponseEntity.status(HttpStatus.CREATED).body(V1Response.ok(body));
    }

    @PutMapping("/{module}/{id}")
    public Map<String, Object> update(@PathVariable String module, @PathVariable String id,
                                      @RequestBody Map<String, Object> body) {
        permissionService.require(PERM + ":update");
        Map<String, Object> meta = requireModule(module);
        String idField = String.valueOf(meta.get("id_field"));
        Map<String, Object> existing = store.find(module, idField, id);
        if (existing == null) return V1Response.error(V1Response.Code.NOT_FOUND, "记录不存在");
        existing.putAll(body);
        existing.put(idField, id);
        store.upsert(module, idField, existing);
        eventBus.publish("optimization.record.updated", Maps.of("module", module, "id", id));
        return V1Response.ok(existing);
    }

    @DeleteMapping("/{module}/{id}")
    public Map<String, Object> delete(@PathVariable String module, @PathVariable String id) {
        permissionService.require(PERM + ":delete");
        Map<String, Object> meta = requireModule(module);
        boolean removed = store.remove(module, String.valueOf(meta.get("id_field")), id);
        if (!removed) return V1Response.error(V1Response.Code.NOT_FOUND, "记录不存在");
        eventBus.publish("optimization.record.deleted", Maps.of("module", module, "id", id));
        return V1Response.ok(Maps.of("deleted", true, "id", id));
    }

    @PostMapping("/{module}/batch-status")
    public Map<String, Object> batchStatus(@PathVariable String module, @RequestBody Map<String, Object> body) {
        permissionService.require(PERM + ":update");
        Map<String, Object> meta = requireModule(module);
        String idField = String.valueOf(meta.get("id_field"));
        String status = str(body.get("status"));
        Object idsObj = body.get("ids");
        if (status.isEmpty() || !(idsObj instanceof List)) {
            return V1Response.error(V1Response.Code.BAD_REQUEST, "ids 与 status 必填");
        }
        int count = 0;
        for (Object id : (List<?>) idsObj) {
            Map<String, Object> row = store.find(module, idField, str(id));
            if (row == null) continue;
            row.put("status", status);
            store.upsert(module, idField, row);
            count++;
        }
        return V1Response.ok(Maps.of("updated", count, "status", status));
    }

    @PostMapping("/calc/atp")
    public Map<String, Object> atp(@RequestBody Map<String, Object> body) {
        permissionService.require(PERM + ":list");
        return V1Response.ok(service.calcAtp(body));
    }

    @PostMapping("/calc/mrp")
    public Map<String, Object> mrp(@RequestBody Map<String, Object> body) {
        permissionService.require(PERM + ":list");
        return V1Response.ok(service.calcMrp(body));
    }

    @PostMapping("/calc/kit")
    public Map<String, Object> kit(@RequestBody Map<String, Object> body) {
        permissionService.require(PERM + ":list");
        return V1Response.ok(service.calcKit(body));
    }

    @PostMapping("/calc/oee")
    public Map<String, Object> oee(@RequestBody Map<String, Object> body) {
        permissionService.require(PERM + ":list");
        return V1Response.ok(service.calcOee(body));
    }

    @PostMapping("/calc/spc")
    public Map<String, Object> spc(@RequestBody Map<String, Object> body) {
        permissionService.require(PERM + ":list");
        return V1Response.ok(service.calcSpc(body));
    }

    @PostMapping("/calc/profitability")
    public Map<String, Object> profitability(@RequestBody Map<String, Object> body) {
        permissionService.require(PERM + ":list");
        return V1Response.ok(service.calcProfitability(body));
    }

    private Map<String, Object> requireModule(String module) {
        Map<String, Object> meta = OptimizationCatalog.find(module);
        if (meta == null) throw new IllegalArgumentException("未知优化能力模块: " + module);
        return meta;
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o); }
}
