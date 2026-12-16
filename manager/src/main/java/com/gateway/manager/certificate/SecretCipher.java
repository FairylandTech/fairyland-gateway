package com.gateway.manager.certificate;

import com.gateway.manager.GatewayProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/** 用主密钥加密要存入数据库的私钥(AES-256-GCM)。 */
@Component
class SecretCipher {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    SecretCipher(GatewayProperties properties) {
        this.key = new SecretKeySpec(HexFormat.of().parseHex(properties.masterKey()), "AES");
    }

    /** owner 是密文所属的对象。解密时必须一致,防止把一条记录的密文挪到另一条上使用。 */
    byte[] encrypt(String owner, String plain) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            byte[] encrypted = cipher(Cipher.ENCRYPT_MODE, owner, iv).doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] result = Arrays.copyOf(iv, IV_BYTES + encrypted.length);
            System.arraycopy(encrypted, 0, result, IV_BYTES, encrypted.length);
            return result;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("加密失败", e);
        }
    }

    String decrypt(String owner, byte[] data) {
        try {
            byte[] iv = Arrays.copyOf(data, IV_BYTES);
            byte[] plain = cipher(Cipher.DECRYPT_MODE, owner, iv).doFinal(data, IV_BYTES, data.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("私钥解密失败,请检查 GATEWAY_MASTER_KEY 是否与数据库匹配:" + owner, e);
        }
    }

    private Cipher cipher(int mode, String owner, byte[] iv) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance(ALGORITHM);
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD(owner.getBytes(StandardCharsets.UTF_8));
        return cipher;
    }
}
