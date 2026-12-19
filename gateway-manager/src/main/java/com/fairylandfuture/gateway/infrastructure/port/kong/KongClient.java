package com.fairylandfuture.gateway.infrastructure.port.kong;

import com.fairylandfuture.gateway.common.exception.ProxyRejectedException;
import com.fairylandfuture.gateway.common.exception.ProxyUnavailableException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.Map;

@Component
@RequiredArgsConstructor
class KongClient {

    private final RestClient http;

    /**
     * 提交完整配置。正常返回表示 Kong 已加载。
     */
    void load(String yaml) {
        try {
            http.post().uri("/config")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("config", yaml))
                    .exchange((request, response) -> {
                        HttpStatusCode status = response.getStatusCode();
                        if (status.value() == 400) {
                            // 只取 message:响应的其他字段可能带有证书私钥
                            ErrorBody error = response.bodyTo(ErrorBody.class);
                            throw new ProxyRejectedException(error == null ? "未说明原因" : error.getMessage());
                        }
                        if (!status.is2xxSuccessful()) {
                            throw new ProxyUnavailableException("Kong 返回状态码 " + status.value(), null);
                        }
                        return null;
                    });
        } catch (RestClientException e) {
            throw new ProxyUnavailableException("提交配置失败", e);
        }
    }

    /**
     * Kong 当前配置的 MD5,与提交的文本一致。配置为空时是 32 个 0。
     */
    String currentHash() {
        try {
            StatusBody body = http.get().uri("/status").retrieve().body(StatusBody.class);
            return body == null ? null : body.getConfigurationHash();
        } catch (RestClientException e) {
            throw new ProxyUnavailableException("读取状态失败", e);
        }
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    static class StatusBody {

        @JsonProperty("configuration_hash")
        private String configurationHash;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    static class ErrorBody {

        private String message;
    }
}
