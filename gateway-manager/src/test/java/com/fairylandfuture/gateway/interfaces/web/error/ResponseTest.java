package com.fairylandfuture.gateway.interfaces.web.error;

import com.fairylandfuture.gateway.IntegrationTest;
import com.fairylandfuture.gateway.common.trace.Trace;
import com.fairylandfuture.gateway.interfaces.web.trace.TraceFilter;
import com.jayway.jsonpath.JsonPath;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 统一的返回格式。
 */
class ResponseTest extends IntegrationTest {

    /**
     * 检查格式,返回 data。
     */
    private static Object verify(MvcTestResult result, int status, String message) {
        assertThat(result).hasStatus(status).hasContentTypeCompatibleWith(MediaType.APPLICATION_JSON);
        Map<String, Object> body = JsonPath.read(
                new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8), "$");
        assertThat(body).containsOnlyKeys("code", "message", "data", "traceId")
                .containsEntry("code", status)
                .containsEntry("traceId", result.getResponse().getHeader(TraceFilter.HEADER));
        assertThat((String) body.get("message")).isNotBlank().contains(message);
        return body.get("data");
    }

    @Test
    void wrapsSuccess() {
        assertThat(verify(createUpstream("a", "a:80"), 201, "成功")).isInstanceOf(Map.class);
        assertThat(verify(call(HttpMethod.GET, "/api/v1/upstreams/1", null), 200, "成功")).isInstanceOf(Map.class);
        assertThat(verify(call(HttpMethod.GET, "/api/v1/upstreams", null), 200, "成功"))
                .asInstanceOf(InstanceOfAssertFactories.LIST).hasSize(1);
        assertThat(verify(call(HttpMethod.GET, "/api/v1/sites", null), 200, "成功")).isEqualTo(List.of());
    }

    @Test
    void deletingReturnsNoContent() {
        createUpstream("a", "a:80");
        assertThat(call(HttpMethod.DELETE, "/api/v1/upstreams/1", null)).hasStatus(204).bodyText().isEmpty();
    }

    @Test
    void wrapsErrors() {
        createUpstream("a", "a:80");
        assertThat(verify(call(HttpMethod.GET, "/api/v1/sites/9", null), 404, "站点不存在")).isNull();
        assertThat(verify(createUpstream("a", "a:80"), 409, "")).isNull();
        assertThat(verify(createUpstream("Bad Name", "b:80"), 422, "name")).isNull();
        assertThat(verify(callAs("wrong", HttpMethod.GET, "/api/v1/me", null), 401, "API Key")).isNull();
    }

    @Test
    void wrapsErrorsRaisedBySpring() {
        assertThat(verify(call(HttpMethod.POST, "/api/v1/upstreams", "{"), 400, "")).isNull();
        assertThat(verify(call(HttpMethod.GET, "/api/v1/upstreams/x", null), 400, "")).isNull();
        assertThat(verify(call(HttpMethod.GET, "/api/v1/missing", null), 404, "")).isNull();
        assertThat(verify(call(HttpMethod.PATCH, "/api/v1/upstreams", null), 405, "")).isNull();
    }

    @Test
    void internalErrorReturnsTraceId() {
        String id = Trace.newId();
        try (var _ = Trace.start(id)) {
            assertThat(new ApiExceptionHandler().handle(new IllegalStateException("测试")).getBody().getTraceId())
                    .isEqualTo(id);
        }
    }

    @Test
    void plainTextIsNotWrapped() {
        assertThat(mvc.get().uri("/healthz").exchange()).hasStatusOk().bodyText().isEqualTo("ok");
    }
}
