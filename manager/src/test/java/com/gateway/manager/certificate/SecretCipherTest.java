package com.gateway.manager.certificate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.gateway.manager.GatewayProperties;
import org.junit.jupiter.api.Test;

class SecretCipherTest {

    private static SecretCipher cipher(String digit) {
        return new SecretCipher(new GatewayProperties(
                null, null, null, digit.repeat(64), null, null, null, null, null, null, null, null, null));
    }

    @Test
    void roundTrip() {
        SecretCipher cipher = cipher("a");
        byte[] encrypted = cipher.encrypt("x", "私钥");
        assertThat(cipher.decrypt("x", encrypted)).isEqualTo("私钥");
        assertThat(cipher.encrypt("x", "私钥")).as("每次的随机数不同").isNotEqualTo(encrypted);
    }

    @Test
    void rejectsWrongKeyAndWrongOwner() {
        byte[] encrypted = cipher("a").encrypt("x", "secret");
        assertThatThrownBy(() -> cipher("b").decrypt("x", encrypted)).hasMessageContaining("GATEWAY_MASTER_KEY");
        assertThatThrownBy(() -> cipher("a").decrypt("y", encrypted)).isInstanceOf(IllegalStateException.class);
    }
}
