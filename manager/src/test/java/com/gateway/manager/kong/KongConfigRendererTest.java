package com.gateway.manager.kong;

import static org.assertj.core.api.Assertions.assertThat;

import com.gateway.manager.certificate.Certificate;
import com.gateway.manager.site.Site;
import com.gateway.manager.site.Site.Rule;
import com.gateway.manager.site.Site.RuleType;
import com.gateway.manager.upstream.Target;
import com.gateway.manager.upstream.Upstream;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class KongConfigRendererTest {

    private final KongConfigRenderer renderer = new KongConfigRenderer();

    @Test
    void rendersCompleteConfig() {
        var upstream = new Upstream(3, "order-api", List.of(new Target("backend", 8080), new Target("10.0.0.5", 80)));
        var site = new Site(12, "官网", 1, "admin", List.of("example.com", "www.example.com"), true, List.of(
                new Rule("/api/", RuleType.PROXY, 3L, "order-api", false, false),
                new Rule("/ws", RuleType.PROXY, 3L, "order-api", true, false)), null, Instant.EPOCH, Instant.EPOCH);

        var certificate = new Certificate("example.com", "CERT\nCHAIN\n", "KEY\n");

        String yaml = renderer.render(List.of(upstream), List.of(site), List.of(certificate), null);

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
        var site = new Site(1, "a", 1, "admin", List.of("example.com"), false,
                List.of(new Rule("/", RuleType.PROXY, 3L, "a", false, false)), null, Instant.EPOCH, Instant.EPOCH);
        String yaml = renderer.render(List.of(), List.of(site), List.of(new Certificate("example.com", "C", "K")), null);
        assertThat(yaml).contains("certificates:").doesNotContain("https_redirect_status_code");
    }

    @Test
    void rendersStaticRules() {
        var site = new Site(12, "a", 1, "admin", List.of("example.com"), true, List.of(
                new Rule("/", RuleType.STATIC, null, null, false, true),
                new Rule("/docs/", RuleType.STATIC, null, null, false, false)), 1, Instant.EPOCH, Instant.EPOCH);
        assertThat(renderer.render(List.of(), List.of(site), List.of(), null)).contains("""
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
        var admin = new KongConfigRenderer.AdminAccess("admin.example.com", List.of("203.0.113.0/24", "2001:db8::/32"));
        assertThat(renderer.render(List.of(), List.of(), List.of(), admin))
                .contains("- admin.example.com").doesNotContain("admin-api");

        String yaml = renderer.render(List.of(), List.of(), List.of(new Certificate("admin.example.com", "C", "K")), admin);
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
