package com.fairylandfuture.gateway.common.exception;

import lombok.Getter;

/**
 * 违反业务规则。message 会直接返回给调用方,type 由接口层转换成 HTTP 状态码。
 */
@Getter
public class DomainException extends RuntimeException {

    private final Type type;

    private DomainException(Type type, String message) {
        super(message);
        this.type = type;
    }

    public static DomainException notFound(String message) {
        return new DomainException(Type.NOT_FOUND, message);
    }

    public static DomainException forbidden(String message) {
        return new DomainException(Type.FORBIDDEN, message);
    }

    public static DomainException conflict(String message) {
        return new DomainException(Type.CONFLICT, message);
    }

    public static DomainException invalid(String message) {
        return new DomainException(Type.INVALID, message);
    }

    public static DomainException tooLarge(String message) {
        return new DomainException(Type.TOO_LARGE, message);
    }

    public enum Type {
        NOT_FOUND, CONFLICT, FORBIDDEN, INVALID, TOO_LARGE
    }
}
