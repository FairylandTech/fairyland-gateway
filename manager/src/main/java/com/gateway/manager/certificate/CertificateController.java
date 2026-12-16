package com.gateway.manager.certificate;

import com.gateway.manager.site.AdminDomain;
import com.gateway.manager.web.ApiException;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class CertificateController {

    private final CertificateRepository certificates;
    private final AdminDomain adminDomain;

    CertificateController(CertificateRepository certificates, AdminDomain adminDomain) {
        this.certificates = certificates;
        this.adminDomain = adminDomain;
    }

    @GetMapping("/api/v1/sites/{siteId}/certificates")
    List<CertificateStatus> list(@PathVariable long siteId) {
        List<CertificateStatus> statuses = certificates.findStatuses(siteId);
        if (statuses.isEmpty()) { // 站点至少有一个域名
            throw ApiException.notFound("站点不存在:" + siteId);
        }
        return statuses;
    }

    /** 让失败的证书在后台立即重试。 */
    @PostMapping("/api/v1/sites/{siteId}/certificates/retry")
    List<CertificateStatus> retry(@PathVariable long siteId) {
        retry(list(siteId).stream().map(CertificateStatus::domain).toList());
        return list(siteId);
    }

    /** 管理域名的证书。状态在 /system/status 里查看。 */
    @PostMapping("/api/v1/system/certificate/retry")
    CertificateStatus retryAdminDomain() {
        String domain = adminDomain.name().orElseThrow(() -> ApiException.notFound("没有设置管理域名"));
        retry(List.of(domain));
        return certificates.findStatus(domain).orElseThrow();
    }

    private void retry(List<String> domains) {
        if (certificates.retryFailed(domains, Instant.now().minus(CertificateWorker.BACKOFF.getFirst())) == 0) {
            throw ApiException.conflict("没有可以重试的证书:没有失败的证书,或距离上次尝试不到 15 分钟");
        }
    }
}
