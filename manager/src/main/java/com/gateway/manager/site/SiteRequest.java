package com.gateway.manager.site;

import com.gateway.manager.site.Site.RuleType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * forceHttps 不传时为 true。每个域名在证书签发后才开始跳转到 HTTPS。
 * owner 是所有者的用户名,只有管理员可以指定其他人。新建时不传表示自己,修改时不传表示不变。
 */
record SiteRequest(
        @NotBlank @Size(max = 100) String name,
        @NotEmpty @Size(max = 50) List<String> domains,
        Boolean forceHttps,
        String owner,
        @NotEmpty @Size(max = 50) List<@NotNull @Valid RuleRequest> rules) {

    /** upstream 和 websocket 只用于 PROXY,spaFallback 只用于 STATIC。 */
    record RuleRequest(@NotNull String path, @NotNull RuleType type, String upstream, Boolean websocket,
                       Boolean spaFallback) {
    }
}
