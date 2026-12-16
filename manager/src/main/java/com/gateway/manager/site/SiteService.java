package com.gateway.manager.site;

import com.gateway.manager.audit.Audit;
import com.gateway.manager.kong.ConfigPublisher;
import com.gateway.manager.release.ReleaseFiles;
import com.gateway.manager.site.Site.Rule;
import com.gateway.manager.site.Site.RuleType;
import com.gateway.manager.site.SiteRequest.RuleRequest;
import com.gateway.manager.user.Caller;
import com.gateway.manager.user.UserRepository;
import com.gateway.manager.web.ApiException;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
class SiteService {

    private static final long NEW = 0;

    private final SiteRepository sites;
    private final ConfigPublisher publisher;
    private final ReleaseFiles files;
    private final UserRepository users;
    private final AdminDomain adminDomain;

    SiteService(SiteRepository sites, ConfigPublisher publisher, ReleaseFiles files, UserRepository users,
                AdminDomain adminDomain) {
        this.sites = sites;
        this.publisher = publisher;
        this.files = files;
        this.users = users;
        this.adminDomain = adminDomain;
    }

    Site get(long id) {
        return sites.findById(id).orElseThrow(() -> ApiException.notFound("站点不存在:" + id));
    }

    Site create(Caller caller, SiteRequest request) {
        List<String> domains = domains(request);
        checkPaths(request);
        return publisher.change(() -> {
            checkAvailable(domains, NEW);
            long ownerId = ownerId(caller, request.owner(), caller.userId());
            return note(get(sites.insert(request.name(), ownerId, forceHttps(request), domains, rules(request))));
        });
    }

    Site update(Caller caller, long id, SiteRequest request) {
        List<String> domains = domains(request);
        checkPaths(request);
        return publisher.change(() -> {
            long ownerId = ownerId(caller, request.owner(), get(id).ownerId());
            checkAvailable(domains, id);
            sites.update(id, request.name(), ownerId, forceHttps(request), domains, rules(request));
            return note(get(id));
        });
    }

    void delete(long id) {
        publisher.change(() -> {
            note(get(id));
            sites.delete(id);
            return null;
        });
        files.deleteSite(id);
    }

    private long ownerId(Caller caller, String owner, long defaultId) {
        if (owner == null) {
            return defaultId;
        }
        if (!caller.isAdmin() && !owner.equals(caller.name())) {
            throw ApiException.forbidden("只有管理员可以把站点交给其他用户");
        }
        return users.findByName(owner).orElseThrow(() -> ApiException.invalid("用户不存在:" + owner)).id();
    }

    private static Site note(Site site) {
        Audit.note("站点 " + site.name() + "(" + String.join("、", site.domains()) + "),所有者 " + site.owner());
        return site;
    }

    private static List<String> domains(SiteRequest request) {
        List<String> domains = request.domains().stream().map(DomainNames::normalize).toList();
        if (domains.stream().distinct().count() != domains.size()) {
            throw ApiException.invalid("域名重复");
        }
        return domains;
    }

    private static void checkPaths(SiteRequest request) {
        List<String> paths = request.rules().stream().map(RuleRequest::path).map(RulePaths::check).toList();
        if (paths.stream().distinct().count() != paths.size()) {
            throw ApiException.invalid("规则的路径重复");
        }
    }

    private static boolean forceHttps(SiteRequest request) {
        return request.forceHttps() == null || request.forceHttps();
    }

    private void checkAvailable(List<String> domains, long exceptSiteId) {
        if (domains.stream().anyMatch(adminDomain::matches)) {
            throw ApiException.conflict("该域名保留给管理 API");
        }
        List<String> taken = sites.takenDomains(domains, exceptSiteId);
        if (!taken.isEmpty()) {
            throw ApiException.conflict("域名已被占用:" + String.join("、", taken));
        }
    }

    private List<Rule> rules(SiteRequest request) {
        return request.rules().stream().map(this::rule).toList();
    }

    private Rule rule(RuleRequest rule) {
        return switch (rule.type()) {
            case PROXY -> {
                if (rule.upstream() == null || rule.spaFallback() != null) {
                    throw ApiException.invalid("PROXY 规则需要 upstream,不能设置 spaFallback:" + rule.path());
                }
                Long upstreamId = sites.findUpstreamId(rule.upstream())
                        .orElseThrow(() -> ApiException.invalid("后端不存在:" + rule.upstream()));
                yield new Rule(rule.path(), RuleType.PROXY, upstreamId, rule.upstream(),
                        Boolean.TRUE.equals(rule.websocket()), false);
            }
            case STATIC -> {
                if (rule.upstream() != null || rule.websocket() != null) {
                    throw ApiException.invalid("STATIC 规则不能设置 upstream 和 websocket:" + rule.path());
                }
                yield new Rule(rule.path(), RuleType.STATIC, null, null, false,
                        Boolean.TRUE.equals(rule.spaFallback()));
            }
        };
    }
}
