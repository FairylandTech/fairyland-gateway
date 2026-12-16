package com.fairylandfuture.gateway.application.service;

import com.fairylandfuture.gateway.common.exception.CertificateAuthorityException;
import com.fairylandfuture.gateway.common.exception.ProxyRejectedException;
import com.fairylandfuture.gateway.common.exception.ProxyUnavailableException;
import com.fairylandfuture.gateway.common.support.Pem;
import com.fairylandfuture.gateway.common.trace.Trace;
import com.fairylandfuture.gateway.domain.model.certificate.valueobject.IssuedCertificate;
import com.fairylandfuture.gateway.domain.model.certificate.valueobject.RenewalCandidate;
import com.fairylandfuture.gateway.domain.model.certificate.valueobject.RenewalWindow;
import com.fairylandfuture.gateway.domain.model.site.valueobject.AdminHost;
import com.fairylandfuture.gateway.domain.model.site.valueobject.DomainName;
import com.fairylandfuture.gateway.domain.port.CertificateAuthority;
import com.fairylandfuture.gateway.domain.repository.CertificateRepository;
import com.fairylandfuture.gateway.domain.service.RenewalPolicy;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.security.cert.X509Certificate;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 在后台逐个签发和续期证书。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CertificateIssuer {

    private final CertificateRepository certificates;
    private final CertificateAuthority authority;
    private final ConfigPublisher publisher;
    private final AdminHost adminDomain;
    private final AtomicBoolean running = new AtomicBoolean();

    @PostConstruct
    void logStatus() {
        if (authority.termsAgreed()) {
            log.info("证书机构:{}", authority.directory());
        } else {
            log.warn("没有启用证书签发。同意证书机构的服务条款后,设置 ACME_TERMS_AGREED=true");
        }
    }

    /**
     * 上一轮还没结束时不做任何事。签发可能要几分钟,放到单独的线程,不占用定时任务的线程。
     */
    public void runInBackground() {
        if (authority.termsAgreed() && running.compareAndSet(false, true)) {
            Thread.ofVirtual().name("certificates").start(() -> {
                try (var _ = Trace.start()) {
                    runSafely();
                } finally {
                    running.set(false);
                }
            });
        }
    }

    private void runSafely() {
        try {
            runOnce();
        } catch (RuntimeException e) {
            log.error("证书任务出错,稍后重试", e);
        }
    }

    public void runOnce() {
        certificates.createMissing(adminDomain.getName().map(DomainName::getValue).orElse(null));
        certificates.findRenewalCandidates(
                        authority.directory(), Instant.now().minus(RenewalPolicy.CHECK_INTERVAL))
                .forEach(this::updateRenewalTime);
        certificates.findDue(authority.directory()).forEach(this::issue);
    }

    private void issue(String domain) {
        certificates.markAttempt(domain, Instant.now().plus(RenewalPolicy.MIN_RETRY_INTERVAL));
        try {
            X509Certificate replaced = certificates.findChain(domain, authority.directory())
                    .map(Pem::parseCertificate).orElse(null);
            log.info("开始{} {} 的证书", replaced == null ? "申请" : "续期", domain);
            IssuedCertificate issued = authority.issue(domain, replaced);
            X509Certificate leaf = issued.leaf();
            Instant expiresAt = leaf.getNotAfter().toInstant();
            Instant renewAt = RenewalPolicy.firstRenewal(domain, leaf, suggestRenewal(domain, leaf));
            publisher.change(() -> {
                certificates.saveIssued(issued, authority.directory(), expiresAt, renewAt);
                return null;
            });
            log.info("{} 的证书已签发,{} 到期,计划 {} 续期", domain, expiresAt, renewAt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail(domain, "签发被中断", null);
        } catch (CertificateAuthorityException e) {
            fail(domain, e.getMessage(), e.getRetryAfter());
        } catch (ProxyRejectedException | ProxyUnavailableException e) {
            fail(domain, "证书已签发,但没能在 Kong 生效:" + e.getMessage(), null);
        } catch (RuntimeException e) {
            log.error("{} 的证书签发出现未预期的错误", domain, e);
            fail(domain, "内部错误,详情见 manager 日志", null);
        }
    }

    /**
     * retryAfter 是证书机构要求的时间,没有要求时为 null。
     */
    private void fail(String domain, String message, Instant retryAfter) {
        Instant next = Instant.now().plus(RenewalPolicy.backoff(certificates.countFailures(domain)));
        if (retryAfter != null && retryAfter.isAfter(next)) {
            next = retryAfter;
        }
        certificates.saveFailure(domain, message, next);
        log.warn("{} 的证书签发失败,{} 重试:{}", domain, next, message);
    }

    private void updateRenewalTime(RenewalCandidate candidate) {
        String domain = candidate.getDomain();
        Instant renewAt = null;
        try {
            renewAt = authority.suggestRenewal(Pem.parseCertificate(candidate.getChain()))
                    .map(window -> window.pointFor(domain)).orElse(null);
        } catch (RuntimeException e) {
            log.warn("查询 {} 的建议续期时间失败,沿用原计划:{}", domain, e.getMessage());
        }
        certificates.saveRenewalCheck(domain, renewAt);
    }

    private Optional<RenewalWindow> suggestRenewal(String domain, X509Certificate leaf) {
        try {
            return authority.suggestRenewal(leaf);
        } catch (RuntimeException e) {
            log.warn("查询 {} 的建议续期时间失败,按有效期计算:{}", domain, e.getMessage());
            return Optional.empty();
        }
    }
}
