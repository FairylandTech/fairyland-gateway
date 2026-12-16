package com.fairylandfuture.gateway.interfaces.rest.payload.audit;

import com.fairylandfuture.gateway.application.contract.result.AuditLogResult;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;

/**
 * 一条操作日志。
 */
@Getter
@AllArgsConstructor
public class AuditLogResponse {

    private final long id;
    private final Instant createdAt;
    private final String user;
    private final String method;
    private final String path;
    private final int status;
    private final String detail;
    private final String ip;

    public static AuditLogResponse of(AuditLogResult log) {
        return new AuditLogResponse(log.getId(), log.getCreatedAt(), log.getUserName(), log.getMethod(),
                log.getPath(), log.getStatus(), log.getDetail(), log.getIp());
    }
}
