package com.fairylandfuture.gateway.application.contract.result;

import com.fairylandfuture.gateway.common.enums.SiteRuleType;
import com.fairylandfuture.gateway.domain.model.site.SiteDomain;
import com.fairylandfuture.gateway.domain.model.site.valueobject.DomainName;
import com.fairylandfuture.gateway.domain.model.site.valueobject.SiteRule;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;
import java.util.List;

/**
 * 站点。owner 是所有者的用户名,currentRelease 在没有发布过时为 null。
 */
@Getter
@AllArgsConstructor
public class SiteResult {

    private final long id;
    private final String name;
    private final String owner;
    private final List<String> domains;
    private final boolean forceHttps;
    private final List<RuleResult> rules;
    private final Integer currentRelease;
    private final Instant createdAt;
    private final Instant updatedAt;

    public static SiteResult of(SiteDomain site) {
        return new SiteResult(site.getId(), site.getName(), site.getOwnerName(),
                site.getDomains().stream().map(DomainName::getValue).toList(), site.isForceHttps(),
                site.getRules().stream().map(RuleResult::of).toList(), site.getCurrentRelease(),
                site.getCreatedAt(), site.getUpdatedAt());
    }

    /**
     * 不适用于该类型的字段为 null。
     */
    @Getter
    @AllArgsConstructor
    public static class RuleResult {

        private final String path;
        private final SiteRuleType type;
        private final String upstream;
        private final Boolean websocket;
        private final Boolean spaFallback;

        private static RuleResult of(SiteRule rule) {
            boolean proxy = rule.getType() == SiteRuleType.PROXY;
            return new RuleResult(rule.getPath().getValue(), rule.getType(), rule.getUpstreamName(),
                    proxy ? rule.isWebsocket() : null, proxy ? null : rule.isSpaFallback());
        }
    }
}
