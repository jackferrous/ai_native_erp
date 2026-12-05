package com.ainative.erp.common;

/** 统一业务异常，携带错误码与 HTTP 状态。 */
public class AppError extends RuntimeException {
    private final String code;
    private final int status;

    public AppError(String code, String message, int status) {
        super(message);
        this.code = code;
        this.status = status;
    }

    public static AppError badRequest(String message) {
        return new AppError("BAD_REQUEST", message, 400);
    }

    public static AppError notFound(String message) {
        return new AppError("NOT_FOUND", message, 404);
    }

    public static AppError conflict(String message) {
        return new AppError("CONFLICT", message, 409);
    }

    public static AppError invalidState(String message) {
        return new AppError("INVALID_STATE", message, 422);
    }

    public static AppError unauthorized(String message) {
        return new AppError("UNAUTHORIZED", message, 401);
    }

    public static AppError forbidden(String message) {
        return new AppError("FORBIDDEN", message, 403);
    }

    public String getCode() {
        return code;
    }

    public int getStatus() {
        return status;
    }
}
