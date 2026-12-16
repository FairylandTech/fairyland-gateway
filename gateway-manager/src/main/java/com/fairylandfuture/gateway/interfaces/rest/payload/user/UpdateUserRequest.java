package com.fairylandfuture.gateway.interfaces.rest.payload.user;

import com.fairylandfuture.gateway.common.enums.UserRole;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

/**
 * 修改用户的角色,或停用、启用。
 */
@Getter
@Setter
public class UpdateUserRequest {

    @NotNull
    private UserRole role;
    @NotNull
    private Boolean enabled;
}
