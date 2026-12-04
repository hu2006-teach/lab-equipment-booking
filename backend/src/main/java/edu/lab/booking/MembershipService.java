package edu.lab.booking;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MembershipService {
    public record Status(String state, String note) {}
    private final JdbcTemplate jdbc;
    private final RoleService roles;
    private final PasswordEncoder encoder;
    private final SecureRandom random = new SecureRandom();

    MembershipService(JdbcTemplate jdbc, RoleService roles, PasswordEncoder encoder) {
        this.jdbc = jdbc;
        this.roles = roles;
        this.encoder = encoder;
    }

    public Status status(String username) {
        return jdbc.queryForObject("""
            SELECT COALESCE(m.state,'APPROVED'), COALESCE(m.note,'') FROM app_user u
            LEFT JOIN lab_membership m ON m.user_id=u.id WHERE u.username=?
            """, (rs,n) -> new Status(rs.getString(1),rs.getString(2)), username);
    }

    private RoleService.UserSummary lockTarget(String actor, long id) {
        jdbc.query("SELECT id FROM app_user ORDER BY id FOR UPDATE", (rs,n) -> rs.getLong(1));
        if (!roles.effectiveRole(actor).equals("ADMIN"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "需要管理员权限");
        var user = roles.listUsers().stream().filter(u -> u.id()==id).findFirst()
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,"成员不存在"));
        BookingService.require(!user.username().equals(actor),"请由另一位管理员处理本账号");
        return user;
    }

    private void audit(String actor, long id, String action, String note) {
        jdbc.update("""
            INSERT INTO member_action(user_id,actor_id,action_name,note,occurred_at)
            SELECT ?,id,?,?,? FROM app_user WHERE username=?
            """, id, action, note, BookingService.now(), actor);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void decide(String actor, long id, String action, String reason) {
        var target = lockTarget(actor,id);
        String note = BookingService.text(reason,500,"处理说明");
        switch (action == null ? "" : action) {
            case "approve", "reject" -> {
                boolean approve = action.equals("approve");
                int updated = jdbc.update("""
                    UPDATE lab_membership SET state=?,note=? WHERE user_id=? AND
                    (state='PENDING' OR (state='REJECTED' AND ?))
                    """, approve ? "APPROVED":"REJECTED",note,id,approve);
                BookingService.require(updated==1 && target.enabled(),"当前状态无法执行该审核操作");
            }
            case "disable", "enable" -> {
                boolean enable = action.equals("enable");
                BookingService.require(target.enabled()!=enable,"成员启用状态已变化");
                if (!enable && target.role().equals("TEACHER")) {
                    var waiting = jdbc.queryForObject("""
                        SELECT COUNT(*) FROM booking_approval a JOIN booking b ON b.id=a.booking_id
                        WHERE a.teacher_id=? AND a.teacher_decision='PENDING' AND b.status='PENDING'
                        """, Long.class,id);
                    BookingService.require(waiting==0,"请先处理或取消这位教师待审的预约");
                }
                jdbc.update("UPDATE app_user SET enabled=? WHERE id=?",enable,id);
                revokeCredentials(id);
            }
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"未知成员操作");
        }
        audit(actor,id,action,note);
    }

    private void revokeCredentials(long id) {
        jdbc.update("DELETE FROM recovery_code WHERE user_id=?",id);
        if (jdbc.update("UPDATE account_security SET credential_version=credential_version+1 WHERE user_id=?",id)==0)
            jdbc.update("INSERT INTO account_security(user_id,credential_version) VALUES (?,1)",id);
    }

    private static String digest(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public String issueCode(String actor,long id,String reason) {
        var target=lockTarget(actor,id);
        BookingService.require(target.enabled(),"该账号已停用");
        String note=BookingService.text(reason,500,"身份核验说明");
        byte[] bytes=new byte[24];
        random.nextBytes(bytes);
        String code=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("DELETE FROM recovery_code WHERE user_id=?",id);
        jdbc.update("INSERT INTO recovery_code(user_id,digest,expires_at) VALUES (?,?,?)",
            id,digest(code),BookingService.now().plusMinutes(15));
        audit(actor,id,"issue_recovery",note);
        return code;
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void recover(String code,String password) {
        if (password==null || password.isBlank() || password.length()<8 || password.length()>64 ||
                password.getBytes(StandardCharsets.UTF_8).length>72)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"新密码须为8至64个字符，UTF-8编码不超过72字节");
        String hash=digest(code==null ? "" : code.trim());
        List<Long> ids=jdbc.query("SELECT user_id FROM recovery_code WHERE digest=?", (rs,n)->rs.getLong(1),hash);
        if (ids.isEmpty()) throw invalidCode();
        long id=ids.get(0);
        Boolean enabled=jdbc.queryForObject("SELECT enabled FROM app_user WHERE id=? FOR UPDATE",Boolean.class,id);
        if (!Boolean.TRUE.equals(enabled) || jdbc.update("DELETE FROM recovery_code WHERE user_id=? AND digest=? AND expires_at>?",id,hash,BookingService.now())!=1)
            throw invalidCode();
        jdbc.update("UPDATE app_user SET password_hash=? WHERE id=?",encoder.encode(password),id);
        revokeCredentials(id);
    }
    private ResponseStatusException invalidCode() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,"恢复码无效或已过期");
    }
}
