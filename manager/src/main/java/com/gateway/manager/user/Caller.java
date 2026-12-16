package com.gateway.manager.user;

import java.time.Instant;

/** 当前请求的调用方。keyExpiresAt 是所用 API Key 的过期时间,不过期时为 null。 */
public record Caller(long userId, String name, Role role, Instant keyExpiresAt) {

    /** 保存在请求里的属性名,控制器用 {@code @RequestAttribute} 读取。 */
    public static final String ATTRIBUTE = "caller";

    public boolean isAdmin() {
        return role == Role.ADMIN;
    }
}
