package edu.lab.booking;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@RestController
public class RegistrationController {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    public RegistrationController(JdbcTemplate jdbc, PasswordEncoder encoder) {
        this.jdbc = jdbc; this.encoder = encoder;
    }
    public record Registration(String username, String password, String confirmPassword) {}

    @PostMapping("/api/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Map<String,String> register(@RequestBody Registration input) {
        String username = input.username() == null ? "" : input.username().trim().toLowerCase(Locale.ROOT);
        if (!username.matches("[a-z][a-z0-9_]{3,31}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "账号须为4—32位字母、数字或下划线，以字母开头");
        String password = input.password();
        if (password == null || password.length() < 8 || password.length() > 64 || password.isBlank()
                || password.getBytes(StandardCharsets.UTF_8).length > 72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "密码须为8—64个字符，UTF-8编码不超过72字节");
        if (!password.equals(input.confirmPassword()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "两次输入的密码不一致");
        // Public registration always creates a normal user; client-supplied roles are never used.
        try {
            jdbc.queryForObject("SELECT setting_key FROM app_setting WHERE setting_key='account.names.lock' FOR UPDATE",String.class);
            if(jdbc.queryForObject("SELECT COUNT(*) FROM account_alias WHERE username=?",Long.class,username)>0)
                throw new ResponseStatusException(HttpStatus.CONFLICT,"该账号名已被使用，请更换账号");
            jdbc.update("INSERT INTO app_user(username,password_hash,role,enabled) VALUES (?,?,'USER',true)",
                username, encoder.encode(password));
            Long id=jdbc.queryForObject("SELECT id FROM app_user WHERE username=?",Long.class,username);
            jdbc.update("INSERT INTO lab_membership(user_id,state,note) VALUES (?,'PENDING','')",id);
            jdbc.update("INSERT INTO account_alias(username,user_id) VALUES (?,?)",username,id);
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "该账号已被注册，请更换账号");
        }
        return Map.of("username", username, "message", "注册成功，登录后可查看成员审核进度");
    }
}
