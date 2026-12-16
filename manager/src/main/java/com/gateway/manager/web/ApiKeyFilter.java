package com.gateway.manager.web;

import com.gateway.manager.audit.Audit;
import com.gateway.manager.user.Authenticator;
import com.gateway.manager.user.Caller;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 除健康检查和证书机构的域名验证外,所有请求都需要 API Key。能访问哪些内容由 AccessInterceptor 决定。
 * 默认拒绝:以后新增公开路径时要在 {@link #shouldNotFilter} 里明确列出。
 */
@Component
class ApiKeyFilter extends OncePerRequestFilter {

    private static final String PREFIX = "Bearer ";
    /** 匹配未解码的原始路径,并且要完整匹配。只比较前缀的话,可以用 ../ 绕到其他接口。 */
    private static final Pattern PUBLIC = Pattern.compile("/healthz|/\\.well-known/acme-challenge/[A-Za-z0-9_-]+");

    private final Authenticator authenticator;
    private final Audit audit;

    ApiKeyFilter(Authenticator authenticator, Audit audit) {
        this.authenticator = authenticator;
        this.audit = audit;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return PUBLIC.matcher(request.getRequestURI()).matches();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        Optional<Caller> caller = header != null && header.startsWith(PREFIX)
                ? authenticator.authenticate(header.substring(PREFIX.length())) : Optional.empty();
        if (caller.isPresent()) {
            request.setAttribute(Caller.ATTRIBUTE, caller.get());
            try {
                chain.doFilter(request, response);
            } finally {
                audit.record(request, response.getStatus(), caller.get());
            }
            return;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"title\":\"Unauthorized\",\"status\":401,\"detail\":\"API Key 缺失或不正确\"}");
    }
}
