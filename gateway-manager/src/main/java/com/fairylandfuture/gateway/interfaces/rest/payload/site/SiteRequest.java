package com.fairylandfuture.gateway.interfaces.rest.payload.site;

import com.fairylandfuture.gateway.application.contract.command.SiteCommand;
import com.fairylandfuture.gateway.application.contract.command.SiteCommand.RuleCommand;
import com.fairylandfuture.gateway.common.enums.SiteRuleType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * forceHttps 不传时为 true。每个域名在证书签发后才开始跳转到 HTTPS。
 * owner 是所有者的用户名,只有管理员可以指定其他人。新建时不传表示自己,修改时不传表示不变。
 */
@Getter
@Setter
public class SiteRequest {

    @NotBlank
    @Size(max = 100)
    private String name;
    @NotEmpty
    @Size(max = 50)
    private List<String> domains;
    private Boolean forceHttps;
    private String owner;
    @NotEmpty
    @Size(max = 50)
    private List<@NotNull @Valid RuleRequest> rules;

    public SiteCommand toCommand() {
        return SiteCommand.builder().name(name).domains(domains).forceHttps(forceHttps == null || forceHttps)
                .owner(owner).rules(rules.stream().map(RuleRequest::toCommand).toList()).build();
    }

    /**
     * upstream 和 websocket 只用于 PROXY,spaFallback 只用于 STATIC。
     */
    @Getter
    @Setter
    public static class RuleRequest {

        @NotNull
        private String path;
        @NotNull
        private SiteRuleType type;
        private String upstream;
        private Boolean websocket;
        private Boolean spaFallback;

        private RuleCommand toCommand() {
            return RuleCommand.builder().path(path).type(type).upstream(upstream).websocket(websocket)
                    .spaFallback(spaFallback).build();
        }
    }
}
