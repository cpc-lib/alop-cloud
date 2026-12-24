package com.company.alop.framework.web;

/**
 * Standard API response envelope across ALOP Cloud HTTP endpoints.
 */
public record ApiResponse<T>(String code, String message, T data, String traceId) {

    public static final String OK_CODE = "OK";
    public static final String OK_MESSAGE = "success";

    public ApiResponse {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException("code must not be blank");
        }
        code = code.trim();
        message = message == null ? "" : message.trim();
        traceId = traceId == null ? "" : traceId.trim();
    }

    public boolean isSuccess() {
        return OK_CODE.equals(code);
    }

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(OK_CODE, OK_MESSAGE, data, "");
    }

    public static <T> ApiResponse<T> ok(T data, String traceId) {
        return new ApiResponse<>(OK_CODE, OK_MESSAGE, data, traceId);
    }

    public static <T> ApiResponse<T> error(String code, String message, String traceId) {
        return new ApiResponse<>(code, message, null, traceId);
    }
}
