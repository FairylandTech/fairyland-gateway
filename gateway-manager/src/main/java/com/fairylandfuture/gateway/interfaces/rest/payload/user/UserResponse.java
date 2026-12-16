package com.fairylandfuture.gateway.interfaces.rest.payload.user;

import com.fairylandfuture.gateway.application.contract.result.UserResult;
import com.fairylandfuture.gateway.common.enums.UserRole;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;

/**
 * 用户。
 */
@Getter
@AllArgsConstructor
public class UserResponse {

    private final long id;
    private final String name;
    private final UserRole role;
    private final boolean enabled;
    private final Instant createdAt;

    public static UserResponse of(UserResult user) {
        return new UserResponse(user.getId(), user.getName(), user.getRole(), user.isEnabled(), user.getCreatedAt());
    }
}
