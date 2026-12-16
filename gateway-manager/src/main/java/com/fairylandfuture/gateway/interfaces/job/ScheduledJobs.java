package com.fairylandfuture.gateway.interfaces.job;

import com.fairylandfuture.gateway.application.service.CertificateIssuer;
import com.fairylandfuture.gateway.application.service.ConfigPublisher;
import com.fairylandfuture.gateway.common.trace.Trace;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 定时任务的入口。
 */
@Slf4j
@Component
@RequiredArgsConstructor
class ScheduledJobs {

    private final ConfigPublisher publisher;
    private final CertificateIssuer issuer;

    @Scheduled(initialDelayString = "${gateway.reconcile-initial-delay}", fixedDelayString = "${gateway.reconcile-interval}")
    void reconcile() {
        try (var _ = Trace.start()) {
            try {
                publisher.reconcile();
            } catch (RuntimeException e) {
                log.error("检查 Kong 配置时出错,稍后重试", e);
            }
        }
    }

    @Scheduled(initialDelayString = "${gateway.acme.check-interval}", fixedDelayString = "${gateway.acme.check-interval}")
    void issueCertificates() {
        issuer.runInBackground();
    }
}
