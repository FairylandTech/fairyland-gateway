package com.gateway.manager.user;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class ApiKeyRepository {

    record Match(long keyId, Caller caller) {
    }

    private final JdbcClient jdbc;

    ApiKeyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    List<ApiKey> findAll(long userId) {
        return jdbc.sql("""
                        select id, name, prefix, created_at, expires_at, last_used_at
                        from api_keys where user_id = ? order by id""")
                .param(userId)
                .query((rs, n) -> new ApiKey(rs.getLong(1), rs.getString(2), rs.getString(3),
                        instant(rs.getTimestamp(4)), instant(rs.getTimestamp(5)), instant(rs.getTimestamp(6))))
                .list();
    }

    /** 只返回没有过期、且用户没有停用的密钥。 */
    Optional<Match> findValid(byte[] hash) {
        return jdbc.sql("""
                        select k.id, u.id, u.name, u.role, k.expires_at
                        from api_keys k join users u on u.id = k.user_id
                        where k.hash = ? and u.enabled and (k.expires_at is null or k.expires_at > now())""")
                .param(hash)
                .query((rs, n) -> new Match(rs.getLong(1), new Caller(rs.getLong(2), rs.getString(3),
                        Role.valueOf(rs.getString(4)), instant(rs.getTimestamp(5)))))
                .optional();
    }

    long insert(long userId, String name, String prefix, byte[] hash, Instant expiresAt) {
        return jdbc.sql("""
                        insert into api_keys (user_id, name, prefix, hash, expires_at)
                        values (?, ?, ?, ?, ?::timestamptz) returning id""")
                .params(userId, name, prefix, hash, expiresAt == null ? null : Timestamp.from(expiresAt))
                .query(Long.class).single();
    }

    /** 每分钟最多更新一次,避免每个请求都写数据库。 */
    void touch(long keyId) {
        jdbc.sql("""
                        update api_keys set last_used_at = now()
                        where id = ? and (last_used_at is null or last_used_at < now() - interval '1 minute')""")
                .param(keyId).update();
    }

    /** userId 为 null 时不限制所属用户。 */
    boolean delete(long keyId, Long userId) {
        return jdbc.sql("delete from api_keys where id = :id and (:user::bigint is null or user_id = :user::bigint)")
                .param("id", keyId).param("user", userId).update() > 0;
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
