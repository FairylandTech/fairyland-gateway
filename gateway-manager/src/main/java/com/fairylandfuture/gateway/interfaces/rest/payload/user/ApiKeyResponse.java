package com.fairylandfuture.gateway.interfaces.rest.payload.user;

import com.fairylandfuture.gateway.application.contract.result.ApiKeyResult;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;

/**
 * API Key 的信息。prefix 是密钥的开头几位,只用来辨认。
 */
@Getter
@AllArgsConstructor
public class ApiKeyResponse {

    private final long id;
    private final String name;
    private final String prefix;
    private final Instant createdAt;
    private final Instant expiresAt;
    private final Instant lastUsedAt;

    public static ApiKeyResponse of(ApiKeyResult key) {
        return new ApiKeyResponse(key.getId(), key.getName(), key.getPrefix(), key.getCreatedAt(),
                key.getExpiresAt(), key.getLastUsedAt());
    }
}
