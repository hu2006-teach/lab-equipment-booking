package edu.lab.booking;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ApprovalService {
    private final JdbcTemplate jdbc;
    private final RoleService roles;
    public ApprovalService(JdbcTemplate jdbc,RoleService roles) { this.jdbc=jdbc;this.roles=roles; }

    public record TeacherBooking(long id,String username,long equipmentId,String equipmentName,
        LocalDateTime startTime,LocalDateTime endTime,String purpose,String status,
        long teacherId,String teacherName,String teacherDecision,String teacherNote,LocalDateTime teacherReviewedAt) {}

    /** Called inside the booking-creation transaction; never expose the primitive insert over HTTP. */
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void assign(long bookingId,String username,Long teacherId) {
        String role=roles.effectiveRole(username);
        if (!role.equals("STUDENT")) return; // Teachers' and administrators' requests go to final admin review.
        var teachers=roles.assignableTeachers();
        if (teacherId==null) {
            if (teachers.size()==1) teacherId=teachers.get(0).id();
            else if (teachers.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT,"尚无可审核的教师，请联系管理员配置教师账号");
            else throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请选择审核教师");
        }
        final long selectedId=teacherId;
        var teacher=teachers.stream().filter(t->t.id()==selectedId).findFirst()
            .orElseThrow(()->new ResponseStatusException(HttpStatus.BAD_REQUEST,"所选教师不存在、已停用或已不具有教师角色"));
        if (teacher.username().equals(username)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,"不能审核自己的预约");
        // Coordinate with role changes: after acquiring the user lock, validate again before assigning.
        jdbc.queryForObject("SELECT id FROM app_user WHERE id=? FOR UPDATE",Long.class,selectedId);
        if(!roles.effectiveRole(teacher.username()).equals("TEACHER"))
            throw new ResponseStatusException(HttpStatus.CONFLICT,"所选教师角色已改变，请重新选择教师");
        jdbc.update("INSERT INTO booking_approval(booking_id,teacher_id,teacher_note,teacher_decision) VALUES (?,?,'','PENDING')",bookingId,selectedId);
    }

    public List<TeacherBooking> teacherList(String username,boolean admin) {
        String sql="SELECT b.id,u.username,b.equipment_id,e.name AS equipment_name,b.start_time,b.end_time,b.purpose,b.status,a.teacher_id,t.username AS teacher_name,a.teacher_decision,a.teacher_note,a.teacher_reviewed_at FROM booking b JOIN app_user u ON u.id=b.user_id JOIN equipment e ON e.id=b.equipment_id JOIN booking_approval a ON a.booking_id=b.id JOIN app_user t ON t.id=a.teacher_id";
        Object[] args=admin?new Object[]{}:new Object[]{username};
        return jdbc.query(sql+(admin?"":" WHERE t.username=?")+" ORDER BY b.id DESC",(rs,row)->new TeacherBooking(
            rs.getLong("id"),rs.getString("username"),rs.getLong("equipment_id"),rs.getString("equipment_name"),
            rs.getObject("start_time",LocalDateTime.class),rs.getObject("end_time",LocalDateTime.class),rs.getString("purpose"),rs.getString("status"),
            rs.getLong("teacher_id"),rs.getString("teacher_name"),rs.getString("teacher_decision"),rs.getString("teacher_note"),rs.getObject("teacher_reviewed_at",LocalDateTime.class)),args);
    }

    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void teacherReview(long id,boolean approve,String note,String reviewer,boolean admin) {
        if (!roles.effectiveRole(reviewer).equals("TEACHER"))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"教师审核须由分配的教师本人处理");
        var ids=jdbc.query("SELECT equipment_id FROM booking WHERE id=?",(rs,row)->rs.getLong(1),id);
        if(ids.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"预约不存在");
        jdbc.queryForObject("SELECT id FROM equipment WHERE id=? FOR UPDATE",Long.class,ids.get(0));
        jdbc.queryForObject("SELECT id FROM booking WHERE id=? FOR UPDATE",Long.class,id);
        var approvals=jdbc.query("SELECT a.teacher_id,t.username,a.teacher_decision FROM booking_approval a JOIN app_user t ON t.id=a.teacher_id WHERE a.booking_id=? FOR UPDATE",
            (rs,row)->new String[]{rs.getString("username"),rs.getString("teacher_decision")},id);
        if(approvals.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"该预约没有教师审核环节");
        if(!approvals.get(0)[0].equals(reviewer))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"只能审核分配给自己的预约");
        String status=jdbc.queryForObject("SELECT status FROM booking WHERE id=?",String.class,id);
        String owner=jdbc.queryForObject("SELECT u.username FROM booking b JOIN app_user u ON u.id=b.user_id WHERE b.id=?",String.class,id);
        if(owner.equals(reviewer))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"不能审核自己的预约");
        BookingService.require("PENDING".equals(status)&&"PENDING".equals(approvals.get(0)[1]),"预约或教师审核状态已改变，不能重复审核");
        String clean=approve?(note==null?"":note.trim()):BookingService.text(note,500,"驳回原因");
        if(clean.length()>500)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"审核意见不能超过500字");
        if(approve) {
            LocalDateTime start=jdbc.queryForObject("SELECT start_time FROM booking WHERE id=?",LocalDateTime.class,id);
            BookingService.require(start.isAfter(BookingService.now()),"预约开始时间已过，请申请人重新预约");
        }
        var now=BookingService.now();
        jdbc.update("UPDATE booking_approval SET teacher_decision=?,teacher_note=?,teacher_reviewed_at=? WHERE booking_id=?",approve?"APPROVED":"REJECTED",clean,now,id);
        if(!approve)jdbc.update("UPDATE booking SET status='REJECTED',review_note=?,reviewer=?,reviewed_at=? WHERE id=?",clean,reviewer,now,id);
    }

    /** Must be invoked while the caller holds the device and booking locks. */
    public void adminGate(long id,boolean approve) {
        if(!approve)return;
        var decisions=jdbc.query("SELECT teacher_decision FROM booking_approval WHERE booking_id=?",(rs,row)->rs.getString(1),id);
        // Legacy bookings and requests by teachers/admins legitimately have no first-stage row.
        if(!decisions.isEmpty())BookingService.require("APPROVED".equals(decisions.get(0)),"请先由指定教师审核通过，再由管理员确认");
    }
}
