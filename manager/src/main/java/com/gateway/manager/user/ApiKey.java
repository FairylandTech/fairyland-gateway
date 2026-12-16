package com.gateway.manager.user;

import java.time.Instant;

/** prefix 是密钥的开头几位,只用来辨认。完整的密钥不保存。 */
public record ApiKey(long id, String name, String prefix, Instant createdAt, Instant expiresAt, Instant lastUsedAt) {
}
