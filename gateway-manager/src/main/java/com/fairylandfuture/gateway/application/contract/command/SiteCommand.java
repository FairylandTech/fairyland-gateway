package com.fairylandfuture.gateway.application.contract.command;

import com.fairylandfuture.gateway.common.enums.SiteRuleType;
import lombok.Builder;
import lombok.Getter;

import java.util.List;

/**
 * 新建或修改站点。
 */
@Getter
@Builder
public class SiteCommand {

    private final String name;
    private final List<String> domains;
    private final boolean forceHttps;
    /**
     * 所有者的用户名。新建时为 null 表示调用方自己,修改时为 null 表示不变。
     */
    private final String owner;
    private final List<RuleCommand> rules;

    /**
     * 没有传的字段为 null。
     */
    @Getter
    @Builder
    public static class RuleCommand {

        private final String path;
        private final SiteRuleType type;
        private final String upstream;
        private final Boolean websocket;
        private final Boolean spaFallback;
    }
}
