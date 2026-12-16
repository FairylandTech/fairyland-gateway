package com.fairylandfuture.gateway.interfaces.rest.payload.user;

import com.fairylandfuture.gateway.application.contract.result.CreatedApiKey;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;

/**
 * 刚创建的 API Key。key 是完整的密钥,只返回这一次。
 */
@Getter
@AllArgsConstructor
public class CreatedApiKeyResponse {

    private final long id;
    private final String name;
    private final String key;
    private final Instant expiresAt;

    public static CreatedApiKeyResponse of(CreatedApiKey key) {
        return new CreatedApiKeyResponse(key.getId(), key.getName(), key.getKey(), key.getExpiresAt());
    }
}
