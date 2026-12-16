package com.gateway.manager;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("gateway")
public record GatewayProperties(
        @NotNull @Size(min = 32, message = "GATEWAY_ADMIN_KEY 至少需要 32 个字符") String adminKey,
        String adminDomain,
        List<String> adminAllow,
        @NotNull @Pattern(regexp = "[0-9a-f]{64}", message = "GATEWAY_MASTER_KEY 应为 64 个十六进制字符")
        String masterKey,
        @NotNull URI kongAdminUrl,
        @NotNull Path kongConfigFile,
        @NotNull Path sitesDir,
        @NotNull @Valid Release release,
        @NotNull Set<String> reservedHosts,
        @NotBlank String controlSubnet,
        @NotNull Duration reconcileInitialDelay,
        @NotNull Duration reconcileInterval,
        @NotNull @Valid Acme acme) {

    /** 发布静态文件的限制。 */
    public record Release(@NotNull DataSize maxUpload, @NotNull DataSize maxExtracted, @Min(1) int maxFiles,
                          @Min(1) int keep) {
    }

    /** directory 是证书机构的 ACME 地址,email 可以为空。 */
    public record Acme(boolean termsAgreed, @NotNull URI directory, String email, @NotNull Duration checkInterval) {
    }
}
