package com.fairylandfuture.gateway.domain.model.site.valueobject;

import com.fairylandfuture.gateway.common.enums.SiteRuleType;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.With;

/**
 * 站点的一条转发规则。upstreamId、upstreamName、websocket、requireKey 只用于 PROXY,spaFallback 只用于 STATIC。
 */
@Getter
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public final class SiteRule {

    private final RulePath path;
    private final SiteRuleType type;
    private final Long upstreamId;
    private final String upstreamName;
    private final boolean websocket;
    private final boolean spaFallback;
    /**
     * 访问时是否必须带上站点的访问密钥。
     */
    @With
    private final boolean requireKey;
    /**
     * 不限流时为 null。
     */
    @With
    private final RateLimit rateLimit;

    public static SiteRule proxy(RulePath path, long upstreamId, String upstreamName, boolean websocket) {
        return new SiteRule(path, SiteRuleType.PROXY, upstreamId, upstreamName, websocket, false, false, null);
    }

    public static SiteRule staticFiles(RulePath path, boolean spaFallback) {
        return new SiteRule(path, SiteRuleType.STATIC, null, null, false, spaFallback, false, null);
    }
}
