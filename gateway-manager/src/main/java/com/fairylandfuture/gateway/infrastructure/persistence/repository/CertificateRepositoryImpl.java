package com.fairylandfuture.gateway.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fairylandfuture.gateway.domain.model.certificate.valueobject.CertificateStatus;
import com.fairylandfuture.gateway.domain.model.certificate.valueobject.IssuedCertificate;
import com.fairylandfuture.gateway.domain.model.certificate.valueobject.RenewalCandidate;
import com.fairylandfuture.gateway.domain.repository.CertificateRepository;
import com.fairylandfuture.gateway.infrastructure.persistence.dataobject.certificate.CertificateDO;
import com.fairylandfuture.gateway.infrastructure.persistence.mapper.CertificateMapper;
import com.fairylandfuture.gateway.infrastructure.shared.SecretCipher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
class CertificateRepositoryImpl implements CertificateRepository {

    private final CertificateMapper certificates;
    private final SecretCipher cipher;

    private static CertificateStatus toStatus(CertificateDO row) {
        return new CertificateStatus(row.getDomain(), row.getExpiresAt(), row.getNextAttemptAt(), row.getLastError());
    }

    @Override
    public List<IssuedCertificate> findAll() {
        return certificates.selectList(Wrappers.<CertificateDO>lambdaQuery()
                        .select(CertificateDO::getDomain, CertificateDO::getChain, CertificateDO::getPrivateKey)
                        .isNotNull(CertificateDO::getChain).orderByAsc(CertificateDO::getDomain)).stream()
                .map(row -> new IssuedCertificate(row.getDomain(), row.getChain(),
                        cipher.decrypt(row.getDomain(), row.getPrivateKey())))
                .toList();
    }

    @Override
    public Optional<CertificateStatus> findStatus(String domain) {
        return findRow(domain).map(CertificateRepositoryImpl::toStatus);
    }

    @Override
    public List<CertificateStatus> findStatuses(long siteId) {
        return certificates.selectStatuses(siteId).stream().map(CertificateRepositoryImpl::toStatus).toList();
    }

    @Override
    public void createMissing(String adminDomain) {
        certificates.insertMissing();
        if (adminDomain != null) {
            certificates.insertAdminDomain(adminDomain);
        }
    }

    @Override
    public void removeFormerAdminDomains(String adminDomain) {
        certificates.deleteFormerAdminDomains(adminDomain);
    }

    @Override
    public List<String> findDue(String directory) {
        return certificates.selectDue(directory);
    }

    @Override
    public Optional<String> findChain(String domain, String directory) {
        return Optional.ofNullable(certificates.selectOne(Wrappers.<CertificateDO>lambdaQuery()
                        .select(CertificateDO::getChain)
                        .eq(CertificateDO::getDomain, domain).eq(CertificateDO::getDirectory, directory)))
                .map(CertificateDO::getChain);
    }

    @Override
    public void markAttempt(String domain, Instant nextAttempt) {
        certificates.markAttempt(domain, nextAttempt);
    }

    @Override
    public void saveIssued(IssuedCertificate certificate, String directory, Instant expiresAt, Instant renewAt) {
        CertificateDO row = new CertificateDO();
        row.setDomain(certificate.getDomain());
        row.setDirectory(directory);
        row.setChain(certificate.getChain());
        row.setPrivateKey(cipher.encrypt(certificate.getDomain(), certificate.getPrivateKey()));
        row.setExpiresAt(expiresAt);
        row.setNextAttemptAt(renewAt);
        certificates.updateIssued(row);
    }

    @Override
    public int countFailures(String domain) {
        return findRow(domain).map(CertificateDO::getFailures).orElse(0);
    }

    @Override
    public void saveFailure(String domain, String error, Instant nextAttempt) {
        certificates.updateFailure(domain, error, nextAttempt);
    }

    @Override
    public int retryFailed(List<String> domains, Instant lastAttemptBefore) {
        return certificates.update(Wrappers.<CertificateDO>lambdaUpdate()
                .setSql("next_attempt_at = now(), updated_at = now()")
                .in(CertificateDO::getDomain, domains)
                .isNotNull(CertificateDO::getLastError)
                .lt(CertificateDO::getLastAttemptAt, lastAttemptBefore));
    }

    @Override
    public List<RenewalCandidate> findRenewalCandidates(String directory, Instant checkedBefore) {
        return certificates.selectList(Wrappers.<CertificateDO>lambdaQuery()
                        .select(CertificateDO::getDomain, CertificateDO::getChain)
                        .eq(CertificateDO::getDirectory, directory)
                        .isNull(CertificateDO::getLastError)
                        .lt(CertificateDO::getRenewalCheckedAt, checkedBefore)
                        .orderByAsc(CertificateDO::getRenewalCheckedAt)).stream()
                .map(row -> new RenewalCandidate(row.getDomain(), row.getChain())).toList();
    }

    @Override
    public void saveRenewalCheck(String domain, Instant renewAt) {
        certificates.updateRenewalCheck(domain, renewAt);
    }

    private Optional<CertificateDO> findRow(String domain) {
        return Optional.ofNullable(certificates.selectOne(
                Wrappers.<CertificateDO>lambdaQuery().eq(CertificateDO::getDomain, domain)));
    }
}
