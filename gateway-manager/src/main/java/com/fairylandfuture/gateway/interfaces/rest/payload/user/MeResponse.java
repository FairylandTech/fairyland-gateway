package com.fairylandfuture.gateway.interfaces.rest.payload.user;

import com.fairylandfuture.gateway.application.contract.shared.CurrentUser;
import com.fairylandfuture.gateway.common.enums.UserRole;
import lombok.AllArgsConstructor;
import lombok.Getter;

/**
 * 当前用户。
 */
@Getter
@AllArgsConstructor
public class MeResponse {

    private final long id;
    private final String name;
    private final UserRole role;

    public static MeResponse of(CurrentUser caller) {
        return new MeResponse(caller.getUserId(), caller.getName(), caller.getRole());
    }
}
