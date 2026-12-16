package com.gateway.manager.kong;

import com.gateway.manager.certificate.CertificateRepository;
import com.gateway.manager.kong.KongConfigRenderer.AdminAccess;
import com.gateway.manager.site.AdminDomain;
import com.gateway.manager.site.SiteRepository;
import com.gateway.manager.upstream.UpstreamRepository;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.DigestUtils;

/** 保证数据库、Kong 和 kong.yml 三者一致。数据库是唯一的数据来源。 */
@Service
public class ConfigPublisher {

    /** kongReachable 为 false 时 inSync 一定为 false。 */
    public record Status(boolean kongReachable, boolean inSync) {
    }

    private static final Logger log = LoggerFactory.getLogger(ConfigPublisher.class);
    private static final long LOCK_KEY = 0x6B6F6E67; // "kong"

    private final TransactionTemplate transaction;
    private final JdbcClient jdbc;
    private final UpstreamRepository upstreams;
    private final SiteRepository sites;
    private final CertificateRepository certificates;
    private final AdminDomain adminDomain;
    private final KongConfigRenderer renderer;
    private final KongClient kong;
    private final KongConfigFile file;

    ConfigPublisher(TransactionTemplate transaction, JdbcClient jdbc, UpstreamRepository upstreams,
                    SiteRepository sites, CertificateRepository certificates, AdminDomain adminDomain,
                    KongConfigRenderer renderer, KongClient kong, KongConfigFile file) {
        this.transaction = transaction;
        this.jdbc = jdbc;
        this.upstreams = upstreams;
        this.sites = sites;
        this.certificates = certificates;
        this.adminDomain = adminDomain;
        this.renderer = renderer;
        this.kong = kong;
        this.file = file;
    }

    /**
     * 执行一次修改并让它在 Kong 生效。所有影响 Kong 配置的修改都要经过这里。
     * 修改失败或 Kong 不接受时,数据库回滚并抛出异常。
     */
    public <T> T change(Supplier<T> change) {
        return transaction.execute(status -> {
            lock();
            T result = change.get();
            String yaml = render();
            kong.load(yaml);
            file.write(yaml);
            return result;
        });
    }

    /** 处理超时但实际已生效、提交前断电、Kong 被重启等情况。 */
    @Scheduled(initialDelayString = "${gateway.reconcile-initial-delay}", fixedDelayString = "${gateway.reconcile-interval}")
    void reconcile() {
        try {
            transaction.executeWithoutResult(status -> {
                lock();
                String yaml = render();
                if (!md5(yaml).equals(kong.currentHash())) {
                    kong.load(yaml);
                    log.info("Kong 的配置与数据库不一致,已重新下发");
                }
                if (!file.contains(yaml)) {
                    file.write(yaml);
                    log.info("kong.yml 与数据库不一致,已重新写入");
                }
            });
        } catch (KongUnavailableException e) {
            log.warn("无法连接 Kong,稍后重试:{}", e.getMessage());
        }
    }

    public Status status() {
        try {
            return new Status(true, md5(render()).equals(kong.currentHash()));
        } catch (KongUnavailableException e) {
            return new Status(false, false);
        }
    }

    /** 同一时间只允许一次变更。锁在事务结束时自动释放。 */
    private void lock() {
        jdbc.sql("select pg_advisory_xact_lock(?)").param(LOCK_KEY).query((rs, n) -> n).list();
    }

    private String render() {
        return renderer.render(upstreams.findAll(), sites.findAll(), certificates.findAll(),
                adminDomain.name().map(name -> new AdminAccess(name, adminDomain.allow())).orElse(null));
    }

    private static String md5(String text) {
        return DigestUtils.md5DigestAsHex(text.getBytes(StandardCharsets.UTF_8));
    }
}
