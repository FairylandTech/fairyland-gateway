package com.gateway.manager.web;

import com.gateway.manager.site.SiteRepository;
import com.gateway.manager.user.Caller;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 普通用户的权限,全部在这里检查。
 * 默认拒绝:新增的接口如果没有加到 {@link #allowed},只有管理员能访问。
 */
@Component
class AccessInterceptor implements HandlerInterceptor, WebMvcConfigurer {

    private static final String API = "/api/v1/";
    private static final String SITE = API + "sites/{siteId}";

    private final SiteRepository sites;

    AccessInterceptor(SiteRepository sites) {
        this.sites = sites;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        Caller caller = (Caller) request.getAttribute(Caller.ATTRIBUTE);
        if (caller.isAdmin()) {
            return true;
        }
        // 用匹配到的接口定义判断,而不是请求的原始路径,避免编码或 ../ 造成误判
        String pattern = String.valueOf(request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        if (!allowed(request.getMethod(), pattern)) {
            throw ApiException.forbidden("需要管理员权限");
        }
        if (pattern.equals(SITE) || pattern.startsWith(SITE + "/")) {
            checkOwner(request, caller);
        }
        return true;
    }

    private static boolean allowed(String method, String pattern) {
        return switch (pattern) {
            case API + "me", API + "sites", API + "api-keys", API + "api-keys/{keyId}" -> true;
            case API + "upstreams", API + "upstreams/{id}" -> method.equals("GET") || method.equals("HEAD");
            default -> pattern.equals(SITE) || pattern.startsWith(SITE + "/");
        };
    }

    /** 他人的站点和不存在的站点返回同样的结果。 */
    private void checkOwner(HttpServletRequest request, Caller caller) {
        Map<?, ?> variables = (Map<?, ?>) request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        String siteId = String.valueOf(variables.get("siteId"));
        boolean owned;
        try {
            owned = sites.isOwner(Long.parseLong(siteId), caller.userId());
        } catch (NumberFormatException e) {
            owned = false;
        }
        if (!owned) {
            throw ApiException.notFound("站点不存在:" + siteId);
        }
    }
}
