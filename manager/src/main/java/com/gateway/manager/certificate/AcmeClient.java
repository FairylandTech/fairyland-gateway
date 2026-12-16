package com.gateway.manager.certificate;

import com.gateway.manager.GatewayProperties;
import com.gateway.manager.certificate.AcmeRepository.Account;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.net.URI;
import java.security.KeyPair;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.shredzone.acme4j.AccountBuilder;
import org.shredzone.acme4j.Authorization;
import org.shredzone.acme4j.Login;
import org.shredzone.acme4j.Order;
import org.shredzone.acme4j.Problem;
import org.shredzone.acme4j.RenewalInfo;
import org.shredzone.acme4j.Session;
import org.shredzone.acme4j.Status;
import org.shredzone.acme4j.challenge.Http01Challenge;
import org.shredzone.acme4j.exception.AcmeException;
import org.shredzone.acme4j.exception.AcmeNotSupportedException;
import org.shredzone.acme4j.exception.AcmeRateLimitedException;
import org.shredzone.acme4j.exception.AcmeServerException;
import org.shredzone.acme4j.util.KeyPairUtils;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 与证书机构交互:注册账号、验证域名、签发证书。 */
@Component
class AcmeClient {

    private static final Duration TIMEOUT = Duration.ofMinutes(2);
    private static final String CURVE = "secp256r1";

    static {
        Security.addProvider(new BouncyCastleProvider()); // acme4j 生成密钥时需要
    }

    private final GatewayProperties.Acme properties;
    private final AcmeRepository repository;
    private final Session session;

    AcmeClient(GatewayProperties properties, AcmeRepository repository) {
        this.properties = properties.acme();
        this.repository = repository;
        this.session = new Session(this.properties.directory());
        this.session.networkSettings().setTimeout(Duration.ofSeconds(30));
    }

    String directory() {
        return properties.directory().toString();
    }

    /** replaced 是要续期的旧证书,首次签发时为 null。 */
    Certificate issue(String domain, X509Certificate replaced) throws AcmeException, InterruptedException {
        try {
            return issue(login(), domain, replaced);
        } catch (AcmeServerException e) {
            if (!isType(e, "accountDoesNotExist")) {
                throw e;
            }
            // 证书机构已删除账号(测试环境会定期清理),重新注册
            repository.deleteAccount(directory());
            return issue(login(), domain, replaced);
        }
    }

    /** 证书机构建议的续期时间段。不支持时返回空。 */
    Optional<RenewalInfo> renewalInfo(X509Certificate certificate) throws AcmeException {
        try {
            RenewalInfo info = login().bindRenewalInfo(certificate);
            info.fetch();
            return Optional.of(info);
        } catch (AcmeNotSupportedException e) {
            return Optional.empty();
        }
    }

    private Certificate issue(Login login, String domain, X509Certificate replaced)
            throws AcmeException, InterruptedException {
        Order order = createOrder(login, domain, replaced);
        for (Authorization authorization : order.getAuthorizations()) {
            authorize(authorization);
        }
        order.waitUntilReady(TIMEOUT);
        KeyPair keyPair = KeyPairUtils.createECKeyPair(CURVE);
        order.execute(keyPair);
        if (order.waitForCompletion(TIMEOUT) != Status.VALID) {
            throw new AcmeException(order.getError().map(AcmeClient::describe).orElse("证书机构没有说明原因"));
        }
        StringWriter chain = new StringWriter();
        try {
            order.getCertificate().writeCertificate(chain);
        } catch (IOException e) {
            throw new AcmeException("读取证书失败", e);
        }
        return new Certificate(domain, chain.toString(), Pem.privateKey(keyPair.getPrivate()));
    }

    private static Order createOrder(Login login, String domain, X509Certificate replaced) throws AcmeException {
        if (replaced != null) {
            try {
                // 说明这是续期,Let's Encrypt 对此放宽频率限制
                return login.newOrder().domain(domain).replaces(replaced).create();
            } catch (AcmeNotSupportedException e) {
                // 证书机构不支持,按普通订单申请
            } catch (AcmeServerException e) {
                if (e instanceof AcmeRateLimitedException || isType(e, "accountDoesNotExist")) {
                    throw e;
                }
                // 例如旧证书已经被替换过(上次签发成功但没保存),按普通订单申请
            }
        }
        return login.newOrder().domain(domain).create();
    }

    private void authorize(Authorization authorization) throws AcmeException, InterruptedException {
        if (authorization.getStatus() == Status.VALID) {
            return;
        }
        Http01Challenge challenge = authorization.findChallenge(Http01Challenge.class)
                .orElseThrow(() -> new AcmeException("证书机构没有提供 HTTP 验证方式"));
        repository.saveChallenge(challenge.getToken(), challenge.getAuthorization());
        try {
            challenge.trigger();
            if (challenge.waitForCompletion(TIMEOUT) != Status.VALID) {
                throw new AcmeException("域名验证失败:"
                        + challenge.getError().map(AcmeClient::describe).orElse("证书机构没有说明原因"));
            }
        } finally {
            repository.deleteChallenge(challenge.getToken());
        }
    }

    private Login login() throws AcmeException {
        Optional<Account> stored = repository.findAccount(directory());
        try {
            if (stored.isPresent()) {
                KeyPair keyPair = KeyPairUtils.readKeyPair(new StringReader(stored.get().privateKey()));
                return session.login(URI.create(stored.get().url()).toURL(), keyPair);
            }
            KeyPair keyPair = KeyPairUtils.createECKeyPair(CURVE);
            AccountBuilder builder = new AccountBuilder().agreeToTermsOfService().useKeyPair(keyPair);
            if (StringUtils.hasText(properties.email())) {
                builder.addEmail(properties.email());
            }
            Login login = builder.createLogin(session);
            StringWriter privateKey = new StringWriter();
            KeyPairUtils.writeKeyPair(keyPair, privateKey);
            repository.saveAccount(directory(),
                    new Account(login.getAccount().getLocation().toString(), privateKey.toString()));
            return login;
        } catch (IOException e) {
            throw new AcmeException("ACME 账号无法读取", e);
        }
    }

    private static boolean isType(AcmeServerException e, String type) {
        return e.getType().toString().endsWith(":" + type);
    }

    private static String describe(Problem problem) {
        return problem.getDetail().orElseGet(() -> problem.getType().toString());
    }
}
