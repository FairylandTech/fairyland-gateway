package com.fairylandfuture.gateway.interfaces.web.openapi;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.tags.Tag;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * API 文档的公共部分。每个接口和字段的说明写在控制器和 payload 的注解里。
 */
@Configuration
class OpenApiConfiguration {

    private static final String SECURITY = "API Key";
    /**
     * 文档里的显示顺序。
     */
    private static final List<String> TAGS = List.of("站点", "访问密钥", "发布版本", "证书", "后端", "API Key", "用户", "系统");
    private static final Map<String, String> RESPONSE_FIELDS = Map.of(
            "code", "与 HTTP 状态码相同",
            "message", "成功时为“成功”,出错时为原因",
            "data", "返回的内容,出错时为 null",
            "traceId", "用来在日志里查找这次请求,与响应头 X-Trace-Id 相同");

    @Bean
    OpenAPI openApi() {
        return new OpenAPI()
                .info(new Info().title("Fairyland Gateway 管理 API").version("v1").description("""
                        所有接口都需要 API Key,点击 Authorize 填写后可以直接调用。**调用的是真实的网关,修改会立即生效。**

                        | 状态码 | 含义 |
                        |--------|------|
                        | `400` | JSON 格式错误或有不认识的字段 |
                        | `401` | 密钥缺失、错误、已过期,或用户已停用 |
                        | `403` | 需要管理员权限 |
                        | `404` | 不存在,或是他人的站点 |
                        | `409` | 与当前状态冲突,如域名已被占用、后端正在使用 |
                        | `413` | 上传的 zip 过大 |
                        | `422` | 内容不合法,或 Kong 校验未通过 |
                        | `500` | 内部错误。用返回的 `traceId` 查 manager 日志 |
                        | `503` | Kong 未响应,修改已回滚 |
                        """))
                // 相对地址:经过 Kong 时,manager 看到的协议和端口与浏览器的不同
                .servers(List.of(new Server().url("/")))
                .components(new Components().addSecuritySchemes(SECURITY, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").description("管理 API 的密钥,以 gwk_ 开头")))
                .addSecurityItem(new SecurityRequirement().addList(SECURITY));
    }

    /**
     * 返回格式 Response 在 gateway-common 模块里,不依赖文档的注解,所以在这里说明。
     */
    @Bean
    OpenApiCustomizer commonResponses() {
        return api -> {
            api.getComponents().getSchemas().forEach((name, schema) -> {
                if (name.startsWith("Response")) {
                    describe(schema);
                }
            });
            api.getPaths().values().stream().flatMap(path -> path.readOperations().stream())
                    .forEach(operation -> operation.getResponses().setDefault(new ApiResponse()
                            .description("出错。格式与成功时相同,data 为 null,原因在 message 里。状态码的含义见文档开头")));
            api.getTags().sort(Comparator.comparingInt((Tag tag) -> TAGS.indexOf(tag.getName())));
        };
    }

    private static void describe(Schema<?> response) {
        response.getProperties().forEach((name, property) -> property.setDescription(RESPONSE_FIELDS.get(name)));
    }
}
