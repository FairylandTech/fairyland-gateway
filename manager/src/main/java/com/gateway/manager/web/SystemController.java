package com.gateway.manager.web;

import com.gateway.manager.GatewayProperties;
import com.gateway.manager.certificate.CertificateRepository;
import com.gateway.manager.certificate.CertificateStatus;
import com.gateway.manager.kong.ConfigPublisher;
import com.gateway.manager.site.AdminDomain;
import java.net.URI;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SystemController {

    record Acme(boolean enabled, URI directory) {
    }

    /** certificate 为 null 表示还没有开始申请。 */
    record Admin(String domain, List<String> allow, CertificateStatus certificate) {
    }

    /** adminDomain 为 null 表示没有设置。 */
    record Response(boolean kongReachable, boolean inSync, Acme acme, Admin adminDomain) {
    }

    private final ConfigPublisher publisher;
    private final Acme acme;
    private final AdminDomain adminDomain;
    private final CertificateRepository certificates;

    SystemController(ConfigPublisher publisher, GatewayProperties properties, AdminDomain adminDomain,
                     CertificateRepository certificates) {
        this.publisher = publisher;
        this.adminDomain = adminDomain;
        this.certificates = certificates;
        this.acme = new Acme(properties.acme().termsAgreed(), properties.acme().directory());
    }

    @GetMapping("/healthz")
    String health() {
        return "ok";
    }

    @GetMapping("/api/v1/system/status")
    Response status() {
        ConfigPublisher.Status status = publisher.status();
        Admin admin = adminDomain.name()
                .map(name -> new Admin(name, adminDomain.allow(), certificates.findStatus(name).orElse(null)))
                .orElse(null);
        return new Response(status.kongReachable(), status.inSync(), acme, admin);
    }
}
