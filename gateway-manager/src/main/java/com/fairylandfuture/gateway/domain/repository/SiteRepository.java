package com.fairylandfuture.gateway.domain.repository;

import com.fairylandfuture.gateway.domain.model.site.SiteDomain;
import com.fairylandfuture.gateway.domain.model.site.valueobject.DomainName;

import java.util.List;
import java.util.Optional;

public interface SiteRepository {

    /**
     * 按编号排序。
     */
    List<SiteDomain> findAll();

    Optional<SiteDomain> findById(long id);

    boolean isOwner(long siteId, long userId);

    /**
     * 返回已被其他站点占用的域名。exceptSiteId 为 null 时检查全部站点。
     */
    List<String> findOccupied(List<DomainName> domains, Long exceptSiteId);

    /**
     * 使用该域名的站点名称。
     */
    Optional<String> findNameByDomain(DomainName domain);

    /**
     * 返回新站点的编号。
     */
    long add(SiteDomain site);

    void update(SiteDomain site);

    void remove(long id);
}
