package com.gateway.manager.certificate;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** ACME 账号,以及证书机构验证域名时读取的应答内容。 */
@Repository
class AcmeRepository {

    record Account(String url, String privateKey) {
    }

    private final JdbcClient jdbc;
    private final SecretCipher cipher;

    AcmeRepository(JdbcClient jdbc, SecretCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    Optional<Account> findAccount(String directory) {
        return jdbc.sql("select account_url, private_key from acme_accounts where directory = ?")
                .param(directory)
                .query((rs, n) -> new Account(rs.getString(1), cipher.decrypt(directory, rs.getBytes(2))))
                .optional();
    }

    void saveAccount(String directory, Account account) {
        jdbc.sql("insert into acme_accounts (directory, account_url, private_key) values (?, ?, ?)")
                .params(directory, account.url(), cipher.encrypt(directory, account.privateKey())).update();
    }

    void deleteAccount(String directory) {
        jdbc.sql("delete from acme_accounts where directory = ?").param(directory).update();
    }

    Optional<String> findKeyAuthorization(String token) {
        return jdbc.sql("select key_authorization from acme_challenges where token = ?")
                .param(token).query(String.class).optional();
    }

    void saveChallenge(String token, String keyAuthorization) {
        jdbc.sql("delete from acme_challenges where created_at < now() - interval '1 day'").update();
        jdbc.sql("""
                        insert into acme_challenges (token, key_authorization) values (?, ?)
                        on conflict (token) do update set key_authorization = excluded.key_authorization""")
                .params(token, keyAuthorization).update();
    }

    void deleteChallenge(String token) {
        jdbc.sql("delete from acme_challenges where token = ?").param(token).update();
    }
}
