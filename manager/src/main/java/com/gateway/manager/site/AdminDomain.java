package com.gateway.manager.site;

import com.gateway.manager.GatewayProperties;
import com.gateway.manager.web.ApiException;
import java.net.InetAddress;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 从公网访问管理 API 的域名,由 .env 的 GATEWAY_ADMIN_DOMAIN 指定。
 * 配置有错时拒绝启动,避免生成 Kong 不接受的配置,影响之后的所有修改。
 */
@Component
public class AdminDomain implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminDomain.class);
    private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");

    private final String name;
    private final List<String> allow;
    private final JdbcClient jdbc;

    AdminDomain(GatewayProperties properties, JdbcClient jdbc) {
        this.jdbc = jdbc;
        this.name = StringUtils.hasText(properties.adminDomain()) ? normalize(properties.adminDomain()) : null;
        this.allow = properties.adminAllow() == null ? List.of()
                : properties.adminAllow().stream().map(String::strip).filter(value -> !value.isEmpty()).toList();
        this.allow.forEach(AdminDomain::checkCidr);
    }

    /** 没有设置时为空。 */
    public Optional<String> name() {
        return Optional.ofNullable(name);
    }

    /** 允许访问的 IP 或网段,为空时不限制。 */
    public List<String> allow() {
        return allow;
    }

    boolean matches(String domain) {
        return domain.equals(name);
    }

    @Override
    public void run(ApplicationArguments args) {
        if (name != null) {
            jdbc.sql("""
                            select s.name from site_domains d join sites s on s.id = d.site_id
                            where d.domain = ?""")
                    .param(name).query(String.class).optional()
                    .ifPresent(site -> {
                        throw new IllegalStateException(
                                "GATEWAY_ADMIN_DOMAIN 已被站点“" + site + "”使用,请换一个域名,或先从该站点移除:" + name);
                    });
            log.info("管理域名:{},允许访问的 IP:{}", name, allow.isEmpty() ? "不限制" : allow);
        }
        // 更换或取消管理域名后,删除原来的证书
        jdbc.sql("delete from certificates where site_domain is null and domain is distinct from ?::text")
                .param(name).update();
    }

    private static String normalize(String domain) {
        try {
            return DomainNames.normalize(domain);
        } catch (ApiException e) {
            throw new IllegalArgumentException("GATEWAY_ADMIN_DOMAIN " + e.getMessage());
        }
    }

    private static void checkCidr(String value) {
        String[] parts = value.split("/", -1);
        boolean v6 = parts[0].contains(":");
        boolean valid = parts.length <= 2 && (v6 || IPV4.matcher(parts[0]).matches());
        if (valid) {
            try {
                InetAddress.ofLiteral(parts[0]); // 只解析 IP 文本,不查询 DNS
                int prefix = parts.length == 2 ? Integer.parseInt(parts[1]) : 0;
                valid = prefix >= 0 && prefix <= (v6 ? 128 : 32);
            } catch (IllegalArgumentException e) {
                valid = false;
            }
        }
        if (!valid) {
            throw new IllegalArgumentException("GATEWAY_ADMIN_ALLOW 的格式不正确,应为 IP 或网段:" + value);
        }
    }
}
