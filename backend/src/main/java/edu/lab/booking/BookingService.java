package edu.lab.booking;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.sql.Timestamp;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.server.ResponseStatusException;

@Service
public class BookingService {
    private final JdbcTemplate jdbc;
    private final ApprovalService approvals;
    private final ComplianceService compliance;
    public BookingService(JdbcTemplate jdbc, ApprovalService approvals, ComplianceService compliance) {
        this.jdbc = jdbc; this.approvals = approvals; this.compliance = compliance;
    }
    static LocalDateTime now() { return LocalDateTime.now(ZoneId.of("Asia/Shanghai")); }
    static void require(boolean valid, String message) {
        if (!valid) throw new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
    static String text(String value, int max, String label) {
        if (value == null || value.isBlank() || value.trim().length() > max)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "不能为空且不能超过" + max + "字");
        return value.trim();
    }
    public record Booking(long id, String username, long equipmentId, String equipmentName,
                          LocalDateTime startTime, LocalDateTime endTime, String purpose,
                          String status, String reviewNote, String reviewer, LocalDateTime reviewedAt,
                          LocalDateTime usedAt, LocalDateTime returnedAt, LocalDateTime createdAt,
                          Long teacherId, String teacherName, String teacherDecision, String teacherNote,
                          LocalDateTime teacherReviewedAt) {}
    private static final String SELECT = "SELECT b.*,u.username,e.name AS equipment_name,ap.teacher_id,t.username AS teacher_name,ap.teacher_decision,ap.teacher_note,ap.teacher_reviewed_at FROM booking b JOIN app_user u ON b.user_id=u.id JOIN equipment e ON b.equipment_id=e.id LEFT JOIN booking_approval ap ON ap.booking_id=b.id LEFT JOIN app_user t ON t.id=ap.teacher_id";
    private static final RowMapper<Booking> MAPPER = (rs, row) -> new Booking(rs.getLong("id"),
        rs.getString("username"), rs.getLong("equipment_id"), rs.getString("equipment_name"),
        rs.getObject("start_time", LocalDateTime.class), rs.getObject("end_time", LocalDateTime.class),
        rs.getString("purpose"), rs.getString("status"), rs.getString("review_note"), rs.getString("reviewer"),
        rs.getObject("reviewed_at", LocalDateTime.class), rs.getObject("used_at", LocalDateTime.class),
        rs.getObject("returned_at", LocalDateTime.class), rs.getObject("created_at", LocalDateTime.class),
        rs.getObject("teacher_id", Long.class), rs.getString("teacher_name"), rs.getString("teacher_decision"),
        rs.getString("teacher_note"), rs.getObject("teacher_reviewed_at", LocalDateTime.class));

    public List<Booking> list(String username, boolean admin) {
        return admin ? jdbc.query(SELECT + " ORDER BY b.id DESC", MAPPER)
            : jdbc.query(SELECT + " WHERE u.username=? ORDER BY b.id DESC", MAPPER, username);
    }
    private String lockEquipment(long id) {
        var states = jdbc.query("SELECT status FROM equipment WHERE id=? FOR UPDATE", (rs, row) -> rs.getString(1), id);
        if (states.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备不存在");
        return states.get(0);
    }
    private Booking lockBooking(long id) {
        var equipmentIds = jdbc.query("SELECT equipment_id FROM booking WHERE id=?", (rs, row) -> rs.getLong(1), id);
        if (equipmentIds.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "预约不存在");
        // Always lock the device before the booking, serializing all changes for one device.
        lockEquipment(equipmentIds.get(0));
        jdbc.queryForObject("SELECT id FROM booking WHERE id=? FOR UPDATE", Long.class, id);
        return jdbc.queryForObject(SELECT + " WHERE b.id=?", MAPPER, id);
    }
    private void noConflict(long equipmentId, LocalDateTime start, LocalDateTime end, long exclude) {
        long conflicts = jdbc.queryForObject("SELECT COUNT(*) FROM booking WHERE equipment_id=? AND id<>? AND status IN ('APPROVED','IN_USE') AND start_time < ? AND end_time > ?",
            Long.class, equipmentId, exclude, end, start);
        require(conflicts == 0, "该设备在所选时间已有有效预约，请选择其他时间");
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void create(String username, long equipmentId, LocalDateTime start, LocalDateTime end, String purpose) {
        insertBooking(username,equipmentId,start,end,purpose);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void create(String username, long equipmentId, LocalDateTime start, LocalDateTime end, String purpose, Long teacherId) {
        long id=insertBooking(username,equipmentId,start,end,purpose);
        approvals.assign(id,username,teacherId);
    }
    private long insertBooking(String username, long equipmentId, LocalDateTime start, LocalDateTime end, String purpose) {
        if (start == null || end == null || !start.isAfter(now()) || !end.isAfter(start))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "开始时间须晚于当前时间，结束时间须晚于开始时间");
        String cleanPurpose = text(purpose, 500, "用途");
        Long userId = jdbc.queryForObject("SELECT id FROM app_user WHERE username=? AND enabled=true FOR UPDATE",Long.class,username);
        if (jdbc.queryForObject("SELECT COUNT(*) FROM lab_membership WHERE user_id=? AND state<>'APPROVED'", Long.class,userId)>0)
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,"成员资格需经管理员核准");
        require("AVAILABLE".equals(lockEquipment(equipmentId)), "设备维护或停用中，不能预约");
        noConflict(equipmentId, start, end, -1);
        var key=new GeneratedKeyHolder();
        jdbc.update(connection->{
            var ps=connection.prepareStatement("INSERT INTO booking(user_id,equipment_id,start_time,end_time,purpose,status,created_at) VALUES (?,?,?,?,?,'PENDING',?)",new String[]{"id"});
            ps.setLong(1,userId);ps.setLong(2,equipmentId);ps.setTimestamp(3,Timestamp.valueOf(start));
            ps.setTimestamp(4,Timestamp.valueOf(end));ps.setString(5,cleanPurpose);ps.setTimestamp(6,Timestamp.valueOf(now()));return ps;
        },key);
        return key.getKey().longValue();
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void cancel(long id, String username) {
        Booking b = lockBooking(id);
        if (!b.username().equals(username)) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只能取消自己的预约");
        require(b.status().equals("PENDING") || (b.status().equals("APPROVED") && now().isBefore(b.startTime())), "当前状态或时间不允许取消");
        jdbc.update("UPDATE booking SET status='CANCELLED' WHERE id=?", id);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void review(long id, boolean approve, String note, String reviewer) {
        Booking b = lockBooking(id);
        require(b.status().equals("PENDING"), "只能审批待审核预约");
        approvals.adminGate(id,approve);
        String cleanNote = approve ? (note == null ? "" : note.trim()) : text(note, 500, "驳回原因");
        if (cleanNote.length() > 500) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "审批意见不能超过500字");
        if (approve) {
            require(!b.username().equals(reviewer), "不能审批自己的预约，请由另一位管理员处理");
            require(b.startTime().isAfter(now()), "预约开始时间已过，请重新申请");
            require("AVAILABLE".equals(lockEquipment(b.equipmentId())), "设备维护或停用中，无法通过");
            noConflict(b.equipmentId(), b.startTime(), b.endTime(), id);
        }
        jdbc.update("UPDATE booking SET status=?,review_note=?,reviewer=?,reviewed_at=? WHERE id=?",
            approve ? "APPROVED" : "REJECTED", cleanNote, reviewer, now(), id);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void use(long id) {
        Booking b = lockBooking(id);
        require(b.status().equals("APPROVED"), "只有已通过预约才能领用");
        LocalDateTime time = now();
        require(!time.isBefore(b.startTime()) && time.isBefore(b.endTime()), "仅可在预约时间段内领用");
        require("AVAILABLE".equals(lockEquipment(b.equipmentId())), "设备维护或停用中，不能领用");
        require(jdbc.queryForObject("SELECT COUNT(*) FROM booking WHERE equipment_id=? AND status='IN_USE'", Long.class, b.equipmentId()) == 0,
            "设备尚未归还，暂不可领用");
        jdbc.update("UPDATE booking SET status='IN_USE',used_at=? WHERE id=?", time, id);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void giveBack(long id) {
        Booking b = lockBooking(id);
        require(b.status().equals("IN_USE"), "只有使用中的预约才能归还");
        LocalDateTime time=now();
        jdbc.update("UPDATE booking SET status='COMPLETED',returned_at=? WHERE id=?", time, id);
        compliance.recordReturn(id,time);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void checkIn(long id,String username){
        Booking b=lockBooking(id);
        if(!b.username().equals(username))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"只能签到自己的预约");
        use(id);
    }
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void returnMine(long id,String username){
        Booking b=lockBooking(id);
        if(!b.username().equals(username))throw new ResponseStatusException(HttpStatus.FORBIDDEN,"只能归还自己的预约");
        giveBack(id);
    }
    public record EquipmentInput(String code, String name, String category, String location, String status) {}
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void saveEquipment(Long id, EquipmentInput input) {
        String code = text(input.code(), 50, "编号");
        String name = text(input.name(), 100, "名称");
        String category = text(input.category(), 100, "分类");
        String location = text(input.location(), 100, "位置");
        if (input.status() == null || !List.of("AVAILABLE", "MAINTENANCE", "DISABLED").contains(input.status()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "设备状态无效");
        if (id == null) jdbc.update("INSERT INTO equipment(code,name,category,location,status) VALUES (?,?,?,?,?)", code,name,category,location,input.status());
        else {
            lockEquipment(id);
            if (input.status().equals("AVAILABLE")) require(jdbc.queryForObject(
                "SELECT COUNT(*) FROM maintenance_ticket WHERE equipment_id=? AND status='PROCESSING'", Long.class, id) == 0, "设备仍有维修中工单，请先完成工单");
            if (!input.status().equals("AVAILABLE")) require(jdbc.queryForObject(
                "SELECT COUNT(*) FROM booking WHERE equipment_id=? AND status='IN_USE'", Long.class, id) == 0, "设备仍在使用，归还后才能维护或停用");
            jdbc.update("UPDATE equipment SET code=?,name=?,category=?,location=?,status=? WHERE id=?", code,name,category,location,input.status(),id);
        }
    }
}
