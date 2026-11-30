package edu.lab.booking;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:reporting;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.datasource.driver-class-name=org.h2.Driver", "spring.sql.init.mode=always"})
@AutoConfigureMockMvc
class ReportingComplianceTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired ComplianceService compliance;
    @Autowired ReportingService reporting;
    @Autowired MockMvc mvc;
    long first, second;

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM violation"); jdbc.update("DELETE FROM booking_approval"); jdbc.update("DELETE FROM maintenance_ticket");
        jdbc.update("DELETE FROM booking"); jdbc.update("DELETE FROM equipment_asset"); jdbc.update("DELETE FROM equipment");
        jdbc.update("DELETE FROM user_profile"); jdbc.update("DELETE FROM app_user");
        jdbc.update("INSERT INTO app_user(username,password_hash,role,enabled) VALUES ('alice','unused','USER',true),('bob','unused','USER',true),('prof','unused','USER',true),('admin','unused','ADMIN',true)");
        jdbc.update("INSERT INTO user_profile(user_id,role) SELECT id,'TEACHER' FROM app_user WHERE username='prof'");
        jdbc.update("INSERT INTO equipment(code,name,category,location,status) VALUES ('R-1','设备甲','电子','A101','AVAILABLE'),('R-2','设备乙','光学','B202','AVAILABLE')");
        first = jdbc.queryForObject("SELECT id FROM equipment WHERE code='R-1'", Long.class);
        second = jdbc.queryForObject("SELECT id FROM equipment WHERE code='R-2'", Long.class);
    }

    long booking(String username, long device, String state, LocalDateTime start, LocalDateTime end, LocalDateTime used, LocalDateTime returned) {
        long uid = jdbc.queryForObject("SELECT id FROM app_user WHERE username=?", Long.class, username);
        jdbc.update("INSERT INTO booking(user_id,equipment_id,start_time,end_time,purpose,status,created_at,used_at,returned_at) VALUES (?,?,?,?,?,?,?,?,?)",
            uid, device, start, end, "报表验证", state, start.minusHours(1), used, returned);
        return jdbc.queryForObject("SELECT MAX(id) FROM booking", Long.class);
    }

    @Test void remindersArePrivateAndScannerIsIdempotentUnderConcurrency() throws Exception {
        LocalDateTime end = BookingService.now().minusHours(1).withNano(0);
        booking("alice", first, "IN_USE", end.minusHours(1), end, end.minusHours(1), null);
        var pool = Executors.newFixedThreadPool(2); var gate = new CountDownLatch(1);
        try {
            Callable<Void> task = () -> { gate.await(); compliance.sync(); return null; };
            var a = pool.submit(task); var b = pool.submit(task); gate.countDown();
            a.get(15, TimeUnit.SECONDS); b.get(15, TimeUnit.SECONDS);
        } finally { pool.shutdownNow(); }
        compliance.sync();
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM violation", Long.class));
        assertEquals(1, compliance.reminders("alice", false).size());
        assertEquals(0, compliance.reminders("bob", false).size());
        assertEquals(1, compliance.reminders("admin", true).size());
        assertEquals("OVERDUE_RETURN", compliance.list("alice", false).get(0).kind());
    }

    @Test void lateReturnRetainsHistoryAndWaiverIsNotUndoneByRescan() {
        LocalDateTime end = BookingService.now().minusHours(1).withNano(0);
        long id = booking("alice", first, "IN_USE", end.minusHours(1), end, end.minusHours(1), null);
        compliance.sync();
        LocalDateTime returned = end.plusMinutes(47);
        jdbc.update("UPDATE booking SET status='COMPLETED',returned_at=? WHERE id=?", returned, id);
        compliance.recordReturn(id, returned);
        var event = compliance.list("alice", false).get(0);
        assertEquals("RESOLVED", event.status()); assertEquals(47, event.minutesLate()); assertEquals(returned, event.resolvedAt());
        assertEquals(0, compliance.reminders("alice", false).size());
        assertThrows(ResponseStatusException.class, () -> compliance.waive(event.id(), " "));
        compliance.waive(event.id(), "实验室安排调整，免除本次违约"); compliance.sync();
        assertEquals("WAIVED", compliance.list("alice", false).get(0).status());
        assertThrows(ResponseStatusException.class, () -> compliance.waive(event.id(), "重复免除"));
    }

    @Test void noShowDoesNotInventViolationsForCancelledOrRejectedBookings() {
        LocalDateTime end = BookingService.now().minusMinutes(30);
        booking("alice", first, "APPROVED", end.minusHours(1), end, null, null);
        booking("bob", second, "CANCELLED", end.minusHours(1), end, null, null);
        booking("bob", second, "REJECTED", end.minusHours(1), end, null, null);
        compliance.sync();
        assertEquals(1L, jdbc.queryForObject("SELECT COUNT(*) FROM violation", Long.class));
        assertEquals("NO_SHOW", compliance.list("alice", false).get(0).kind());
        assertEquals(0, compliance.list("bob", false).size());
        // The reminder records a breach; it does not rewrite historical approval decisions.
        assertEquals("APPROVED", jdbc.queryForObject("SELECT status FROM booking WHERE user_id=(SELECT id FROM app_user WHERE username='alice')", String.class));
    }

    @Test void utilizationUsesActualDurationAndElapsedCalendarCapacity() {
        LocalDate day = BookingService.now().toLocalDate().minusDays(2);
        booking("alice", first, "COMPLETED", day.atTime(9,0), day.atTime(11,0), day.atTime(9,0), day.atTime(12,0));
        booking("bob", second, "PENDING", day.atTime(14,0), day.atTime(15,0), null, null);
        var all = reporting.report(day, day, "admin", true);
        assertEquals(2, all.bookingCount()); assertEquals(3, all.actualUsageHours()); assertEquals(2, all.reservedHours());
        assertEquals(24, all.observationHours()); assertEquals(48, all.capacityHours()); assertEquals(6.25, all.utilizationPercent());
        assertEquals(12.5, all.equipment().get(0).utilizationPercent()); assertEquals(0, all.equipment().get(1).actualUsageHours());
        var own = reporting.report(day, day, "bob", false);
        assertEquals("SELF", own.scope()); assertEquals(1, own.bookingCount()); assertEquals(0, own.actualUsageHours());
        assertFalse(own.utilizationDefinition().isBlank());
    }

    @Test void windowClippingIncludesCrossBoundaryUseButCountsBookingsByStartDate() {
        LocalDate day = BookingService.now().toLocalDate().minusDays(2);
        booking("alice", first, "COMPLETED", day.minusDays(1).atTime(20,0), day.plusDays(1).atTime(2,0),
            day.minusDays(1).atTime(21,0), day.plusDays(1).atTime(1,0));
        var report = reporting.report(day, day, "alice", false);
        assertEquals(24, report.actualUsageHours()); assertEquals(24, report.reservedHours()); assertEquals(0, report.bookingCount());
        assertEquals(50, report.utilizationPercent());
        LocalDate tomorrow = BookingService.now().toLocalDate().plusDays(1);
        var future = reporting.report(tomorrow, tomorrow.plusDays(1), "admin", true);
        assertEquals(0, future.capacityHours()); assertEquals(0, future.utilizationPercent()); assertEquals(0, future.actualUsageHours());
    }

    @Test void datesAreBoundedAndCsvNeutralizesUntrustedCells() {
        LocalDate day = LocalDate.of(2025,1,1);
        assertThrows(ResponseStatusException.class, () -> reporting.report(day, day.minusDays(1), "admin", true));
        assertThrows(ResponseStatusException.class, () -> reporting.report(day, day.plusDays(366), "admin", true));
        assertDoesNotThrow(() -> reporting.report(day, day.plusDays(365), "admin", true));
        jdbc.update("UPDATE equipment SET code='+EVAL',name='=SUM(1,2)',category='@category',location=? WHERE id=?", "\t=cmd", first);
        String csv = reporting.csv(reporting.report(day, day, "admin", true));
        assertTrue(csv.startsWith("\uFEFF")); assertTrue(csv.contains("\"'+EVAL\"")); assertTrue(csv.contains("\"'=SUM(1,2)\""));
        assertTrue(csv.contains("\"'@category\"")); assertTrue(csv.contains("\"'\t=cmd\""));
    }

    @Test void reportingAndComplianceEndpointsRespectDifferentRoleScopes() throws Exception {
        LocalDate day = BookingService.now().toLocalDate().minusDays(2);
        long id = booking("alice", first, "IN_USE", day.atTime(9,0), day.atTime(10,0), day.atTime(9,0), null);
        mvc.perform(get("/api/reports")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/reports").param("from",day.toString()).param("to",day.toString()).with(user("prof").roles("TEACHER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.scope").value("ALL")).andExpect(jsonPath("$.bookingCount").value(1));
        mvc.perform(get("/api/reports").param("from",day.toString()).param("to",day.toString()).with(user("bob").roles("USER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.scope").value("SELF")).andExpect(jsonPath("$.bookingCount").value(0));
        mvc.perform(get("/api/violations").with(user("prof").roles("TEACHER"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/violations").with(user("alice").roles("USER"))).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        long event = jdbc.queryForObject("SELECT id FROM violation WHERE booking_id=?", Long.class, id);
        mvc.perform(put("/api/admin/violations/"+event+"/waive").with(user("alice")).with(csrf()).contentType("application/json").content("{\"note\":\"test\"}"))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/reports/export.csv").with(user("prof").roles("TEACHER")))
            .andExpect(status().isOk()).andExpect(header().string("Content-Type","text/csv;charset=UTF-8"));
    }
}
