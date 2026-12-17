package com.fairylandfuture.gateway.domain.model.site;

import com.fairylandfuture.gateway.common.enums.SiteRuleType;
import com.fairylandfuture.gateway.domain.model.site.valueobject.DomainName;
import com.fairylandfuture.gateway.domain.model.site.valueobject.IpAccess;
import com.fairylandfuture.gateway.domain.model.site.valueobject.SiteRule;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 站点,聚合根。包含绑定的域名、IP 黑白名单和转发规则。
 */
@Getter
@Builder
public class SiteDomain {

    /**
     * 保存之前为 null。
     */
    private final Long id;
    /**
     * 正在使用的发布版本,没有发布过时为 null。
     */
    private final Integer currentRelease;
    private final boolean enabled;
    private final Instant createdAt;
    private final Instant updatedAt;
    private String name;
    private long ownerId;
    /**
     * 所有者的用户名,只用于显示。
     */
    private String ownerName;
    private List<DomainName> domains;
    private boolean forceHttps;
    @Builder.Default
    private IpAccess ipAccess = IpAccess.NONE;
    private List<SiteRule> rules;

    public static SiteDomain create(String name, long ownerId, List<DomainName> domains, boolean forceHttps,
                                    IpAccess ipAccess, List<SiteRule> rules) {
        return SiteDomain.builder().name(name).ownerId(ownerId).domains(domains).forceHttps(forceHttps)
                .ipAccess(ipAccess).rules(rules).enabled(true).build();
    }

    public void modify(String name, long ownerId, List<DomainName> domains, boolean forceHttps,
                       IpAccess ipAccess, List<SiteRule> rules) {
        this.name = name;
        this.ownerId = ownerId;
        this.domains = domains;
        this.forceHttps = forceHttps;
        this.ipAccess = ipAccess;
        this.rules = rules;
    }

    public boolean hasStaticRule() {
        return rules.stream().anyMatch(rule -> rule.getType() == SiteRuleType.STATIC);
    }

    public boolean isOwnedBy(long userId) {
        return ownerId == userId;
    }

    /**
     * 用于操作日志。
     */
    public String describe() {
        return "站点 " + name + "(" + domains.stream().map(DomainName::getValue).collect(Collectors.joining("、"))
                + "),所有者 " + ownerName;
    }
}
