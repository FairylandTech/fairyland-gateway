package com.fairylandfuture.gateway.interfaces.rest.controller;

import com.fairylandfuture.gateway.application.service.SystemServiceApplication;
import com.fairylandfuture.gateway.common.response.Response;
import com.fairylandfuture.gateway.interfaces.rest.payload.system.SystemStatusResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
class SystemController {

    private final SystemServiceApplication service;

    @GetMapping("/healthz")
    String health() {
        return "ok";
    }

    @GetMapping("/api/v1/system/status")
    Response<SystemStatusResponse> status() {
        return Response.success(SystemStatusResponse.of(service.status()));
    }
}
