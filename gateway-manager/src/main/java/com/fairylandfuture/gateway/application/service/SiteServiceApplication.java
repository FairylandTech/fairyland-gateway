package com.fairylandfuture.gateway.application.service;

import com.fairylandfuture.gateway.application.contract.command.SiteCommand;
import com.fairylandfuture.gateway.application.contract.command.SiteCommand.RuleCommand;
import com.fairylandfuture.gateway.application.contract.result.SiteResult;
import com.fairylandfuture.gateway.application.contract.shared.CurrentUser;
import com.fairylandfuture.gateway.application.contract.shared.RateLimitSetting;
import com.fairylandfuture.gateway.application.port.AuditNotes;
import com.fairylandfuture.gateway.common.exception.DomainException;
import com.fairylandfuture.gateway.domain.model.site.SiteDomain;
import com.fairylandfuture.gateway.domain.model.site.valueobject.AdminHost;
import com.fairylandfuture.gateway.domain.model.site.valueobject.DomainName;
import com.fairylandfuture.gateway.domain.model.site.valueobject.IpAccess;
import com.fairylandfuture.gateway.domain.model.site.valueobject.RateLimit;
import com.fairylandfuture.gateway.domain.model.site.valueobject.RulePath;
import com.fairylandfuture.gateway.domain.model.site.valueobject.SiteRule;
import com.fairylandfuture.gateway.domain.port.ReleaseStorage;
import com.fairylandfuture.gateway.domain.repository.SiteRepository;
import com.fairylandfuture.gateway.domain.repository.UpstreamRepository;
import com.fairylandfuture.gateway.domain.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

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
    private final AuditNotes audit;

    private static List<RulePath> parsePaths(SiteCommand command) {
        return RulePath.parseAll(command.getRules().stream().map(RuleCommand::getPath).toList());
    }

    /**
     * 管理员看到全部站点,普通用户只看到自己的。
     */
    public List<SiteResult> list(CurrentUser caller) {
        return sites.findAll().stream()
                .filter(site -> caller.isAdmin() || site.isOwnedBy(caller.getUserId()))
                .map(SiteResult::of).toList();
    }

    public SiteResult get(long id) {
        return SiteResult.of(find(id));
    }

    private SiteDomain find(long id) {
        return sites.findById(id).orElseThrow(() -> DomainException.notFound("站点不存在:" + id));
    }

    public boolean isOwner(long siteId, CurrentUser caller) {
        return sites.isOwner(siteId, caller.getUserId());
    }

    public SiteResult create(CurrentUser caller, SiteCommand command) {
        List<DomainName> domains = DomainName.parseAll(command.getDomains());
        List<RulePath> paths = parsePaths(command);
        IpAccess ipAccess = IpAccess.parse(command.getIpAllow(), command.getIpDeny());
        SiteDomain created = publisher.change(() -> {
            checkAvailable(domains, null);
            long ownerId = resolveOwner(caller, command.getOwner(), caller.getUserId());
            long id = sites.add(SiteDomain.create(
                    command.getName(), ownerId, domains, command.isForceHttps(), ipAccess, toRules(command, paths)));
            return noted(find(id));
        });
        log.info("站点 {} 已创建,域名 {},所有者 {}", created.getId(), created.getDomains(), created.getOwnerName());
        return SiteResult.of(created);
    }

    public SiteResult update(CurrentUser caller, long id, SiteCommand command) {
        List<DomainName> domains = DomainName.parseAll(command.getDomains());
        List<RulePath> paths = parsePaths(command);
        IpAccess ipAccess = IpAccess.parse(command.getIpAllow(), command.getIpDeny());
        SiteDomain updated = publisher.change(() -> {
            SiteDomain site = find(id);
            long ownerId = resolveOwner(caller, command.getOwner(), site.getOwnerId());
            checkAvailable(domains, id);
            site.modify(command.getName(), ownerId, domains, command.isForceHttps(), ipAccess,
                    toRules(command, paths));
            sites.update(site);
            return noted(find(id));
        });
        log.info("站点 {} 已修改,域名 {},所有者 {}", id, updated.getDomains(), updated.getOwnerName());
        return SiteResult.of(updated);
    }

    public void delete(long id) {
        publisher.change(() -> {
            noted(find(id));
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
            throw DomainException.conflict("该域名保留给管理 API");
        }
        List<String> occupied = sites.findOccupied(domains, exceptSiteId);
        if (!occupied.isEmpty()) {
            throw DomainException.conflict("域名已被占用:" + String.join("、", occupied));
        }
    }

    private List<SiteRule> toRules(SiteCommand command, List<RulePath> paths) {
        List<SiteRule> rules = new ArrayList<>();
        for (int i = 0; i < paths.size(); i++) {
            RuleCommand rule = command.getRules().get(i);
            rules.add(toRule(rule, paths.get(i)).withRateLimit(toRateLimit(rule.getRateLimit())));
        }
        return rules;
    }

    private SiteRule toRule(RuleCommand rule, RulePath path) {
        return switch (rule.getType()) {
            case PROXY -> {
                if (rule.getUpstream() == null || rule.getSpaFallback() != null) {
                    throw DomainException.invalid("PROXY 规则需要 upstream,不能设置 spaFallback:" + path);
                }
                long upstreamId = upstreams.findIdByName(rule.getUpstream())
                        .orElseThrow(() -> DomainException.invalid("后端不存在:" + rule.getUpstream()));
                yield SiteRule.proxy(path, upstreamId, rule.getUpstream(), Boolean.TRUE.equals(rule.getWebsocket()))
                        .withRequireKey(Boolean.TRUE.equals(rule.getRequireKey()))
                        .withReadTimeout(rule.getReadTimeout());
            }
            case STATIC -> {
                if (rule.getUpstream() != null || rule.getWebsocket() != null || rule.getRequireKey() != null
                        || rule.getReadTimeout() != null) {
                    throw DomainException.invalid("STATIC 规则不能设置 upstream、websocket、requireKey 和 readTimeout:" + path);
                }
                yield SiteRule.staticFiles(path, Boolean.TRUE.equals(rule.getSpaFallback()));
            }
        };
    }

    private RateLimit toRateLimit(RateLimitSetting limit) {
        return limit == null ? null : RateLimit.parse(limit.getSecond(), limit.getMinute(), limit.getHour());
    }

    private SiteDomain noted(SiteDomain site) {
        audit.note(site.describe());
        return site;
    }
}
