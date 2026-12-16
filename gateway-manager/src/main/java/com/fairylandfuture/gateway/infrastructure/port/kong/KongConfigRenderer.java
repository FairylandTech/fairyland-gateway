package com.fairylandfuture.gateway.infrastructure.port.kong;

import com.fairylandfuture.gateway.domain.model.certificate.valueobject.IssuedCertificate;
import com.fairylandfuture.gateway.domain.model.proxy.valueobject.ProxyConfiguration;
import com.fairylandfuture.gateway.domain.model.site.SiteDomain;
import com.fairylandfuture.gateway.domain.model.site.valueobject.AdminHost;
import com.fairylandfuture.gateway.domain.model.site.valueobject.DomainName;
import com.fairylandfuture.gateway.domain.model.site.valueobject.SiteRule;
import com.fairylandfuture.gateway.domain.model.upstream.UpstreamDomain;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 由业务数据生成完整的 kong.yml。
 * 相同的输入必须得到完全相同的文本,因为要用 MD5 判断 Kong 的配置是否一致。
 */
@Component
class KongConfigRenderer {

    private static final int CONNECT_TIMEOUT = 5_000;
    private static final int TIMEOUT = 60_000;
    private static final int WEBSOCKET_TIMEOUT = 3_600_000;
    /**
     * 上传大的 zip 后,解压可能需要几分钟。
     */
    private static final int ADMIN_TIMEOUT = 600_000;
    private static final String MANAGER_URL = "http://manager:8080";

    private static String upstreamName(long id) {
        return "up-" + id;
    }

    String render(ProxyConfiguration configuration) {
        List<UpstreamDomain> upstreams = configuration.getUpstreams();
        List<SiteDomain> sites = configuration.getSites();
        List<IssuedCertificate> certificates = configuration.getCertificates();
        AdminHost adminDomain = configuration.getAdminDomain();
        String admin = adminDomain.getName().map(DomainName::getValue).orElse(null);
        Set<String> secured = certificates.stream().map(IssuedCertificate::getDomain).collect(Collectors.toSet());
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("_format_version", "3.0");
        if (!upstreams.isEmpty()) {
            config.put("upstreams", upstreams.stream().map(this::upstream).toList());
        }
        List<Object> services = new ArrayList<>();
        List<String> domains = new ArrayList<>(sites.stream()
                .flatMap(site -> site.getDomains().stream()).map(DomainName::getValue).toList());
        if (admin != null) {
            domains.add(admin);
        }
        if (!domains.isEmpty()) {
            services.add(acmeChallenge(domains));
        }
        // 没有证书时不开放,否则密钥会以明文传输
        if (admin != null && secured.contains(admin)) {
            services.add(adminApi(admin, adminDomain.getAllow()));
        }
        for (SiteDomain site : sites) {
            for (int i = 0; i < site.getRules().size(); i++) {
                services.add(service(site, i + 1, site.getRules().get(i), secured));
            }
        }
        if (!services.isEmpty()) {
            config.put("services", services);
        }
        if (!certificates.isEmpty()) {
            config.put("certificates", certificates.stream().map(this::certificate).toList());
        }
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setSplitLines(false);
        options.setLineBreak(DumperOptions.LineBreak.UNIX);
        return new Yaml(options).dump(config);
    }

    private Map<String, Object> upstream(UpstreamDomain upstream) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", upstreamName(upstream.getId()));
        map.put("targets", upstream.getTargets().stream().map(target -> Map.of("target", target.toString())).toList());
        return map;
    }

    private Map<String, Object> service(SiteDomain site, int number, SiteRule rule, Set<String> secured) {
        String name = "site-" + site.getId() + "-" + number;
        int timeout = rule.isWebsocket() ? WEBSOCKET_TIMEOUT : TIMEOUT;
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", name);
        switch (rule.getType()) {
            case PROXY -> {
                map.put("host", upstreamName(rule.getUpstreamId()));
                map.put("protocol", "http");
            }
            // Kong 把访客的路径接在这个地址后面,deploy/nginx/default.conf 按其中的站点编号找文件
            case STATIC -> map.put("url",
                    "http://static:8080/" + (rule.isSpaFallback() ? "spa" : "plain") + "/" + site.getId() + "/");
        }
        map.put("connect_timeout", CONNECT_TIMEOUT);
        map.put("read_timeout", timeout);
        map.put("write_timeout", timeout);
        // 每个域名单独一条路由:同一站点里可能有的域名已有证书,有的还没有
        map.put("routes", site.getDomains().stream().map(DomainName::getValue)
                .map(domain -> route(name, domain, rule, site.isForceHttps() && secured.contains(domain)))
                .toList());
        return map;
    }

    private Map<String, Object> route(String serviceName, String domain, SiteRule rule, boolean httpsOnly) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", serviceName + "-" + domain);
        map.put("hosts", List.of(domain));
        map.put("paths", List.of(rule.getPath().getValue()));
        if (httpsOnly) {
            map.put("protocols", List.of("https"));
            map.put("https_redirect_status_code", 308);
        } else {
            map.put("protocols", List.of("http", "https"));
        }
        map.put("strip_path", false);
        map.put("preserve_host", true);
        return map;
    }

    /**
     * 把域名验证请求转发给 manager。
     * 必须列出全部域名:只写路径的话,会被“域名 + /”的站点路由抢先匹配。
     */
    private Map<String, Object> acmeChallenge(List<String> domains) {
        Map<String, Object> route = new LinkedHashMap<>();
        route.put("name", "acme-challenge");
        route.put("hosts", domains);
        route.put("paths", List.of("/.well-known/acme-challenge/"));
        route.put("protocols", List.of("http", "https"));
        route.put("strip_path", false);
        Map<String, Object> service = new LinkedHashMap<>();
        service.put("name", "acme-challenge");
        service.put("url", MANAGER_URL);
        service.put("routes", List.of(route));
        return service;
    }

    /**
     * 只转发 /api/,并且只接受 HTTPS。
     * 这里没有像网站一样跳转:调用方如果误用 HTTP,密钥已经明文发出,应该让它直接报错(426)。
     */
    private Map<String, Object> adminApi(String domain, List<String> allow) {
        Map<String, Object> route = new LinkedHashMap<>();
        route.put("name", "admin-api");
        route.put("hosts", List.of(domain));
        route.put("paths", List.of("/api/"));
        route.put("protocols", List.of("https"));
        route.put("https_redirect_status_code", 426);
        route.put("strip_path", false);
        route.put("preserve_host", true);
        Map<String, Object> service = new LinkedHashMap<>();
        service.put("name", "admin-api");
        service.put("url", MANAGER_URL);
        service.put("connect_timeout", CONNECT_TIMEOUT);
        service.put("read_timeout", ADMIN_TIMEOUT);
        service.put("write_timeout", ADMIN_TIMEOUT);
        service.put("routes", List.of(route));
        if (!allow.isEmpty()) {
            Map<String, Object> plugin = new LinkedHashMap<>(); // 不能用 Map.of,它的顺序每次启动都可能不同
            plugin.put("name", "ip-restriction");
            plugin.put("config", Map.of("allow", allow));
            service.put("plugins", List.of(plugin));
        }
        return service;
    }

    private Map<String, Object> certificate(IssuedCertificate certificate) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", UUID.nameUUIDFromBytes(certificate.getDomain().getBytes(StandardCharsets.UTF_8)).toString());
        map.put("cert", certificate.getChain());
        map.put("key", certificate.getPrivateKey());
        map.put("snis", List.of(Map.of("name", certificate.getDomain())));
        return map;
    }
}
