package com.gateway.manager.site;

import java.time.Instant;
import java.util.List;

public record Site(
        long id,
        String name,
        long ownerId,
        String owner,
        List<String> domains,
        boolean forceHttps,
        List<Rule> rules,
        Integer currentRelease,
        Instant createdAt,
        Instant updatedAt) {

    public enum RuleType {
        PROXY, STATIC
    }

    /** upstreamId、upstreamName、websocket 只用于 PROXY,spaFallback 只用于 STATIC。 */
    public record Rule(String path, RuleType type, Long upstreamId, String upstreamName, boolean websocket,
                       boolean spaFallback) {
    }

    public boolean hasStaticRule() {
        return rules.stream().anyMatch(rule -> rule.type() == RuleType.STATIC);
    }
}
