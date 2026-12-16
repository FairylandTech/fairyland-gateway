package com.gateway.manager.certificate;

import com.gateway.manager.GatewayProperties;
import com.gateway.manager.certificate.CertificateRepository.RenewalCheck;
import com.gateway.manager.kong.ConfigPublisher;
import com.gateway.manager.kong.KongRejectedException;
import com.gateway.manager.kong.KongUnavailableException;
import com.gateway.manager.site.AdminDomain;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.shredzone.acme4j.RenewalInfo;
import org.shredzone.acme4j.exception.AcmeException;
import org.shredzone.acme4j.exception.AcmeRateLimitedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 在后台逐个签发和续期证书。 */
@Component
class CertificateWorker {

    private static final Logger log = LoggerFactory.getLogger(CertificateWorker.class);

    /** 连续失败后的等待时间。Let's Encrypt 限制同一域名每小时最多 5 次验证失败。 */
    static final List<Duration> BACKOFF = List.of(
            Duration.ofMinutes(15), Duration.ofHours(1), Duration.ofHours(6), Duration.ofHours(24));
    private static final Duration RENEWAL_CHECK_INTERVAL = Duration.ofHours(12);

    private final boolean enabled;
    private final CertificateRepository certificates;
    private final AcmeClient acme;
    private final ConfigPublisher publisher;
    private final AdminDomain adminDomain;
    private final AtomicBoolean running = new AtomicBoolean();

    CertificateWorker(GatewayProperties properties, CertificateRepository certificates, AcmeClient acme,
                      ConfigPublisher publisher, AdminDomain adminDomain) {
        this.enabled = properties.acme().termsAgreed();
        this.certificates = certificates;
        this.acme = acme;
        this.publisher = publisher;
        this.adminDomain = adminDomain;
        if (enabled) {
            log.info("证书机构:{}", acme.directory());
        } else {
            log.warn("没有启用证书签发。同意证书机构的服务条款后,设置 ACME_TERMS_AGREED=true");
        }
    }

    /** 签发可能要几分钟,放到单独的线程,不占用定时任务的线程。 */
    @Scheduled(initialDelayString = "${gateway.acme.check-interval}", fixedDelayString = "${gateway.acme.check-interval}")
    void tick() {
        if (enabled && running.compareAndSet(false, true)) {
            Thread.ofVirtual().name("certificates").start(() -> {
                try {
                    runOnce();
                } catch (RuntimeException e) {
                    log.error("证书任务出错,稍后重试", e);
                } finally {
                    running.set(false);
                }
            });
        }
    }

    void runOnce() {
        certificates.createMissing(adminDomain.name().orElse(null));
        certificates.findRenewalChecks(acme.directory(), Instant.now().minus(RENEWAL_CHECK_INTERVAL))
                .forEach(this::updateRenewalTime);
        certificates.findDue(acme.directory()).forEach(this::issue);
    }

    private void issue(String domain) {
        certificates.markAttempt(domain, Instant.now().plus(BACKOFF.getFirst()));
        try {
            X509Certificate replaced = certificates.findChain(domain, acme.directory()).map(Pem::leaf).orElse(null);
            Certificate issued = acme.issue(domain, replaced);
            X509Certificate leaf = Pem.leaf(issued.chain());
            // 即使证书机构建议立即续期,也不连续重签,避免耗尽签发额度
            Instant earliest = Instant.now().plus(RENEWAL_CHECK_INTERVAL);
            Instant suggested = renewalTime(domain, leaf);
            Instant renewAt = suggested.isBefore(earliest) ? earliest : suggested;
            publisher.change(() -> {
                certificates.saveIssued(issued, acme.directory(), leaf.getNotAfter().toInstant(), renewAt);
                return null;
            });
            log.info("{} 的证书已签发,{} 到期,计划 {} 续期", domain, leaf.getNotAfter().toInstant(), renewAt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            fail(domain, "签发被中断", e);
        } catch (AcmeException e) {
            fail(domain, e.getMessage(), e);
        } catch (KongRejectedException | KongUnavailableException e) {
            fail(domain, "证书已签发,但没能在 Kong 生效:" + e.getMessage(), e);
        } catch (RuntimeException e) {
            log.error("{} 的证书签发出现未预期的错误", domain, e);
            fail(domain, "内部错误,详情见 manager 日志", e);
        }
    }

    private void fail(String domain, String message, Exception e) {
        Instant next = Instant.now().plus(backoff(certificates.failures(domain)));
        if (e instanceof AcmeRateLimitedException limited) {
            Instant retryAfter = limited.getRetryAfter().orElse(next);
            next = retryAfter.isAfter(next) ? retryAfter : next;
        }
        certificates.saveFailure(domain, message == null ? e.getClass().getSimpleName() : message, next);
        log.warn("{} 的证书签发失败,{} 重试:{}", domain, next, message);
    }

    static Duration backoff(int previousFailures) {
        return BACKOFF.get(Math.min(previousFailures, BACKOFF.size() - 1));
    }

    private void updateRenewalTime(RenewalCheck check) {
        Instant renewAt = null;
        try {
            renewAt = acme.renewalInfo(Pem.leaf(check.chain()))
                    .map(info -> pointWithin(info, check.domain())).orElse(null);
        } catch (AcmeException | RuntimeException e) {
            log.warn("查询 {} 的建议续期时间失败,沿用原计划:{}", check.domain(), e.getMessage());
        }
        certificates.saveRenewalCheck(check.domain(), renewAt);
    }

    /** 优先采用证书机构建议的时间,否则在剩余三分之一有效期时续期。 */
    private Instant renewalTime(String domain, X509Certificate leaf) {
        try {
            var info = acme.renewalInfo(leaf);
            if (info.isPresent()) {
                return pointWithin(info.get(), domain);
            }
        } catch (AcmeException | RuntimeException e) {
            log.warn("查询 {} 的建议续期时间失败,按有效期计算:{}", domain, e.getMessage());
        }
        Instant start = leaf.getNotBefore().toInstant();
        Instant end = leaf.getNotAfter().toInstant();
        return end.minus(Duration.between(start, end).dividedBy(3));
    }

    /** 在建议的时间段内选一个点。由域名决定,每次查询结果相同,不同域名则互相错开。 */
    private static Instant pointWithin(RenewalInfo info, String domain) {
        Instant start = info.getSuggestedWindowStart();
        Duration window = Duration.between(start, info.getSuggestedWindowEnd());
        return start.plus(window.multipliedBy(Math.floorMod(domain.hashCode(), 1000)).dividedBy(1000));
    }
}
