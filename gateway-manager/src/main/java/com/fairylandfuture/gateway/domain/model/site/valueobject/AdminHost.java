package com.fairylandfuture.gateway.domain.model.site.valueobject;

import com.fairylandfuture.gateway.common.exception.DomainException;
import com.fairylandfuture.gateway.common.support.Cidr;
import lombok.Getter;

import java.util.List;
import java.util.Optional;

/**
 * 从公网访问管理 API 的域名,由 .env 的 GATEWAY_ADMIN_DOMAIN 指定。
 * 配置有错时抛出异常、拒绝启动,避免生成 Kong 不接受的配置,影响之后的所有修改。
 */
public final class AdminHost {

    private final DomainName name;
    /**
     * 允许访问的 IP 或网段,为空时不限制。
     */
    @Getter
    private final List<String> allow;

    public AdminHost(String name, List<String> allow) {
        this.name = name == null || name.isBlank() ? null : parse(name);
        this.allow = allow == null ? List.of()
                : allow.stream().map(String::strip).filter(value -> !value.isEmpty()).toList();
        this.allow.forEach(AdminHost::checkCidr);
    }

    private static DomainName parse(String name) {
        try {
            return DomainName.parse(name);
        } catch (DomainException e) {
            throw new IllegalArgumentException("GATEWAY_ADMIN_DOMAIN " + e.getMessage());
        }
    }

    private static void checkCidr(String value) {
        if (!Cidr.isValid(value)) {
            throw new IllegalArgumentException("GATEWAY_ADMIN_ALLOW 的格式不正确,应为 IP 或网段:" + value);
        }
    }

    /**
     * 没有设置时为空。
     */
    public Optional<DomainName> getName() {
        return Optional.ofNullable(name);
    }

    public boolean matches(DomainName domain) {
        return domain.equals(name);
    }
}
