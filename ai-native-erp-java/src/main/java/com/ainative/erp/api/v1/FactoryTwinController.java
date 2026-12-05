package com.ainative.erp.api.v1;

import com.ainative.erp.factory.FactoryTwinService;
import com.ainative.erp.security.PermissionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 数字孪生工厂 API。
 *
 * <p>一次请求返回产线 + 工位设备状态 + 传感器读数 + 告警 + 产量/OEE 看板，
 * 供 3D 工厂场景实时着色、数据面板与工位下钻使用。</p>
 */
@RestController
@RequestMapping("/api/v1/factory")
public class FactoryTwinController {

    private final FactoryTwinService twin;
    private final PermissionService permissionService;

    public FactoryTwinController(FactoryTwinService twin, PermissionService permissionService) {
        this.twin = twin;
        this.permissionService = permissionService;
    }

    /** 全厂/指定产线数字孪生快照。lines 为逗号分隔的 pipeline_id。 */
    @GetMapping("/twin")
    public Map<String, Object> twin(@RequestParam(required = false) String lines) {
        permissionService.require("mes:dashboard:list");
        return V1Response.ok(twin.snapshot(lines));
    }

    /** 设备事件时间轴（历史回放）。deviceId 为空返回全部，limit 默认 50。 */
    @GetMapping("/twin/events")
    public Map<String, Object> events(@RequestParam(required = false) String deviceId,
                                      @RequestParam(defaultValue = "50") int limit) {
        permissionService.require("mes:dashboard:list");
        return V1Response.ok(twin.events(deviceId, limit));
    }
}
