package com.gateway.manager.user;

import com.gateway.manager.GatewayProperties;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** 生成 API Key,并由密钥找到调用方。 */
@Component
public class Authenticator {

    /** 固定的开头,便于在日志或代码仓库里发现泄露的密钥。 */
    private static final String MARK = "gwk_";

    private final ApiKeyRepository keys;
    private final UserRepository users;
    private final byte[] builtInKeyHash;
    private final SecureRandom random = new SecureRandom();

    Authenticator(ApiKeyRepository keys, UserRepository users, GatewayProperties properties) {
        this.keys = keys;
        this.users = users;
        this.builtInKeyHash = hash(properties.adminKey());
    }

    public Optional<Caller> authenticate(String key) {
        byte[] hash = hash(key);
        if (MessageDigest.isEqual(hash, builtInKeyHash)) {
            return users.findById(User.BUILT_IN_ID).map(user -> new Caller(user.id(), user.name(), user.role(), null));
        }
        return keys.findValid(hash).map(match -> {
            keys.touch(match.keyId());
            return match.caller();
        });
    }

    String generate() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return MARK + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 密钥是 256 位随机数,无法穷举,不需要加盐或慢哈希。 */
    static byte[] hash(String key) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
