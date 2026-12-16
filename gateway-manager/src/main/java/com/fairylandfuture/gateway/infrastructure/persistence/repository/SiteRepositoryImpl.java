package com.fairylandfuture.gateway.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fairylandfuture.gateway.domain.model.site.SiteDomain;
import com.fairylandfuture.gateway.domain.model.site.valueobject.DomainName;
import com.fairylandfuture.gateway.domain.model.site.valueobject.RulePath;
import com.fairylandfuture.gateway.domain.model.site.valueobject.SiteRule;
import com.fairylandfuture.gateway.domain.repository.SiteRepository;
import com.fairylandfuture.gateway.infrastructure.persistence.dataobject.site.SiteDO;
import com.fairylandfuture.gateway.infrastructure.persistence.dataobject.site.SiteHostDO;
import com.fairylandfuture.gateway.infrastructure.persistence.dataobject.site.SiteRuleDO;
import com.fairylandfuture.gateway.infrastructure.persistence.mapper.SiteHostMapper;
import com.fairylandfuture.gateway.infrastructure.persistence.mapper.SiteMapper;
import com.fairylandfuture.gateway.infrastructure.persistence.mapper.SiteRuleMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static java.util.stream.Collectors.groupingBy;

@Repository
@RequiredArgsConstructor
class SiteRepositoryImpl implements SiteRepository {

    private final SiteMapper sites;
    private final SiteHostMapper domains;
    private final SiteRuleMapper rules;

    private static SiteDO toRow(SiteDomain site) {
        SiteDO row = new SiteDO();
        row.setId(site.getId());
        row.setName(site.getName());
        row.setOwnerId(site.getOwnerId());
        row.setForceHttps(site.isForceHttps());
        return row;
    }

    private static SiteDomain toDomain(SiteDO row, List<SiteHostDO> domains, List<SiteRuleDO> rules) {
        return SiteDomain.builder()
                .id(row.getId())
                .name(row.getName())
                .ownerId(row.getOwnerId())
                .ownerName(row.getOwnerName())
                .domains(domains.stream().map(domain -> DomainName.restore(domain.getDomain())).toList())
                .forceHttps(row.getForceHttps())
                .rules(rules.stream().map(SiteRepositoryImpl::toDomain).toList())
                .currentRelease(row.getCurrentRelease())
                .enabled(row.getEnabled())
                .createdAt(row.getCreatedAt())
                .updatedAt(row.getUpdatedAt())
                .build();
    }

    private static SiteRule toDomain(SiteRuleDO row) {
        RulePath path = RulePath.restore(row.getPath());
        return switch (row.getType()) {
            case PROXY -> SiteRule.proxy(path, row.getUpstreamId(), row.getUpstreamName(), row.getWebsocket());
            case STATIC -> SiteRule.staticFiles(path, row.getSpaFallback());
        };
    }

    private static List<String> values(List<DomainName> names) {
        return names.stream().map(DomainName::getValue).toList();
    }

    @Override
    public List<SiteDomain> findAll() {
        Map<Long, List<SiteHostDO>> domainsBySite = domains.selectList(Wrappers.<SiteHostDO>lambdaQuery()
                        .orderByAsc(SiteHostDO::getSiteId, SiteHostDO::getPosition)).stream()
                .collect(groupingBy(SiteHostDO::getSiteId));
        Map<Long, List<SiteRuleDO>> rulesBySite = rules.selectWithUpstream(null).stream()
                .collect(groupingBy(SiteRuleDO::getSiteId));
        return sites.selectAllWithOwner().stream()
                .map(row -> toDomain(row, domainsBySite.getOrDefault(row.getId(), List.of()),
                        rulesBySite.getOrDefault(row.getId(), List.of())))
                .toList();
    }

    @Override
    public Optional<SiteDomain> findById(long id) {
        return Optional.ofNullable(sites.selectWithOwner(id))
                .map(row -> toDomain(row, domains.selectList(Wrappers.<SiteHostDO>lambdaQuery()
                                .eq(SiteHostDO::getSiteId, id).orderByAsc(SiteHostDO::getPosition)),
                        rules.selectWithUpstream(id)));
    }

    @Override
    public boolean isOwner(long siteId, long userId) {
        return sites.exists(Wrappers.<SiteDO>lambdaQuery().eq(SiteDO::getId, siteId).eq(SiteDO::getOwnerId, userId));
    }

    @Override
    public List<String> findOccupied(List<DomainName> names, Long exceptSiteId) {
        return domains.selectList(Wrappers.<SiteHostDO>lambdaQuery()
                        .in(SiteHostDO::getDomain, values(names))
                        .ne(exceptSiteId != null, SiteHostDO::getSiteId, exceptSiteId)
                        .orderByAsc(SiteHostDO::getDomain)).stream()
                .map(SiteHostDO::getDomain).toList();
    }

    @Override
    public Optional<String> findNameByDomain(DomainName domain) {
        return Optional.ofNullable(sites.selectNameByDomain(domain.getValue()));
    }

    @Override
    public long add(SiteDomain site) {
        SiteDO row = toRow(site);
        sites.insert(row);
        saveChildren(row.getId(), site);
        return row.getId();
    }

    @Override
    public void update(SiteDomain site) {
        sites.updateDefinition(toRow(site));
        // 保留的域名不能先删后加,否则它的证书会被一起删除
        domains.delete(Wrappers.<SiteHostDO>lambdaQuery()
                .eq(SiteHostDO::getSiteId, site.getId())
                .notIn(SiteHostDO::getDomain, values(site.getDomains())));
        rules.delete(Wrappers.<SiteRuleDO>lambdaQuery().eq(SiteRuleDO::getSiteId, site.getId()));
        saveChildren(site.getId(), site);
    }

    @Override
    public void remove(long id) {
        sites.deleteById(id);
    }

    private void saveChildren(long siteId, SiteDomain site) {
        for (int i = 0; i < site.getDomains().size(); i++) {
            SiteHostDO row = new SiteHostDO();
            row.setDomain(site.getDomains().get(i).getValue());
            row.setSiteId(siteId);
            row.setPosition(i);
            domains.upsert(row);
        }
        for (int i = 0; i < site.getRules().size(); i++) {
            SiteRule rule = site.getRules().get(i);
            SiteRuleDO row = new SiteRuleDO();
            row.setSiteId(siteId);
            row.setPosition(i);
            row.setPath(rule.getPath().getValue());
            row.setType(rule.getType());
            row.setUpstreamId(rule.getUpstreamId());
            row.setWebsocket(rule.isWebsocket());
            row.setSpaFallback(rule.isSpaFallback());
            rules.insert(row);
        }
    }
}
