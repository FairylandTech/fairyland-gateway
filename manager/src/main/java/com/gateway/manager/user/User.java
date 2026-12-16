package com.gateway.manager.user;

import java.time.Instant;

public record User(long id, String name, Role role, boolean enabled, Instant createdAt) {

    /** 内置管理员。使用 .env 里的密钥,不能停用或降级,避免所有人都无法登录。 */
    public static final long BUILT_IN_ID = 1;
}
