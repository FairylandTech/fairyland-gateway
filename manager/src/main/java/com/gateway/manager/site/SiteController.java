package com.gateway.manager.site;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.gateway.manager.site.Site.Rule;
import com.gateway.manager.site.Site.RuleType;
import com.gateway.manager.user.Caller;
import jakarta.validation.Valid;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/sites")
class SiteController {

    /** 不适用于该类型的字段为 null,不会出现在响应里。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record RuleResponse(String path, RuleType type, String upstream, Boolean websocket, Boolean spaFallback) {

        static RuleResponse of(Rule rule) {
            boolean proxy = rule.type() == RuleType.PROXY;
            return new RuleResponse(rule.path(), rule.type(), rule.upstreamName(),
                    proxy ? rule.websocket() : null, proxy ? null : rule.spaFallback());
        }
    }

    record Response(long id, String name, String owner, List<String> domains, boolean forceHttps, List<RuleResponse> rules,
                    Integer currentRelease, Instant createdAt, Instant updatedAt) {

        static Response of(Site site) {
            return new Response(site.id(), site.name(), site.owner(), site.domains(), site.forceHttps(),
                    site.rules().stream().map(RuleResponse::of).toList(), site.currentRelease(),
                    site.createdAt(), site.updatedAt());
        }
    }

    private final SiteService service;
    private final SiteRepository sites;

    SiteController(SiteService service, SiteRepository sites) {
        this.service = service;
        this.sites = sites;
    }

    @GetMapping
    List<Response> list(@RequestAttribute(Caller.ATTRIBUTE) Caller caller) {
        return sites.findAll().stream()
                .filter(site -> caller.isAdmin() || site.ownerId() == caller.userId())
                .map(Response::of).toList();
    }

    @GetMapping("/{siteId}")
    Response get(@PathVariable long siteId) {
        return Response.of(service.get(siteId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    Response create(@RequestAttribute(Caller.ATTRIBUTE) Caller caller, @Valid @RequestBody SiteRequest request) {
        return Response.of(service.create(caller, request));
    }

    @PutMapping("/{siteId}")
    Response update(@RequestAttribute(Caller.ATTRIBUTE) Caller caller, @PathVariable long siteId,
                    @Valid @RequestBody SiteRequest request) {
        return Response.of(service.update(caller, siteId, request));
    }

    @DeleteMapping("/{siteId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@PathVariable long siteId) {
        service.delete(siteId);
    }
}
