package com.gateway.manager.certificate;

import java.time.Instant;

/**
 * 返回给调用方的证书状态。
 * 续期失败但旧证书仍有效时,state 是 ACTIVE,同时 lastError 有值。
 */
public record CertificateStatus(
        String domain, State state, Instant expiresAt, Instant nextAttemptAt, String lastError) {

    public enum State {
        PENDING, ACTIVE, FAILED, EXPIRED
    }

    static CertificateStatus of(String domain, Instant expiresAt, Instant nextAttemptAt, String lastError) {
        State state;
        if (expiresAt != null) {
            state = expiresAt.isAfter(Instant.now()) ? State.ACTIVE : State.EXPIRED;
        } else {
            state = lastError == null ? State.PENDING : State.FAILED;
        }
        return new CertificateStatus(domain, state, expiresAt, nextAttemptAt, lastError);
    }
}
