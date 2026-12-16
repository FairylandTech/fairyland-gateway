package com.gateway.manager.user;

import com.gateway.manager.audit.Audit;
import com.gateway.manager.web.ApiException;
import java.time.Instant;
import org.springframework.stereotype.Service;

@Service
class ApiKeyService {

    /** key 是完整的密钥,只在创建时返回这一次。 */
    record Created(long id, String name, String key, Instant expiresAt) {
    }

    private static final int PREFIX_LENGTH = 10;

    private final ApiKeyRepository keys;
    private final Authenticator authenticator;

    ApiKeyService(ApiKeyRepository keys, Authenticator authenticator) {
        this.keys = keys;
        this.authenticator = authenticator;
    }

    Created create(Caller caller, long userId, String name, Instant expiresAt) {
        if (expiresAt != null && !expiresAt.isAfter(Instant.now())) {
            throw ApiException.invalid("过期时间必须晚于现在");
        }
        // 否则临时密钥泄露后,可以用它创建一个长期有效的密钥
        Instant limit = caller.keyExpiresAt();
        if (limit != null && (expiresAt == null || expiresAt.isAfter(limit))) {
            throw ApiException.invalid("新密钥的过期时间不能晚于当前使用的密钥:" + limit);
        }
        String key = authenticator.generate();
        String prefix = key.substring(0, PREFIX_LENGTH);
        long id = keys.insert(userId, name, prefix, Authenticator.hash(key), expiresAt);
        Audit.note("API Key " + name + "(" + prefix + "…)");
        return new Created(id, name, key, expiresAt);
    }

    void delete(Caller caller, long keyId) {
        if (!keys.delete(keyId, caller.isAdmin() ? null : caller.userId())) {
            throw ApiException.notFound("API Key 不存在:" + keyId);
        }
    }
}
