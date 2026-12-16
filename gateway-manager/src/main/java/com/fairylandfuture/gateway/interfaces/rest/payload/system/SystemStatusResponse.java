package com.fairylandfuture.gateway.interfaces.rest.payload.system;

import com.fairylandfuture.gateway.application.contract.result.SystemStatus;
import com.fairylandfuture.gateway.application.contract.result.SystemStatus.AdminDomainStatus;
import com.fairylandfuture.gateway.interfaces.rest.payload.certificate.CertificateResponse;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;

/**
 * 系统状态。adminDomain 为 null 表示没有设置。
 */
@Getter
@AllArgsConstructor
public class SystemStatusResponse {

    private final boolean kongReachable;
    private final boolean inSync;
    private final Acme acme;
    private final Admin adminDomain;

    public static SystemStatusResponse of(SystemStatus status) {
        AdminDomainStatus admin = status.getAdminDomain();
        return new SystemStatusResponse(status.getProxy().isReachable(), status.getProxy().isInSync(),
                new Acme(status.isAcmeEnabled(), status.getAcmeDirectory()),
                admin == null ? null : new Admin(admin.getDomain(), admin.getAllow(),
                        admin.getCertificate() == null ? null : CertificateResponse.of(admin.getCertificate())));
    }

    @Getter
    @AllArgsConstructor
    public static class Acme {

        private final boolean enabled;
        private final String directory;
    }

    /**
     * certificate 为 null 表示还没有开始申请。
     */
    @Getter
    @AllArgsConstructor
    public static class Admin {

        private final String domain;
        private final List<String> allow;
        private final CertificateResponse certificate;
    }
}
