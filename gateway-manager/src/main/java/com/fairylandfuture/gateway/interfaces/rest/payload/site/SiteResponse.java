package com.fairylandfuture.gateway.interfaces.rest.payload.site;

import com.fairylandfuture.gateway.application.contract.result.SiteResult;
import com.fairylandfuture.gateway.application.contract.result.SiteResult.RuleResult;
import com.fairylandfuture.gateway.common.enums.SiteRuleType;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Getter;

import java.time.Instant;
import java.util.List;

/**
 * 站点。
 */
@Getter
@AllArgsConstructor
public class SiteResponse {

    private final long id;
    private final String name;
    private final String owner;
    private final List<String> domains;
    private final boolean forceHttps;
    private final List<RuleResponse> rules;
    private final Integer currentRelease;
    private final Instant createdAt;
    private final Instant updatedAt;

    public static SiteResponse of(SiteResult site) {
        return new SiteResponse(site.getId(), site.getName(), site.getOwner(), site.getDomains(), site.isForceHttps(),
                site.getRules().stream().map(RuleResponse::of).toList(), site.getCurrentRelease(),
                site.getCreatedAt(), site.getUpdatedAt());
    }

    /**
     * 不适用于该类型的字段为 null,不会出现在响应里。
     */
    @Getter
    @AllArgsConstructor
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class RuleResponse {

        private final String path;
        private final SiteRuleType type;
        private final String upstream;
        private final Boolean websocket;
        private final Boolean spaFallback;

        static RuleResponse of(RuleResult rule) {
            return new RuleResponse(rule.getPath(), rule.getType(), rule.getUpstream(),
                    rule.getWebsocket(), rule.getSpaFallback());
        }
    }
}
