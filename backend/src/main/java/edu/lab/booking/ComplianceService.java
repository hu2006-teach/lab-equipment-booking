package edu.lab.booking;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Persistent, idempotent compliance events; reminders are their currently open subset. */
@Service
public class ComplianceService {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public ComplianceService(JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.jdbc = jdbc;
        transaction = new TransactionTemplate(manager);
        transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    private record Row(long id, long equipmentId, String status, LocalDateTime end,
                       LocalDateTime used, LocalDateTime returned) {}

    public record Violation(long id, long bookingId, String username, long equipmentId,
                            String equipmentName, String kind, LocalDateTime detectedAt,
                            long minutesLate, String status, LocalDateTime resolvedAt, String note) {}
    public record Reminder(long id, long bookingId, String equipmentName, String kind,
                           long minutesLate, String status, String message) {}

    /** One device transaction at a time: equipment -> booking -> violation, like BookingService. */
    public void sync() {
        LocalDateTime now = BookingService.now();
        List<Long> ids = jdbc.query("SELECT id FROM booking WHERE end_time<? AND "
            + "(status IN ('APPROVED','IN_USE') OR (status='COMPLETED' AND returned_at>end_time)) ORDER BY equipment_id,id",
            (rs, row) -> rs.getLong(1), now);
        for (long id : ids) {
            transaction.executeWithoutResult(ignored -> {
                Row row = lock(id);
                if (row != null) reconcile(row, now);
            });
        }
    }

    // Called after BookingService has updated the row to COMPLETED, in that same transaction.
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void recordReturn(long bookingId, LocalDateTime returnedAt) {
        Row row = lock(bookingId);
        if (row != null) reconcile(row, returnedAt);
    }

    private Row lock(long bookingId) {
        List<Long> equipment = jdbc.query("SELECT equipment_id FROM booking WHERE id=?", (rs, n) -> rs.getLong(1), bookingId);
        if (equipment.isEmpty()) return null;
        jdbc.queryForObject("SELECT id FROM equipment WHERE id=? FOR UPDATE", Long.class, equipment.get(0));
        List<Row> rows = jdbc.query("SELECT id,equipment_id,status,end_time,used_at,returned_at FROM booking WHERE id=? FOR UPDATE",
            (rs, n) -> new Row(rs.getLong("id"), rs.getLong("equipment_id"), rs.getString("status"),
                rs.getObject("end_time", LocalDateTime.class), rs.getObject("used_at", LocalDateTime.class),
                rs.getObject("returned_at", LocalDateTime.class)), bookingId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static long lateMinutes(LocalDateTime end, LocalDateTime actual) {
        if (!actual.isAfter(end)) return 0;
        long seconds = Duration.between(end, actual).getSeconds();
        return Math.max(1, (seconds + 59) / 60);
    }

    private void reconcile(Row row, LocalDateTime detected) {
        if (row.status().equals("APPROVED") && row.used() == null && !detected.isBefore(row.end())) {
            save(row.id(), "NO_SHOW", detected, lateMinutes(row.end(), detected), false, null);
        } else if (row.status().equals("IN_USE") && detected.isAfter(row.end())) {
            save(row.id(), "OVERDUE_RETURN", detected, lateMinutes(row.end(), detected), false, null);
        } else if (row.status().equals("COMPLETED") && row.returned() != null && row.returned().isAfter(row.end())) {
            save(row.id(), "OVERDUE_RETURN", detected, lateMinutes(row.end(), row.returned()), true, row.returned());
        }
    }

    private void save(long bookingId, String kind, LocalDateTime detected, long minutes, boolean resolved, LocalDateTime closed) {
        // Every writer holds the device lock, so the existence check plus unique key is race-safe.
        List<Long> ids = jdbc.query("SELECT id FROM violation WHERE booking_id=? AND kind=?", (rs, n) -> rs.getLong(1), bookingId, kind);
        if (ids.isEmpty()) {
            jdbc.update("INSERT INTO violation(booking_id,kind,detected_at,minutes_late,status,resolved_at,note) VALUES (?,?,?,?,?,?,?)",
                bookingId, kind, detected, minutes, resolved ? "RESOLVED" : "OPEN", closed, "");
        } else {
            // A waiver is an audited decision, never overwritten by the scanner or by returning.
            jdbc.update("UPDATE violation SET minutes_late=?,status=?,resolved_at=? WHERE id=? AND status='OPEN'",
                minutes, resolved ? "RESOLVED" : "OPEN", closed, ids.get(0));
        }
    }

    public List<Violation> list(String username, boolean admin) {
        sync();
        String sql = "SELECT v.*,u.username,e.id AS device_id,e.name AS device_name FROM violation v "
            + "JOIN booking b ON b.id=v.booking_id JOIN app_user u ON u.id=b.user_id JOIN equipment e ON e.id=b.equipment_id"
            + (admin ? "" : " WHERE u.username=?") + " ORDER BY v.id DESC";
        Object[] args = admin ? new Object[]{} : new Object[]{username};
        return jdbc.query(sql, (rs, n) -> new Violation(rs.getLong("id"), rs.getLong("booking_id"), rs.getString("username"),
            rs.getLong("device_id"), rs.getString("device_name"), rs.getString("kind"),
            rs.getObject("detected_at", LocalDateTime.class), rs.getLong("minutes_late"), rs.getString("status"),
            rs.getObject("resolved_at", LocalDateTime.class), rs.getString("note")), args);
    }

    public List<Reminder> reminders(String username, boolean admin) {
        return list(username, admin).stream().filter(v -> v.status().equals("OPEN"))
            .map(v -> new Reminder(v.id(), v.bookingId(), v.equipmentName(), v.kind(), v.minutesLate(), v.status(),
                v.kind().equals("NO_SHOW") ? "预约时段已结束，尚未签到，请联系管理员处理"
                    : "设备已超过预约结束时间，请及时归还（已超时" + v.minutesLate() + "分钟）"))
            .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void waive(long violationId, String reason) {
        String note = BookingService.text(reason, 500, "免除原因");
        List<Long> bookingIds = jdbc.query("SELECT booking_id FROM violation WHERE id=?", (rs, n) -> rs.getLong(1), violationId);
        if (bookingIds.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "违约记录不存在");
        lock(bookingIds.get(0));
        String state = jdbc.queryForObject("SELECT status FROM violation WHERE id=? FOR UPDATE", String.class, violationId);
        BookingService.require(!"WAIVED".equals(state), "该记录已经免除，不可重复操作");
        jdbc.update("UPDATE violation SET status='WAIVED',note=?,resolved_at=? WHERE id=?", note, BookingService.now(), violationId);
    }
}

/** Production-local reminders run every minute; unit tests never get a background data mutator. */
@Configuration
@Profile("local")
@EnableScheduling
class ComplianceSchedule {
    private final ComplianceService service;
    ComplianceSchedule(ComplianceService service) { this.service = service; }
    @Scheduled(initialDelay = 60000, fixedDelay = 60000)
    public void refresh() { service.sync(); }
}
