package edu.lab.booking;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Self-service credentials are bound to an immutable user id, never to a request body id. */
@Service
public class AccountService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    public AccountService(JdbcTemplate jdbc, PasswordEncoder encoder) { this.jdbc=jdbc;this.encoder=encoder; }

    public record Account(long id,String username,String role) {}
    public record Change(String username,String currentPassword,String newPassword,String confirmPassword) {}
    private record Row(long id,String username,String hash,String role,boolean enabled,long version) {}
    private static final String SELECT="SELECT u.id,u.username,u.password_hash,u.enabled,COALESCE(p.role,CASE WHEN u.role='ADMIN' THEN 'ADMIN' ELSE 'STUDENT' END) AS effective_role,COALESCE(s.credential_version,0) AS credential_version FROM app_user u LEFT JOIN user_profile p ON p.user_id=u.id LEFT JOIN account_security s ON s.user_id=u.id";

    private long identity(Authentication auth) {
        if(auth==null||!auth.isAuthenticated())throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"请先登录");
        if(auth.getPrincipal() instanceof SecurityConfiguration.DatabaseUser user)return user.id();
        // Compatibility for server-side MockMvc identities, which clients cannot create.
        return jdbc.query("SELECT id FROM app_user WHERE username=?",(rs,n)->rs.getLong(1),auth.getName()).stream()
            .findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"登录状态已失效，请重新登录"));
    }
    private Row row(long id) {
        return jdbc.query(SELECT+" WHERE u.id=?",(rs,n)->new Row(rs.getLong("id"),rs.getString("username"),rs.getString("password_hash"),rs.getString("effective_role"),rs.getBoolean("enabled"),rs.getLong("credential_version")),id)
            .stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.UNAUTHORIZED,"账号不存在或已失效"));
    }
    private void verifySession(Row row,Authentication auth) {
        if(!row.enabled()||(auth.getPrincipal() instanceof SecurityConfiguration.DatabaseUser user && user.version()!=row.version()))
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"登录状态已变更，请重新登录");
    }
    public Account current(Authentication auth) {
        Row row=row(identity(auth));verifySession(row,auth);return new Account(row.id(),row.username(),row.role());
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public Account change(Authentication auth,Change input) {
        if(input==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请填写账号设置");
        // Registration uses the same namespace lock. No equipment or booking locks are taken here.
        jdbc.queryForObject("SELECT setting_value FROM app_setting WHERE setting_key='account.names.lock' FOR UPDATE",String.class);
        long id=identity(auth);
        if(jdbc.query("SELECT id FROM app_user WHERE id=? FOR UPDATE",(rs,n)->rs.getLong(1),id).isEmpty())
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"账号不存在或已失效");
        Row row=row(id);verifySession(row,auth);
        String current=input.currentPassword();
        if(current==null||current.getBytes(StandardCharsets.UTF_8).length>72||!encoder.matches(current,row.hash()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"当前密码不正确");
        String username=input.username()==null?row.username():input.username().trim().toLowerCase(Locale.ROOT);
        if(!username.equals(row.username())&&!username.matches("[a-z][a-z0-9_]{3,31}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"账号须为4—32位字母、数字或下划线，以字母开头");
        String password=input.newPassword();
        boolean changingPassword=password!=null&&!password.isEmpty();
        if(changingPassword) {
            if(password.length()<8||password.length()>64||password.isBlank()||password.getBytes(StandardCharsets.UTF_8).length>72)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"新密码须为8—64个字符，UTF-8编码不超过72字节");
            if(!password.equals(input.confirmPassword()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"两次新密码不一致");
            if(encoder.matches(password,row.hash()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"新密码不能与当前密码相同");
        } else if(input.confirmPassword()!=null&&!input.confirmPassword().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请先填写新密码");
        }
        boolean changingName=!username.equals(row.username());
        if(!changingName&&!changingPassword)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请修改登录账号或设置新密码");
        Long count=jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE username=? AND id<>?",Long.class,username,id);
        if(count!=0)throw new ResponseStatusException(HttpStatus.CONFLICT,"该账号已被使用，请更换账号");
        reserveName(row.username(),id);reserveName(username,id);
        try {
            jdbc.update("UPDATE app_user SET username=?,password_hash=? WHERE id=?",username,changingPassword?encoder.encode(password):row.hash(),id);
        } catch(DuplicateKeyException collision) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,"该账号已被使用，请更换账号");
        }
        if(jdbc.update("UPDATE account_security SET credential_version=credential_version+1 WHERE user_id=?",id)==0)
            jdbc.update("INSERT INTO account_security(user_id,credential_version) VALUES (?,1)",id);
        jdbc.update("DELETE FROM recovery_code WHERE user_id=?",id);
        // User ids keep reservation/teacher ownership stable. String audit fields stay as snapshots;
        // account_alias preserves their original owner's identity even for requests already in flight.
        return new Account(id,username,row.role());
    }
    private void reserveName(String username,long userId) {
        var owners=jdbc.query("SELECT user_id FROM account_alias WHERE username=?",(rs,n)->rs.getLong(1),username);
        if(!owners.isEmpty()&&owners.get(0)!=userId)
            throw new ResponseStatusException(HttpStatus.CONFLICT,"该账号已被使用，请更换账号");
        if(owners.isEmpty())jdbc.update("INSERT INTO account_alias(username,user_id) VALUES (?,?)",username,userId);
    }
}
