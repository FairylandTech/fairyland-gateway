package com.gateway.manager.kong;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.gateway.manager.GatewayProperties;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
class KongClient {

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record StatusBody(@JsonProperty("configuration_hash") String configurationHash) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ErrorBody(String message) {
    }

    private final RestClient http;

    KongClient(RestClient.Builder builder, GatewayProperties properties) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(2))
                .build());
        factory.setReadTimeout(Duration.ofSeconds(15));
        this.http = builder.requestFactory(factory).baseUrl(properties.kongAdminUrl().toString()).build();
    }

    /** 提交完整配置。正常返回表示 Kong 已加载。 */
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
                            throw new KongRejectedException(error == null ? "未说明原因" : error.message());
                        }
                        if (!status.is2xxSuccessful()) {
                            throw new KongUnavailableException("Kong 返回状态码 " + status.value(), null);
                        }
                        return null;
                    });
        } catch (RestClientException e) {
            throw new KongUnavailableException("提交配置失败", e);
        }
    }

    /** Kong 当前配置的 MD5,与提交的文本一致。 */
    String currentHash() {
        try {
            StatusBody body = http.get().uri("/status").retrieve().body(StatusBody.class);
            return body == null ? null : body.configurationHash();
        } catch (RestClientException e) {
            throw new KongUnavailableException("读取状态失败", e);
        }
    }
}
