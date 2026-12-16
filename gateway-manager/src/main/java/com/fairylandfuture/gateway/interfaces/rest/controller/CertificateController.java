package com.fairylandfuture.gateway.interfaces.rest.controller;

import com.fairylandfuture.gateway.application.service.CertificateServiceApplication;
import com.fairylandfuture.gateway.common.response.Response;
import com.fairylandfuture.gateway.interfaces.rest.payload.certificate.CertificateResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
class CertificateController {

    private final CertificateServiceApplication service;

    @GetMapping("/api/v1/sites/{siteId}/certificates")
    Response<List<CertificateResponse>> list(@PathVariable long siteId) {
        return Response.success(service.list(siteId).stream().map(CertificateResponse::of).toList());
    }

    /**
     * 让失败的证书在后台立即重试。
     */
    @PostMapping("/api/v1/sites/{siteId}/certificates/retry")
    Response<List<CertificateResponse>> retry(@PathVariable long siteId) {
        return Response.success(service.retry(siteId).stream().map(CertificateResponse::of).toList());
    }

    /**
     * 管理域名的证书。状态在 /system/status 里查看。
     */
    @PostMapping("/api/v1/system/certificate/retry")
    Response<CertificateResponse> retryAdminDomain() {
        return Response.success(CertificateResponse.of(service.retryAdminDomain()));
    }
}
