package com.fairylandfuture.gateway.domain.model.proxy.valueobject;

import com.fairylandfuture.gateway.domain.model.certificate.valueobject.IssuedCertificate;
import com.fairylandfuture.gateway.domain.model.site.SiteDomain;
import com.fairylandfuture.gateway.domain.model.site.valueobject.AdminHost;
import com.fairylandfuture.gateway.domain.model.site.valueobject.SiteAccessKey;
import com.fairylandfuture.gateway.domain.model.upstream.UpstreamDomain;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;

/**
 * 某一时刻的全部业务数据,用来生成完整的代理配置。
 */
@Getter
@AllArgsConstructor
public class ProxyConfiguration {

    private final List<UpstreamDomain> upstreams;
    private final List<SiteDomain> sites;
    private final List<SiteAccessKey> accessKeys;
    private final List<IssuedCertificate> certificates;
    private final AdminHost adminDomain;
}
