package com.example.webcast.common;

public record ApiResponse<T>(int code, String msg, T data) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(ErrorCodes.OK, "ok", data);
    }

    public static <T> ApiResponse<T> ok() {
        return new ApiResponse<>(ErrorCodes.OK, "ok", null);
    }

    public static <T> ApiResponse<T> error(int code, String msg) {
        return new ApiResponse<>(code, msg, null);
    }
}
