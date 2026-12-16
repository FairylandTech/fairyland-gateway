package com.fairylandfuture.gateway.interfaces.rest.controller;

import com.fairylandfuture.gateway.application.service.AuditServiceApplication;
import com.fairylandfuture.gateway.common.response.Response;
import com.fairylandfuture.gateway.interfaces.rest.payload.audit.AuditLogResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 只有管理员可以访问,由 AccessInterceptor 保证。
 */
@RestController
@RequiredArgsConstructor
class AuditLogController {

    private final AuditServiceApplication service;

    /**
     * 新的在前。翻页时把上一页最后一条的 id 传给 before。
     */
    @GetMapping("/api/v1/audit-logs")
    Response<List<AuditLogResponse>> list(@RequestParam(defaultValue = "" + Long.MAX_VALUE) long before,
                                          @RequestParam(defaultValue = "100") int limit) {
        return Response.success(service.findBefore(before, limit).stream().map(AuditLogResponse::of).toList());
    }
}
