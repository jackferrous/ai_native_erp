package com.ainative.erp.api.v1;

import com.ainative.erp.common.AppError;
import com.ainative.erp.api.v1.ManufacturingGateController;
import com.ainative.erp.api.v1.OptimizationController;
import com.ainative.erp.api.v1.ScanController;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

/** 仅作用于 /api/v1 控制器的异常映射，旧 /api 保持原有响应格式。 */
@RestControllerAdvice(assignableTypes = {ApiV1Controller.class, ManufacturingGateController.class, OptimizationController.class, ScanController.class})
@Order(Ordered.HIGHEST_PRECEDENCE)
public class V1ExceptionHandler {

    @ExceptionHandler(AppError.class)
    public ResponseEntity<Map<String, Object>> handleAppError(AppError e) {
        return ResponseEntity.status(e.getStatus())
                .body(V1Response.error(v1Code(e.getCode()), e.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleIllegalArgument(IllegalArgumentException e) {
        return ResponseEntity.badRequest()
                .body(V1Response.error(V1Response.Code.BAD_REQUEST, e.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleException(Exception e) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(V1Response.error(V1Response.Code.INTERNAL,
                        e.getMessage() == null ? "内部错误" : e.getMessage()));
    }

    private static String v1Code(String legacy) {
        if ("BAD_REQUEST".equals(legacy)) return V1Response.Code.BAD_REQUEST;
        if ("NOT_FOUND".equals(legacy)) return V1Response.Code.NOT_FOUND;
        if ("CONFLICT".equals(legacy)) return V1Response.Code.CONFLICT;
        if ("INVALID_STATE".equals(legacy)) return V1Response.Code.UNPROCESSABLE;
        return V1Response.Code.INTERNAL;
    }
}
