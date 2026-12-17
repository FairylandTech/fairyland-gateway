package com.fairylandfuture.gateway.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fairylandfuture.gateway.infrastructure.persistence.dataobject.certificate.CertificateDO;
import org.apache.ibatis.annotations.*;

import java.time.Instant;
import java.util.List;

public interface CertificateMapper extends BaseMapper<CertificateDO> {

    @Select("""
            select d.domain, c.expires_at, c.next_attempt_at, c.last_error, c.last_attempt_at, c.waiting_dns
            from site_domains d left join certificates c on c.domain = d.domain
            where d.site_id = #{siteId} order by d.position""")
    List<CertificateDO> selectStatuses(long siteId);

    /**
     * 跳过正在被移除的域名,否则外键检查会失败,影响同一轮里的其他域名。移除被撤销时,下一轮再处理。
     */
    @Insert("""
            insert into certificates (domain, site_domain)
            select d.domain, d.domain from site_domains d
            where not exists (select 1 from certificates c where c.domain = d.domain)
            for key share of d skip locked
            on conflict do nothing""")
    void insertMissing();

    @Insert("insert into certificates (domain) values (#{domain}) on conflict do nothing")
    void insertAdminDomain(String domain);

    /**
     * 管理域名的证书不属于任何站点,site_domain 为空。
     */
    @Delete("""
            delete from certificates
            where site_domain is null and domain is distinct from #{adminDomain,jdbcType=VARCHAR}::text""")
    void deleteFormerAdminDomains(@Param("adminDomain") String adminDomain);

    @Select("""
            select domain from certificates
            where next_attempt_at <= now() or (directory <> #{directory} and last_error is null)
            order by next_attempt_at, domain""")
    List<String> selectDue(String directory);

    @Update("""
            update certificates
            set last_attempt_at = now(), next_attempt_at = #{nextAttempt}, waiting_dns = false,
                last_error = case when waiting_dns then null else last_error end, updated_at = now()
            where domain = #{domain}""")
    int markAttempt(@Param("domain") String domain, @Param("nextAttempt") Instant nextAttempt);

    @Update("""
            update certificates
            set directory = #{directory}, chain = #{chain}, private_key = #{privateKey}, expires_at = #{expiresAt},
                failures = 0, last_error = null, next_attempt_at = #{nextAttemptAt}, renewal_checked_at = now(),
                updated_at = now()
            where domain = #{domain}""")
    void updateIssued(CertificateDO certificate);

    @Update("""
            update certificates
            set failures = failures + 1, last_error = #{error}, next_attempt_at = #{nextAttempt}, updated_at = now()
            where domain = #{domain}""")
    void updateFailure(@Param("domain") String domain, @Param("error") String error,
                       @Param("nextAttempt") Instant nextAttempt);

    @Update("""
            update certificates
            set waiting_dns = true, last_error = #{problem}, next_attempt_at = #{nextCheck}, updated_at = now()
            where domain = #{domain}""")
    void updateWaitingDns(@Param("domain") String domain, @Param("problem") String problem,
                          @Param("nextCheck") Instant nextCheck);

    /**
     * renewAt 为 null 时保持原来的时间。
     */
    @Update("""
            update certificates
            set renewal_checked_at = now(),
                next_attempt_at = coalesce(#{renewAt,jdbcType=TIMESTAMP}::timestamptz, next_attempt_at),
                updated_at = now()
            where domain = #{domain}""")
    void updateRenewalCheck(@Param("domain") String domain, @Param("renewAt") Instant renewAt);
}
