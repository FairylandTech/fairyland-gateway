package com.fairylandfuture.gateway.interfaces.web.security;

import com.fairylandfuture.gateway.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import static org.assertj.core.api.Assertions.assertThat;

class AdminPageTest extends IntegrationTest {

    @ParameterizedTest
    @ValueSource(strings = {"/", "/index.html", "/ui/app.js", "/ui/app.css", "/ui/swagger-ui/index.html",
            "/ui/swagger-ui/swagger-initializer.js", "/ui/api-docs", "/ui/api-docs/swagger-config"})
    void servesPageWithoutKey(String path) {
        MvcTestResult result = mvc.get().uri(path).exchange();
        assertThat(result).hasStatusOk().headers().hasValue("X-Content-Type-Options", "nosniff");
        assertThat(result.getResponse().getHeader("Content-Security-Policy"))
                .contains("script-src 'self'", "frame-ancestors 'none'");
    }

    @Test
    void browserChecksForUpdates() {
        assertThat(mvc.get().uri("/ui/app.js")).headers().hasValue("Cache-Control", "no-cache");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/ui/", "/ui/other.js", "/ui/../api/v1/sites", "/application.yml", "/ui/app.js/x", "/v3/api-docs",
            "/swagger-ui/index.html", "/ui/swagger-ui/../../api/v1/sites", "/ui/swagger-ui/a/b", "/ui/api-docs/x"})
    void everythingElseStillNeedsKey(String path) {
        assertThat(mvc.get().uri(path)).hasStatus(401);
    }
}
