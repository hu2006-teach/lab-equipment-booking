package edu.lab.booking;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Extended roles preserve the original app_user USER/ADMIN constraint and existing accounts. */
@Service
public class RoleService {
    private final JdbcTemplate jdbc;
    private static final String ROLE_SQL = "COALESCE(p.role,CASE WHEN u.role='ADMIN' THEN 'ADMIN' ELSE 'STUDENT' END)";
    public RoleService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record UserSummary(long id, String username, String role, boolean enabled, String membership) {}
    public record Teacher(long id, String username) {}

    public String effectiveRole(String username) {
        var roles = jdbc.query("SELECT " + ROLE_SQL + " FROM app_user u LEFT JOIN user_profile p ON p.user_id=u.id WHERE u.username=? AND u.enabled=true",
            (rs,row) -> rs.getString(1), username);
        if (roles.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "账号不存在或已停用");
        return roles.get(0);
    }

    public List<Teacher> assignableTeachers() {
        return jdbc.query("SELECT u.id,u.username FROM app_user u LEFT JOIN user_profile p ON p.user_id=u.id WHERE u.enabled=true AND " + ROLE_SQL + "='TEACHER' ORDER BY u.username",
            (rs,row) -> new Teacher(rs.getLong("id"),rs.getString("username")));
    }

    public List<UserSummary> listUsers() {
        return jdbc.query("SELECT u.id,u.username," + ROLE_SQL + " AS effective_role,u.enabled,COALESCE(m.state,'APPROVED') AS membership FROM app_user u LEFT JOIN lab_membership m ON m.user_id=u.id LEFT JOIN user_profile p ON p.user_id=u.id ORDER BY u.id",
            (rs,row) -> new UserSummary(rs.getLong("id"),rs.getString("username"),rs.getString("effective_role"),rs.getBoolean("enabled"),rs.getString("membership")));
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void changeRole(String actor, long targetId, String requestedRole) {
        if (requestedRole == null || !List.of("STUDENT","TEACHER","ADMIN").contains(requestedRole))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"角色须为学生、教师或管理员");
        // Serialize role mutations, including the last-admin count, under the same lock order.
        jdbc.query("SELECT id FROM app_user ORDER BY id FOR UPDATE", (rs,row) -> rs.getLong(1));
        if (!effectiveRole(actor).equals("ADMIN"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"只有管理员可以配置角色");
        var targets = jdbc.query("SELECT username FROM app_user WHERE id=?", (rs,row) -> rs.getString(1),targetId);
        if (targets.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"用户不存在");
        var existing=listUsers().stream().filter(u->u.id()==targetId).findFirst().orElseThrow();
        BookingService.require(existing.enabled() && existing.membership().equals("APPROVED"),"请先核准并启用该成员");
        if (existing.role().equals("TEACHER") && !requestedRole.equals("TEACHER")) {
            Long pending=jdbc.queryForObject("SELECT COUNT(*) FROM booking_approval a JOIN booking b ON b.id=a.booking_id WHERE a.teacher_id=? AND a.teacher_decision='PENDING' AND b.status='PENDING'",Long.class,targetId);
            BookingService.require(pending==0,"该教师仍有待审核预约，请先完成审核或取消相关申请，再调整角色");
        }
        if (existing.role().equals("ADMIN") && existing.enabled() && !requestedRole.equals("ADMIN")) {
            long admins=listUsers().stream().filter(u->u.enabled()&&u.role().equals("ADMIN")).count();
            BookingService.require(admins>1,"至少保留一名启用的管理员");
        }
        if (jdbc.update("UPDATE user_profile SET role=? WHERE user_id=?",requestedRole,targetId)==0)
            jdbc.update("INSERT INTO user_profile(user_id,role) VALUES (?,?)",targetId,requestedRole);
    }
}
