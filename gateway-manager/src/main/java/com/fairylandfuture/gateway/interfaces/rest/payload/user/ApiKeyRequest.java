package com.fairylandfuture.gateway.interfaces.rest.payload.user;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;

/**
 * 创建 API Key。expiresAt 不传时不过期。
 */
@Getter
@Setter
public class ApiKeyRequest {

    @NotBlank
    @Size(max = 100)
    private String name;
    private Instant expiresAt;
}
