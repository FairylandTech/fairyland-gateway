package com.fairylandfuture.gateway.interfaces.rest.payload.certificate;

import com.fairylandfuture.gateway.application.contract.result.CertificateResult;
import com.fairylandfuture.gateway.common.enums.CertificateState;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;

/**
 * 证书状态。续期失败但旧证书仍有效时,state 是 ACTIVE,同时 lastError 有值。
 */
@Getter
@AllArgsConstructor
public class CertificateResponse {

    private final String domain;
    private final CertificateState state;
    private final Instant expiresAt;
    private final Instant nextAttemptAt;
    private final String lastError;

    public static CertificateResponse of(CertificateResult status) {
        return new CertificateResponse(status.getDomain(), status.getState(), status.getExpiresAt(),
                status.getNextAttemptAt(), status.getLastError());
    }
}
