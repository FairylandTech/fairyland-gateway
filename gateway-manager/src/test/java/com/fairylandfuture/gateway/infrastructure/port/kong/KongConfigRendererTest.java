package com.fairylandfuture.gateway.infrastructure.port.kong;

import com.fairylandfuture.gateway.domain.model.certificate.valueobject.IssuedCertificate;
import com.fairylandfuture.gateway.domain.model.proxy.valueobject.ProxyConfiguration;
import com.fairylandfuture.gateway.domain.model.site.SiteDomain;
import com.fairylandfuture.gateway.domain.model.site.valueobject.AdminHost;
import com.fairylandfuture.gateway.domain.model.site.valueobject.DomainName;
import com.fairylandfuture.gateway.domain.model.site.valueobject.RulePath;
import com.fairylandfuture.gateway.domain.model.site.valueobject.SiteRule;
import com.fairylandfuture.gateway.domain.model.upstream.UpstreamDomain;
import com.fairylandfuture.gateway.domain.model.upstream.valueobject.Target;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class KongConfigRendererTest {

    private static final AdminHost NO_ADMIN = new AdminHost(null, null);

    private final KongConfigRenderer renderer = new KongConfigRenderer();

    private static SiteDomain site(long id, boolean forceHttps, List<String> domains, SiteRule... rules) {
        return SiteDomain.builder().id(id).name("a").ownerId(1).ownerName("admin").domains(DomainName.parseAll(domains))
                .forceHttps(forceHttps).rules(List.of(rules)).build();
    }

    private String render(List<UpstreamDomain> upstreams, List<SiteDomain> sites, List<IssuedCertificate> certificates,
                          AdminHost admin) {
        return renderer.render(new ProxyConfiguration(upstreams, sites, certificates, admin));
    }

    @Test
    void rendersCompleteConfig() {
        var upstream = UpstreamDomain.builder().id(3L).name("order-api")
                .targets(List.of(new Target("backend", 8080), new Target("10.0.0.5", 80))).build();
        var site = site(12, true, List.of("example.com", "www.example.com"),
                SiteRule.proxy(RulePath.parse("/api/"), 3, "order-api", false),
                SiteRule.proxy(RulePath.parse("/ws"), 3, "order-api", true));

        var certificate = new IssuedCertificate("example.com", "CERT\nCHAIN\n", "KEY\n");

        String yaml = render(List.of(upstream), List.of(site), List.of(certificate), NO_ADMIN);

        assertThat(yaml).isEqualTo("""
                _format_version: '3.0'
                upstreams:
                - name: up-3
                  targets:
                  - target: backend:8080
                  - target: 10.0.0.5:80
                services:
                - name: acme-challenge
                  url: http://manager:8080
                  routes:
                  - name: acme-challenge
                    hosts:
                    - example.com
                    - www.example.com
                    paths:
                    - /.well-known/acme-challenge/
                    protocols:
                    - http
                    - https
                    strip_path: false
                - name: site-12-1
                  host: up-3
                  protocol: http
                  connect_timeout: 5000
                  read_timeout: 60000
                  write_timeout: 60000
                  routes:
                  - name: site-12-1-example.com
                    hosts:
                    - example.com
                    paths:
                    - /api/
                    protocols:
                    - https
                    https_redirect_status_code: 308
                    strip_path: false
                    preserve_host: true
                  - name: site-12-1-www.example.com
                    hosts:
                    - www.example.com
                    paths:
                    - /api/
                    protocols:
                    - http
                    - https
                    strip_path: false
                    preserve_host: true
                - name: site-12-2
                  host: up-3
                  protocol: http
                  connect_timeout: 5000
                  read_timeout: 3600000
                  write_timeout: 3600000
                  routes:
                  - name: site-12-2-example.com
                    hosts:
                    - example.com
                    paths:
                    - /ws
                    protocols:
                    - https
                    https_redirect_status_code: 308
                    strip_path: false
                    preserve_host: true
                  - name: site-12-2-www.example.com
                    hosts:
                    - www.example.com
                    paths:
                    - /ws
                    protocols:
                    - http
                    - https
                    strip_path: false
                    preserve_host: true
                certificates:
                - id: 5ababd60-3b22-3803-82dd-8d83498e5172
                  cert: |
                    CERT
                    CHAIN
                  key: |
                    KEY
                  snis:
                  - name: example.com
                """);
    }

    @Test
    void keepsHttpWhenHttpsIsNotForced() {
        var site = site(1, false, List.of("example.com"), SiteRule.proxy(RulePath.parse("/"), 3, "a", false));
        String yaml = render(List.of(), List.of(site), List.of(new IssuedCertificate("example.com", "C", "K")), NO_ADMIN);
        assertThat(yaml).contains("certificates:").doesNotContain("https_redirect_status_code");
    }

    @Test
    void rendersStaticRules() {
        var site = site(12, true, List.of("example.com"),
                SiteRule.staticFiles(RulePath.parse("/"), true),
                SiteRule.staticFiles(RulePath.parse("/docs/"), false));
        assertThat(render(List.of(), List.of(site), List.of(), NO_ADMIN)).contains("""
                - name: site-12-1
                  url: http://static:8080/spa/12/
                  connect_timeout: 5000
                """, """
                - name: site-12-2
                  url: http://static:8080/plain/12/
                  connect_timeout: 5000
                """);
    }

    @Test
    void opensAdminApiOnlyWithCertificate() {
        var admin = new AdminHost("admin.example.com", List.of("203.0.113.0/24", "2001:db8::/32"));
        assertThat(render(List.of(), List.of(), List.of(), admin))
                .contains("- admin.example.com").doesNotContain("admin-api");

        String yaml = render(List.of(), List.of(), List.of(new IssuedCertificate("admin.example.com", "C", "K")), admin);
        assertThat(yaml).contains("""
                - name: admin-api
                  url: http://manager:8080
                  connect_timeout: 5000
                  read_timeout: 600000
                  write_timeout: 600000
                  routes:
                  - name: admin-api
                    hosts:
                    - admin.example.com
                    paths:
                    - /api/
                    protocols:
                    - https
                    https_redirect_status_code: 426
                    strip_path: false
                    preserve_host: true
                  plugins:
                  - name: ip-restriction
                    config:
                      allow:
                      - 203.0.113.0/24
                      - 2001:db8::/32
                """);
    }
}
