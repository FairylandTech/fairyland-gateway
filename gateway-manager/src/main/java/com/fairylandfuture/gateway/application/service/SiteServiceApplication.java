package com.fairylandfuture.gateway.application.service;

import com.fairylandfuture.gateway.application.contract.command.SiteCommand;
import com.fairylandfuture.gateway.application.contract.command.SiteCommand.RuleCommand;
import com.fairylandfuture.gateway.application.contract.result.SiteResult;
import com.fairylandfuture.gateway.application.contract.shared.CurrentUser;
import com.fairylandfuture.gateway.application.contract.shared.RateLimitSetting;
import com.fairylandfuture.gateway.application.port.AuditNotes;
import com.fairylandfuture.gateway.common.enums.ErrorCode;
import com.fairylandfuture.gateway.common.enums.SiteRuleType;
import com.fairylandfuture.gateway.common.exception.DomainException;
import com.fairylandfuture.gateway.domain.model.site.SiteDomain;
import com.fairylandfuture.gateway.domain.model.site.valueobject.AdminHost;
import com.fairylandfuture.gateway.domain.model.site.valueobject.DomainName;
import com.fairylandfuture.gateway.domain.model.site.valueobject.IpAccess;
import com.fairylandfuture.gateway.domain.model.site.valueobject.RateLimit;
import com.fairylandfuture.gateway.domain.model.site.valueobject.RulePath;
import com.fairylandfuture.gateway.domain.model.site.valueobject.SiteRule;
import com.fairylandfuture.gateway.domain.port.ReleaseStorage;
import com.fairylandfuture.gateway.domain.repository.CertificateRepository;
import com.fairylandfuture.gateway.domain.repository.SiteRepository;
import com.fairylandfuture.gateway.domain.repository.UpstreamRepository;
import com.fairylandfuture.gateway.domain.repository.UserRepository;
import com.fairylandfuture.gateway.domain.service.CertificateRetention;
import com.fairylandfuture.gateway.domain.service.DomainQuota;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class SiteServiceApplication {

    private final SiteRepository sites;
    private final UpstreamRepository upstreams;
    private final UserRepository users;
    private final ReleaseStorage releases;
    private final ConfigPublisher publisher;
    private final AdminHost adminDomain;
    private final CertificateRepository certificates;
    private final DomainQuota quota;
    private final CertificateRetention retention;
    private final AuditNotes audit;

    private static List<RulePath> parsePaths(SiteCommand command) {
        return RulePath.parseAll(command.getRules().stream().map(RuleCommand::getPath).toList());
    }

    /**
     * 空字符串表示没有标识。
     */
    private static String normalize(String externalRef) {
        return externalRef == null || externalRef.isBlank() ? null : externalRef.strip();
    }

    /**
     * 管理员看到全部站点,普通用户只看到自己的。externalRef 不为 null 时只返回有这个标识的站点。
     * 普通用户只读取自己的站点,不读取别人站点的域名和规则。
     */
    public List<SiteResult> list(CurrentUser caller, String externalRef) {
        return (caller.isAdmin() ? sites.findAll() : sites.findByOwner(caller.getUserId())).stream()
                .filter(site -> externalRef == null || externalRef.equals(site.getExternalRef()))
                .map(SiteResult::of).toList();
    }

    public SiteResult get(long id) {
        return SiteResult.of(find(id));
    }

    private SiteDomain find(long id) {
        return sites.findById(id).orElseThrow(() -> DomainException.siteNotFound(id));
    }

    public boolean isOwner(long siteId, CurrentUser caller) {
        return sites.isOwner(siteId, caller.getUserId());
    }

    public SiteResult create(CurrentUser caller, SiteCommand command) {
        List<DomainName> domains = DomainName.parseAll(command.getDomains());
        List<RulePath> paths = parsePaths(command);
        IpAccess ipAccess = IpAccess.parse(command.getIpAllow(), command.getIpDeny());
        String externalRef = normalize(command.getExternalRef());
        quota.check(domains.size());
        SiteDomain created = publisher.change(() -> {
            long ownerId = resolveOwner(caller, command.getOwner(), caller.getUserId());
            // 先检查标识:重复提交同一个请求时,应该得到已有站点的编号,而不是域名冲突
            checkExternalRef(ownerId, externalRef, null);
            checkAvailable(domains, null);
            long id = sites.add(SiteDomain.create(command.getName(), ownerId, domains, command.isForceHttps(), ipAccess,
                    toRules(command, paths, List.of()), externalRef));
            certificates.reuseRetained(id, retention.cutoff());
            return noted(find(id));
        });
        log.info("站点 {} 已创建,域名 {},所有者 {}", created.getId(), DomainName.summarize(created.getDomains()), created.getOwnerName());
        return SiteResult.of(created);
    }

    public SiteResult update(CurrentUser caller, long id, SiteCommand command) {
        List<DomainName> domains = DomainName.parseAll(command.getDomains());
        List<RulePath> paths = parsePaths(command);
        IpAccess ipAccess = IpAccess.parse(command.getIpAllow(), command.getIpDeny());
        quota.check(domains.size());
        SiteDomain updated = publisher.change(() -> {
            SiteDomain site = find(id);
            long ownerId = resolveOwner(caller, command.getOwner(), site.getOwnerId());
            checkAvailable(domains, id);
            String externalRef = command.getExternalRef() == null
                    ? site.getExternalRef() : normalize(command.getExternalRef());
            checkExternalRef(ownerId, externalRef, id);
            certificates.retain(site.getDomains().stream().filter(domain -> !domains.contains(domain)).toList());
            site.modify(command.getName(), ownerId, domains, command.isForceHttps(), ipAccess,
                    toRules(command, paths, site.getRules()), externalRef);
            sites.update(site);
            certificates.reuseRetained(id, retention.cutoff());
            return noted(find(id));
        });
        log.info("站点 {} 已修改,域名 {},所有者 {}", id, DomainName.summarize(updated.getDomains()), updated.getOwnerName());
        return SiteResult.of(updated);
    }

    public void delete(long id) {
        publisher.change(() -> {
            certificates.retain(noted(find(id)).getDomains());
            sites.remove(id);
            return null;
        });
        releases.deleteSite(id);
        log.info("站点 {} 已删除", id);
    }

    private long resolveOwner(CurrentUser caller, String owner, long defaultId) {
        if (owner == null) {
            return defaultId;
        }
        if (!caller.isAdmin() && !owner.equals(caller.getName())) {
            throw DomainException.forbidden("只有管理员可以把站点交给其他用户");
        }
        return users.findByName(owner).orElseThrow(() -> DomainException.invalid("用户不存在:" + owner)).getId();
    }

    private void checkAvailable(List<DomainName> domains, Long exceptSiteId) {
        if (domains.stream().anyMatch(adminDomain::matches)) {
            throw DomainException.conflict(ErrorCode.DOMAIN_CONFLICT, "该域名保留给管理 API",
                    Map.of("domains", List.of(adminDomain.getName().orElseThrow().getValue())));
        }
        List<String> occupied = sites.findOccupied(domains, exceptSiteId);
        if (!occupied.isEmpty()) {
            throw DomainException.conflict(ErrorCode.DOMAIN_CONFLICT,
                    "域名已被占用:" + String.join("、", occupied), Map.of("domains", occupied));
        }
    }

    /**
     * 返回已有站点的编号,便于调用方找回。它与这次的站点属于同一个人,不会透露其他用户的信息。
     */
    private void checkExternalRef(long ownerId, String externalRef, Long exceptSiteId) {
        if (externalRef == null) {
            return;
        }
        sites.findIdByExternalRef(ownerId, externalRef).filter(id -> !id.equals(exceptSiteId)).ifPresent(id -> {
            throw DomainException.conflict(ErrorCode.EXTERNAL_REF_CONFLICT,
                    "externalRef 已被站点 " + id + " 使用:" + externalRef, Map.of("externalRef", externalRef, "siteId", id));
        });
    }

    /**
     * existing 是站点原来的规则,新建时为空。
     */
    private List<SiteRule> toRules(SiteCommand command, List<RulePath> paths, List<SiteRule> existing) {
        List<SiteRule> rules = new ArrayList<>();
        for (int i = 0; i < paths.size(); i++) {
            RuleCommand rule = command.getRules().get(i);
            rules.add(toRule(rule, paths.get(i), existing).withRateLimit(toRateLimit(rule.getRateLimit())));
        }
        return rules;
    }

    private SiteRule toRule(RuleCommand rule, RulePath path, List<SiteRule> existing) {
        return switch (rule.getType()) {
            case PROXY -> {
                if (rule.getUpstream() == null || rule.getSpaFallback() != null || rule.getStripPrefix() != null) {
                    throw DomainException.invalid("PROXY 规则需要 upstream,不能设置 spaFallback 和 stripPrefix:" + path);
                }
                long upstreamId = upstreams.findIdByName(rule.getUpstream())
                        .orElseThrow(() -> DomainException.invalid(ErrorCode.UPSTREAM_NOT_FOUND,
                                "后端不存在:" + rule.getUpstream(), Map.of("upstream", rule.getUpstream())));
                yield SiteRule.proxy(path, upstreamId, rule.getUpstream(), Boolean.TRUE.equals(rule.getWebsocket()))
                        .withRequireKey(Boolean.TRUE.equals(rule.getRequireKey()))
                        .withReadTimeout(rule.getReadTimeout());
            }
            case STATIC -> {
                if (rule.getUpstream() != null || rule.getWebsocket() != null || rule.getRequireKey() != null
                        || rule.getReadTimeout() != null) {
                    throw DomainException.invalid("STATIC 规则不能设置 upstream、websocket、requireKey 和 readTimeout:" + path);
                }
                yield SiteRule.staticFiles(path, Boolean.TRUE.equals(rule.getSpaFallback()))
                        .withStripPrefix(rule.getStripPrefix() == null
                                ? stripsPrefix(path, existing) : rule.getStripPrefix());
            }
        };
    }

    /**
     * 没有指定 stripPrefix 时,原有的规则保持不变,新的规则去掉前缀。
     * 以前没有这个设置,旧的调用方修改站点时不会传,不能因此改变网站的文件路径。
     */
    private static boolean stripsPrefix(RulePath path, List<SiteRule> existing) {
        return existing.stream()
                .filter(rule -> rule.getType() == SiteRuleType.STATIC
                        && rule.getPath().withSlash().equals(path.withSlash()))
                .findFirst().map(SiteRule::isStripPrefix).orElse(true);
    }

    private RateLimit toRateLimit(RateLimitSetting limit) {
        return limit == null ? null : RateLimit.parse(limit.getSecond(), limit.getMinute(), limit.getHour());
    }

    private SiteDomain noted(SiteDomain site) {
        audit.note(site.describe());
        return site;
    }
}
