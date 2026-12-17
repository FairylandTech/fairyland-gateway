package com.fairylandfuture.gateway.interfaces.rest.controller;

import com.fairylandfuture.gateway.application.service.CertificateServiceApplication;
import com.fairylandfuture.gateway.common.response.Response;
import com.fairylandfuture.gateway.interfaces.rest.payload.certificate.CertificateResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
@Tag(name = "证书", description = "每个域名一张证书,自动签发和续期")
class CertificateController {

    private final CertificateServiceApplication service;

    @Operation(summary = "站点的证书", description = "每个域名一条。一个域名签发失败,不影响其他域名。")
    @GetMapping("/api/v1/sites/{siteId}/certificates")
    Response<List<CertificateResponse>> list(@PathVariable long siteId) {
        return Response.success(service.list(siteId).stream().map(CertificateResponse::of).toList());
    }

    /**
     * 让失败的证书在后台立即重试。
     */
    @Operation(summary = "重试站点全部失败的证书", description = """
            在后台重新申请。距离上次尝试不到 15 分钟的域名会跳过,没有可以重试的域名时返回 409,规则与重试单个域名相同。""")
    @PostMapping("/api/v1/sites/{siteId}/certificates/retry")
    Response<List<CertificateResponse>> retry(@PathVariable long siteId) {
        return Response.success(service.retry(siteId).stream().map(CertificateResponse::of).toList());
    }

    @Operation(summary = "重试一个域名的证书", description = """
            在后台重新申请,不影响其他域名。出错时的 errorCode:
            - `RETRY_COOLDOWN`(409):距离这个域名上次尝试不到 15 分钟,details.retryAt 是可以重试的时间。
            - `NO_FAILED_CERTIFICATE`(409):证书没有失败,不用重试。
            - `DOMAIN_NOT_FOUND`(404):站点没有这个域名。

            等待域名解析的证书没有冷却时间,可以随时重试。""")
    @PostMapping("/api/v1/sites/{siteId}/certificates/{domain}/retry")
    Response<CertificateResponse> retryDomain(@PathVariable long siteId, @PathVariable String domain) {
        return Response.success(CertificateResponse.of(service.retry(siteId, domain)));
    }

    /**
     * 管理域名的证书。状态在 /system/status 里查看。
     */
    @Operation(summary = "重试管理域名的证书", description = "距离上次尝试要超过 15 分钟,否则返回 409。")
    @PostMapping("/api/v1/system/certificate/retry")
    Response<CertificateResponse> retryAdminDomain() {
        return Response.success(CertificateResponse.of(service.retryAdminDomain()));
    }
}
