package com.fairylandfuture.gateway.application.service;

import com.fairylandfuture.gateway.FakeKong.Mode;
import com.fairylandfuture.gateway.IntegrationTest;
import com.fairylandfuture.gateway.common.enums.CertificateState;
import com.fairylandfuture.gateway.common.support.Pem;
import com.fairylandfuture.gateway.domain.model.certificate.valueobject.CertificateStatus;
import com.fairylandfuture.gateway.domain.repository.CertificateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class CertificateTest extends IntegrationTest {

    private static final String DOMAIN = "a.example.com";

    @Autowired
    CertificateIssuer worker;
    @Autowired
    CertificateRepository certificates;

    private static Instant in(Duration duration) {
        return Instant.now().plus(duration);
    }

    private static List<Map<String, Object>> kongCertificates() {
        Map<String, List<Map<String, Object>>> config = new Yaml().load(kong.config);
        return config.get("certificates");
    }

    private static void assertKeyMatches(X509Certificate certificate, String pem) throws Exception {
        String body = pem.replaceAll("-----[A-Z ]+-----|\\s", "");
        PrivateKey key = KeyFactory.getInstance("EC")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(body)));
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(key);
        signature.update((byte) 1);
        byte[] signed = signature.sign();
        signature.initVerify(certificate.getPublicKey());
        signature.update((byte) 1);
        assertThat(signature.verify(signed)).isTrue();
    }

    @BeforeEach
    void upstream() {
        createUpstream("a", "a:80");
    }

    @Test
    void issuesCertificateAndForcesHttps() throws Exception {
        createSite(DOMAIN, "/", "a");
        assertThat(list()).hasStatusOk().bodyText().contains("\"state\":\"PENDING\"");
        assertThat(kong.config).contains("acme-challenge").doesNotContain("certificates:", "308");

        worker.runOnce();

        assertThat(list()).bodyText().contains("\"state\":\"ACTIVE\"", "\"lastError\":null");
        assertThat(kong.config).contains("https_redirect_status_code: 308");
        Map<String, Object> entry = kongCertificates().getFirst();
        assertThat(entry.get("snis")).isEqualTo(List.of(Map.of("name", DOMAIN)));
        X509Certificate leaf = Pem.parseCertificate((String) entry.get("cert"));
        assertThat(leaf.getSubjectX500Principal().getName()).isEqualTo("CN=" + DOMAIN);
        assertThat((String) entry.get("cert")).as("包含中间证书").containsPattern("(?s)(BEGIN CERTIFICATE.*){2}");
        assertKeyMatches(leaf, (String) entry.get("key"));
        assertThat(count("acme_challenges")).isZero();
    }

    @Test
    void storesPrivateKeysEncrypted() {
        createSite(DOMAIN, "/", "a");
        worker.runOnce();
        for (String table : List.of("certificates", "acme_accounts")) {
            byte[] stored = jdbc.sql("select private_key from " + table).query(byte[].class).single();
            assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("PRIVATE KEY");
        }
    }

    @Test
    void oneFailingDomainDoesNotAffectOthers() {
        acme.unreachable.add("bad.example.com");
        createSite("bad.example.com\",\"" + DOMAIN, "/", "a");

        worker.runOnce();

        assertThat(certificates.findStatuses(1)).satisfiesExactly(
                bad -> {
                    assertThat(bad.getState()).isEqualTo(CertificateState.FAILED);
                    assertThat(bad.getLastError()).contains("Connection refused");
                    assertThat(bad.getNextAttemptAt()).isCloseTo(in(Duration.ofMinutes(15)), within(1, ChronoUnit.MINUTES));
                },
                good -> assertThat(good.getState()).isEqualTo(CertificateState.ACTIVE));
        // 没有证书的域名继续允许 HTTP
        assertThat(kong.config).containsOnlyOnce("https_redirect_status_code: 308");
        assertThat(count("acme_challenges")).isZero();
    }

    @Test
    void waitsLongerAfterEachFailureAndCanBeRetriedManually() {
        acme.unreachable.add(DOMAIN);
        createSite(DOMAIN, "/", "a");
        worker.runOnce();
        worker.runOnce(); // 还没到重试时间
        assertThat(certificates.countFailures(DOMAIN)).isEqualTo(1);
        assertThat(retry()).hasStatus(409);

        makeDue();
        worker.runOnce();
        assertThat(status().getNextAttemptAt()).isCloseTo(in(Duration.ofHours(1)), within(1, ChronoUnit.MINUTES));

        acme.unreachable.clear();
        jdbc.sql("update certificates set last_attempt_at = now() - interval '16 minutes'").update();
        assertThat(retry()).hasStatusOk();
        worker.runOnce();
        assertThat(status().getState()).isEqualTo(CertificateState.ACTIVE);
        assertThat(certificates.countFailures(DOMAIN)).isZero();
    }

    @Test
    void renewsWhenDue() {
        createSite(DOMAIN, "/", "a");
        worker.runOnce();
        String first = kongCertificates().getFirst().get("cert").toString();
        assertThat(status().getNextAttemptAt()).isBetween(acme.renewalStart, acme.renewalEnd);
        worker.runOnce();
        assertThat(acme.issued).as("没到时间不续期").isEqualTo(1);

        makeDue();
        worker.runOnce();

        assertThat(acme.issued).isEqualTo(2);
        assertThat(acme.replaces).hasSize(1);
        assertThat(kongCertificates()).hasSize(1).first()
                .satisfies(entry -> assertThat(entry.get("cert")).isNotEqualTo(first));
    }

    @Test
    void renewsAsPlainOrderWhenReplacesIsRejected() {
        createSite(DOMAIN, "/", "a");
        worker.runOnce();
        acme.rejectReplaces = true;
        makeDue();
        worker.runOnce();
        assertThat(acme.issued).isEqualTo(2);
    }

    @Test
    void keepsOldCertificateWhenRenewalFails() {
        createSite(DOMAIN, "/", "a");
        worker.runOnce();
        String before = kong.config;
        acme.unreachable.add(DOMAIN);
        makeDue();

        worker.runOnce();

        assertThat(kong.config).isEqualTo(before);
        assertThat(status().getState()).isEqualTo(CertificateState.ACTIVE);
        assertThat(status().getLastError()).contains("Connection refused");
    }

    @Test
    void renewsEarlyWhenCertificateAuthorityAsks() {
        createSite(DOMAIN, "/", "a");
        worker.runOnce();
        acme.renewalStart = Instant.now().minus(Duration.ofHours(2));
        acme.renewalEnd = Instant.now().minus(Duration.ofHours(1));
        worker.runOnce();
        assertThat(acme.issued).as("12 小时内不重复查询").isEqualTo(1);

        jdbc.sql("update certificates set renewal_checked_at = now() - interval '13 hours'").update();
        worker.runOnce();
        worker.runOnce();
        assertThat(acme.issued).as("新证书不会马上又续期").isEqualTo(2);
    }

    @Test
    void reissuesAfterSwitchingCertificateAuthority() {
        createSite(DOMAIN, "/", "a");
        worker.runOnce();
        jdbc.sql("update certificates set directory = 'acme://old'").update();
        worker.runOnce();
        assertThat(acme.issued).isEqualTo(2);
        assertThat(acme.replaces).as("旧证书不属于当前机构").isEmpty();
    }

    @Test
    void registersAgainWhenAccountWasDeleted() {
        createSite(DOMAIN, "/", "a");
        worker.runOnce();
        acme.forgetAccounts();
        makeDue();
        worker.runOnce();
        assertThat(acme.issued).isEqualTo(2);
        assertThat(count("acme_accounts")).isEqualTo(1);
    }

    @Test
    void respectsRetryAfterWhenRateLimited() {
        acme.rateLimited = true;
        createSite(DOMAIN, "/", "a");
        worker.runOnce();
        assertThat(status().getLastError()).contains("too many certificates");
        assertThat(status().getNextAttemptAt()).isCloseTo(in(Duration.ofDays(2)), within(1, ChronoUnit.MINUTES));
    }

    @Test
    void recordsFailureWhenKongDoesNotLoadTheCertificate() {
        createSite(DOMAIN, "/", "a");
        String before = kong.config;
        kong.mode = Mode.ERROR;
        worker.runOnce();
        assertThat(status().getState()).isEqualTo(CertificateState.FAILED);
        assertThat(status().getLastError()).contains("Kong");
        assertThat(kong.config).isEqualTo(before);
    }

    @Test
    void editingSiteKeepsCertificatesOfRemainingDomains() {
        createSite("b.example.com\",\"" + DOMAIN, "/", "a");
        worker.runOnce();
        assertThat(acme.issued).isEqualTo(2);

        assertThat(call(HttpMethod.PUT, "/api/v1/sites/1", site(DOMAIN + "\",\"c.example.com", "/v2/", "a")))
                .hasStatusOk().bodyText().contains("[\"a.example.com\",\"c.example.com\"]");
        worker.runOnce();

        assertThat(acme.issued).as("只为新增的域名签发").isEqualTo(3);
        assertThat(kongCertificates()).extracting(entry -> entry.get("snis").toString())
                .containsExactly("[{name=a.example.com}]", "[{name=c.example.com}]");
    }

    @Test
    void deletingSiteRemovesCertificates() {
        createSite(DOMAIN, "/", "a");
        worker.runOnce();
        call(HttpMethod.DELETE, "/api/v1/sites/1", null);
        assertThat(count("certificates")).isZero();
        assertThat(kong.config).doesNotContain("certificates:");
        assertThat(list()).hasStatus(404);
    }

    private MvcTestResult list() {
        return call(HttpMethod.GET, "/api/v1/sites/1/certificates", null);
    }

    private MvcTestResult retry() {
        return call(HttpMethod.POST, "/api/v1/sites/1/certificates/retry", null);
    }

    private CertificateStatus status() {
        return certificates.findStatuses(1).getFirst();
    }

    private void makeDue() {
        jdbc.sql("update certificates set next_attempt_at = now()").update();
    }
}
