package edu.lab.booking;

import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("prod & !local")
class ProductionAdmin implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwords;
    private final String username;
    private final String password;

    ProductionAdmin(JdbcTemplate jdbc, PasswordEncoder passwords,
                    @Value("${LAB_BOOTSTRAP_USER:}") String username,
                    @Value("${LAB_BOOTSTRAP_PASSWORD:}") String password) {
        this.jdbc = jdbc;
        this.passwords = passwords;
        this.username = username;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        jdbc.queryForObject("SELECT setting_key FROM app_setting WHERE setting_key='account.names.lock' FOR UPDATE", String.class);
        if (jdbc.queryForObject("SELECT COUNT(*) FROM app_user", Long.class) > 0) return;
        if (!username.matches("[a-z][a-z0-9_]{3,31}") || password.isBlank() || password.length() < 16 ||
            password.length() > 64 || password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new IllegalStateException("Configure a valid initial administrator and a unique 16–64 character password");
        jdbc.update("INSERT INTO app_user(username,password_hash,role,enabled) VALUES (?,?,'ADMIN',true)", username, passwords.encode(password));
        jdbc.update("INSERT INTO account_alias(username,user_id) SELECT username,id FROM app_user WHERE username=?", username);
    }
}
