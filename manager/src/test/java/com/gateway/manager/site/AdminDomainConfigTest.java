package com.gateway.manager.site;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.gateway.manager.GatewayProperties;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AdminDomainConfigTest {

    private static AdminDomain create(String domain, String... allow) {
        return new AdminDomain(new GatewayProperties(
                null, domain, List.of(allow), null, null, null, null, null, null, null, null, null, null), null);
    }

    @Test
    void isOptional() {
        assertThat(create("").name()).isEmpty();
        assertThat(create(null).name()).isEmpty();
        assertThat(create("Admin.Example.com").name()).contains("admin.example.com");
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.0.0.1", "10.0.0.0/8", "0.0.0.0/0", "2001:db8::1", "2001:db8::/32", "::/0"})
    void acceptsIpAndCidr(String value) {
        assertThat(create("a.com", value).allow()).containsExactly(value);
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.0.0", "10.0.0.0/33", "10.0.0.256", "example.com", "10.0.0.0/", "10.0.0.0/8/8", "/8",
            "2001:db8::/129", "10.0.0.0/-1", "fe80::1%eth0/64"})
    void rejectsInvalidAllow(String value) {
        assertThatThrownBy(() -> create("a.com", value)).hasMessageContaining("GATEWAY_ADMIN_ALLOW");
    }

    @ParameterizedTest
    @ValueSource(strings = {"admin", "https://a.com", "a.com:443", "*.a.com", "1.2.3.4"})
    void rejectsInvalidDomain(String value) {
        assertThatThrownBy(() -> create(value)).hasMessageContaining("GATEWAY_ADMIN_DOMAIN");
    }
}
