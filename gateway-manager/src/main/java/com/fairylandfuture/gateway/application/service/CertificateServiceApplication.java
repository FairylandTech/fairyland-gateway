package com.fairylandfuture.gateway.application.service;

import com.fairylandfuture.gateway.application.contract.result.CertificateResult;
import com.fairylandfuture.gateway.common.exception.DomainException;
import com.fairylandfuture.gateway.domain.model.certificate.valueobject.CertificateStatus;
import com.fairylandfuture.gateway.domain.model.site.valueobject.AdminHost;
import com.fairylandfuture.gateway.domain.model.site.valueobject.DomainName;
import com.fairylandfuture.gateway.domain.repository.CertificateRepository;
import com.fairylandfuture.gateway.domain.repository.ChallengeRepository;
import com.fairylandfuture.gateway.domain.service.RenewalPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * 查询证书状态、手动重试,以及应答域名验证。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CertificateServiceApplication {

    private final CertificateRepository certificates;
    private final ChallengeRepository challenges;
    private final AdminHost adminDomain;

    public List<CertificateResult> list(long siteId) {
        List<CertificateStatus> statuses = certificates.findStatuses(siteId);
        if (statuses.isEmpty()) { // 站点至少有一个域名
            throw DomainException.notFound("站点不存在:" + siteId);
        }
        return statuses.stream().map(CertificateResult::of).toList();
    }

    /**
     * 让站点失败的证书在后台立即重试。
     */
    public List<CertificateResult> retry(long siteId) {
        retry(list(siteId).stream().map(CertificateResult::getDomain).toList());
        return list(siteId);
    }

    /**
     * 管理域名的证书。没有设置管理域名或还没开始申请时为空。
     */
    public Optional<CertificateResult> findAdminDomainStatus() {
        return adminDomain.getName().map(DomainName::getValue).flatMap(certificates::findStatus)
                .map(CertificateResult::of);
    }

    public CertificateResult retryAdminDomain() {
        DomainName domain = adminDomain.getName().orElseThrow(() -> DomainException.notFound("没有设置管理域名"));
        retry(List.of(domain.getValue()));
        return findAdminDomainStatus().orElseThrow();
    }

    public Optional<String> answerChallenge(String token) {
        return challenges.findKeyAuthorization(token);
    }

    private void retry(List<String> domains) {
        if (certificates.retryFailed(domains, Instant.now().minus(RenewalPolicy.MIN_RETRY_INTERVAL)) == 0) {
            throw DomainException.conflict("没有可以重试的证书:没有失败的证书,或距离上次尝试不到 15 分钟");
        }
        log.info("已安排重新申请失败的证书:{}", domains);
    }
}
