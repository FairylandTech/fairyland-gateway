package com.gateway.manager.audit;

import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 只有管理员可以访问,由 AccessInterceptor 保证。 */
@RestController
class AuditLogController {

    record AuditLog(long id, Instant createdAt, String user, String method, String path, int status, String detail,
                    String ip) {
    }

    private final JdbcClient jdbc;

    AuditLogController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 新的在前。翻页时把上一页最后一条的 id 传给 before。 */
    @GetMapping("/api/v1/audit-logs")
    List<AuditLog> list(@RequestParam(defaultValue = "" + Long.MAX_VALUE) long before,
                        @RequestParam(defaultValue = "100") int limit) {
        return jdbc.sql("""
                        select id, created_at, user_name, method, path, status, detail, ip
                        from audit_logs where id < ? order by id desc limit ?""")
                .params(before, Math.clamp(limit, 1, 500))
                .query((rs, n) -> new AuditLog(rs.getLong(1), rs.getTimestamp(2).toInstant(), rs.getString(3),
                        rs.getString(4), rs.getString(5), rs.getInt(6), rs.getString(7), rs.getString(8)))
                .list();
    }
}
