package com.gateway.manager.certificate;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CertificateRepository {

    private final JdbcClient jdbc;
    private final SecretCipher cipher;

    CertificateRepository(JdbcClient jdbc, SecretCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    /** 全部可用的证书,包括已过期但还没续期成功的。 */
    public List<Certificate> findAll() {
        return jdbc.sql("select domain, chain, private_key from certificates where chain is not null order by domain")
                .query((rs, n) -> new Certificate(rs.getString(1), rs.getString(2),
                        cipher.decrypt(rs.getString(1), rs.getBytes(3))))
                .list();
    }

    public Optional<CertificateStatus> findStatus(String domain) {
        return jdbc.sql("select domain, expires_at, next_attempt_at, last_error from certificates where domain = ?")
                .param(domain).query(CertificateRepository::status).optional();
    }

    List<CertificateStatus> findStatuses(long siteId) {
        return jdbc.sql("""
                        select d.domain, c.expires_at, c.next_attempt_at, c.last_error
                        from site_domains d left join certificates c on c.domain = d.domain
                        where d.site_id = ? order by d.position""")
                .param(siteId)
                .query(CertificateRepository::status).list();
    }

    /** 为新绑定的域名建立记录,随后会被 {@link #findDue} 选中。adminDomain 可以为 null。 */
    void createMissing(String adminDomain) {
        jdbc.sql("""
                insert into certificates (domain, site_domain) select domain, domain from site_domains
                on conflict do nothing""").update();
        if (adminDomain != null) {
            jdbc.sql("insert into certificates (domain) values (?) on conflict do nothing").param(adminDomain).update();
        }
    }

    /** 需要签发或续期的域名。更换证书机构(如从测试环境换到正式环境)后,旧证书立即重新签发。 */
    List<String> findDue(String directory) {
        return jdbc.sql("""
                        select domain from certificates
                        where next_attempt_at <= now()
                           or (directory <> ? and last_error is null)
                        order by next_attempt_at, domain""")
                .param(directory).query(String.class).list();
    }

    /** 由指定证书机构签发的当前证书。 */
    Optional<String> findChain(String domain, String directory) {
        return jdbc.sql("select chain from certificates where domain = ? and directory = ?")
                .params(domain, directory).query(String.class).optional();
    }

    /** 申请前先推迟下次时间。即使进程在申请途中反复崩溃,也不会连续请求证书机构。 */
    void markAttempt(String domain, Instant nextAttempt) {
        jdbc.sql("update certificates set last_attempt_at = now(), next_attempt_at = ? where domain = ?")
                .params(Timestamp.from(nextAttempt), domain).update();
    }

    void saveIssued(Certificate certificate, String directory, Instant expiresAt, Instant renewAt) {
        jdbc.sql("""
                        update certificates
                        set directory = ?, chain = ?, private_key = ?, expires_at = ?, failures = 0, last_error = null,
                            next_attempt_at = ?, renewal_checked_at = now()
                        where domain = ?""")
                .params(directory, certificate.chain(), cipher.encrypt(certificate.domain(), certificate.privateKey()),
                        Timestamp.from(expiresAt), Timestamp.from(renewAt), certificate.domain())
                .update();
    }

    int failures(String domain) {
        return jdbc.sql("select failures from certificates where domain = ?")
                .param(domain).query(Integer.class).optional().orElse(0);
    }

    void saveFailure(String domain, String error, Instant nextAttempt) {
        jdbc.sql("""
                        update certificates set failures = failures + 1, last_error = ?, next_attempt_at = ?
                        where domain = ?""")
                .params(error, Timestamp.from(nextAttempt), domain).update();
    }

    /** 让失败的证书立即重试,返回受影响的数量。最近尝试过的不处理,避免超出证书机构的频率限制。 */
    int retryFailed(List<String> domains, Instant lastAttemptBefore) {
        return jdbc.sql("""
                        update certificates set next_attempt_at = now()
                        where domain in (:domains) and last_error is not null and last_attempt_at < :before""")
                .param("domains", domains).param("before", Timestamp.from(lastAttemptBefore)).update();
    }

    record RenewalCheck(String domain, String chain) {
    }

    List<RenewalCheck> findRenewalChecks(String directory, Instant checkedBefore) {
        return jdbc.sql("""
                        select domain, chain from certificates
                        where directory = ? and last_error is null and renewal_checked_at < ?
                        order by renewal_checked_at""")
                .params(directory, Timestamp.from(checkedBefore))
                .query((rs, n) -> new RenewalCheck(rs.getString(1), rs.getString(2))).list();
    }

    /** renewAt 为 null 时保持原来的续期时间。 */
    void saveRenewalCheck(String domain, Instant renewAt) {
        jdbc.sql("""
                        update certificates
                        set renewal_checked_at = now(), next_attempt_at = coalesce(?::timestamptz, next_attempt_at)
                        where domain = ?""")
                .params(renewAt == null ? null : Timestamp.from(renewAt), domain).update();
    }

    private static CertificateStatus status(ResultSet rs, int row) throws SQLException {
        return CertificateStatus.of(
                rs.getString(1), instant(rs.getTimestamp(2)), instant(rs.getTimestamp(3)), rs.getString(4));
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
