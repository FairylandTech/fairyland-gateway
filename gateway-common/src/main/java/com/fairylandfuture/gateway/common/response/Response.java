package com.fairylandfuture.gateway.common.response;

import com.fairylandfuture.gateway.common.trace.Trace;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.net.HttpURLConnection;

/**
 * API 统一的返回格式。code 与 HTTP 状态码相同,出错时 data 为 null。
 */
@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public final class Response<T> {

    private final int code;
    private final String message;
    private final T data;
    /**
     * 用来在日志里查找这次请求。
     */
    private final String traceId;

    public static <T> Response<T> success(T data) {
        return success(HttpURLConnection.HTTP_OK, data);
    }

    /**
     * 用于新建成功,HTTP 状态码应为 201。
     */
    public static <T> Response<T> created(T data) {
        return success(HttpURLConnection.HTTP_CREATED, data);
    }

    public static <T> Response<T> error(int code, String message) {
        return new Response<>(code, message, null, Trace.currentId());
    }

    private static <T> Response<T> success(int code, T data) {
        return new Response<>(code, "成功", data, Trace.currentId());
    }
}
