package edu.lab.booking;

import java.time.LocalDateTime;
import java.util.Set;
import java.util.HashSet;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:selfservice;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
    "spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver","spring.sql.init.mode=always"})
@AutoConfigureMockMvc
class SelfServiceBookingTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired BookingService bookings;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    long equipment;

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM violation"); jdbc.update("DELETE FROM booking_approval"); jdbc.update("DELETE FROM maintenance_ticket");
        jdbc.update("DELETE FROM booking"); jdbc.update("DELETE FROM equipment_asset"); jdbc.update("DELETE FROM equipment");
        jdbc.update("DELETE FROM user_profile"); jdbc.update("DELETE FROM app_user");
        jdbc.update("INSERT INTO app_user(username,password_hash,role,enabled) VALUES ('alice','unused','USER',true),('bob','unused','USER',true),('admin','unused','ADMIN',true)");
        bookings.saveEquipment(null,new BookingService.EquipmentInput("SELF-1","签到设备","电子测量","A101","AVAILABLE"));
        equipment=jdbc.queryForObject("SELECT id FROM equipment WHERE code='SELF-1'",Long.class);
    }

    long approved(LocalDateTime start,LocalDateTime end) {
        bookings.create("alice",equipment,start,end,"不应向他人暴露的实验用途");
        long id=jdbc.queryForObject("SELECT MAX(id) FROM booking",Long.class);
        bookings.review(id,true,"设备管理员已确认","admin");
        return id;
    }

    long liveBooking() {
        LocalDateTime start=BookingService.now().plusHours(2).withNano(0);
        long id=approved(start,start.plusHours(1));
        jdbc.update("UPDATE booking SET start_time=?,end_time=? WHERE id=?",BookingService.now().minusMinutes(5),BookingService.now().plusMinutes(55),id);
        return id;
    }

    String state(long id) { return jdbc.queryForObject("SELECT status FROM booking WHERE id=?",String.class,id); }

    @Test void ownerChecksInAndReturnsThroughHttpAndRetainsLateReturnHistory() throws Exception {
        long id=liveBooking();
        mvc.perform(post("/api/bookings/"+id+"/check-in").with(user("alice")).with(csrf())).andExpect(status().isNoContent());
        assertEquals("IN_USE",state(id));
        assertNotNull(jdbc.queryForObject("SELECT used_at FROM booking WHERE id=?",LocalDateTime.class,id));
        mvc.perform(post("/api/bookings/"+id+"/check-in").with(user("alice")).with(csrf())).andExpect(status().isConflict());
        // Move the fixture's booked window behind the actual return time to exercise compliance integration.
        jdbc.update("UPDATE booking SET start_time=?,end_time=?,used_at=? WHERE id=?",BookingService.now().minusHours(2),BookingService.now().minusHours(1),BookingService.now().minusHours(2),id);
        mvc.perform(post("/api/bookings/"+id+"/return").with(user("alice")).with(csrf())).andExpect(status().isNoContent());
        assertEquals("COMPLETED",state(id));
        assertNotNull(jdbc.queryForObject("SELECT returned_at FROM booking WHERE id=?",LocalDateTime.class,id));
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM violation WHERE booking_id=? AND kind='OVERDUE_RETURN' AND status='RESOLVED'",Long.class,id));
        mvc.perform(post("/api/bookings/"+id+"/return").with(user("alice")).with(csrf())).andExpect(status().isConflict());
    }

    @Test void otherMembersCannotCheckInOrReturnAnOwnersBooking() throws Exception {
        long id=liveBooking();
        mvc.perform(post("/api/bookings/"+id+"/check-in").with(user("bob")).with(csrf())).andExpect(status().isForbidden());
        assertEquals("APPROVED",state(id));
        mvc.perform(post("/api/bookings/"+id+"/check-in").with(user("alice"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/bookings/"+id+"/check-in").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/bookings/"+id+"/check-in").with(user("alice")).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(post("/api/bookings/"+id+"/return").with(user("bob")).with(csrf())).andExpect(status().isForbidden());
        assertEquals("IN_USE",state(id));
        mvc.perform(post("/api/bookings/"+id+"/return").with(user("alice")).with(csrf())).andExpect(status().isNoContent());
    }

    @Test void checkInRejectsEarlyExpiredAndMaintenanceStatesWithoutMutatingBooking() throws Exception {
        LocalDateTime start=BookingService.now().plusHours(2).withNano(0);
        long id=approved(start,start.plusHours(1));
        mvc.perform(post("/api/bookings/"+id+"/check-in").with(user("alice")).with(csrf())).andExpect(status().isConflict());
        jdbc.update("UPDATE booking SET start_time=?,end_time=? WHERE id=?",BookingService.now().minusHours(2),BookingService.now().minusHours(1),id);
        mvc.perform(post("/api/bookings/"+id+"/check-in").with(user("alice")).with(csrf())).andExpect(status().isConflict());
        jdbc.update("UPDATE booking SET start_time=?,end_time=? WHERE id=?",BookingService.now().minusMinutes(5),BookingService.now().plusHours(1),id);
        jdbc.update("UPDATE equipment SET status='MAINTENANCE' WHERE id=?",equipment);
        mvc.perform(post("/api/bookings/"+id+"/check-in").with(user("alice")).with(csrf())).andExpect(status().isConflict());
        assertEquals("APPROVED",state(id));
        assertNull(jdbc.queryForObject("SELECT used_at FROM booking WHERE id=?",LocalDateTime.class,id));
    }

    @Test void availabilityExposesOnlyConfirmedIntervalsAndHonorsAdjacentDayBoundaries() throws Exception {
        LocalDateTime day=BookingService.now().toLocalDate().plusDays(2).atStartOfDay();
        approved(day.minusHours(1),day); // Ends at the requested day's left boundary: excluded.
        approved(day,day.plusHours(1));
        approved(day.plusHours(1),day.plusHours(2)); // Adjacent confirmed windows are valid.
        bookings.create("alice",equipment,day.plusHours(3),day.plusHours(4),"私密的待审批用途");
        approved(day.plusDays(1),day.plusDays(1).plusHours(1)); // Starts at right boundary: excluded.
        long completed=approved(day.plusHours(5),day.plusHours(6));
        jdbc.update("UPDATE booking SET status='COMPLETED' WHERE id=?",completed);
        mvc.perform(get("/api/equipment/"+equipment+"/availability").param("date",day.toLocalDate().toString())).andExpect(status().isUnauthorized());
        var result=mvc.perform(get("/api/equipment/"+equipment+"/availability").param("date",day.toLocalDate().toString()).with(user("bob")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.timezone").value("Asia/Shanghai"))
            .andExpect(jsonPath("$.equipmentStatus").value("AVAILABLE")).andExpect(jsonPath("$.slots.length()").value(2)).andReturn();
        var body=json.readTree(result.getResponse().getContentAsString());
        for(var slot:body.get("slots")) {
            Set<String> fields=new HashSet<>();slot.fieldNames().forEachRemaining(fields::add);
            assertEquals(Set.of("startTime","endTime","status"),fields);
            assertEquals("APPROVED",slot.get("status").asText());
        }
        assertFalse(result.getResponse().getContentAsString().contains("alice"));
        assertFalse(result.getResponse().getContentAsString().contains("用途"));
        assertEquals(body.get("slots").get(0).get("endTime").asText(),body.get("slots").get(1).get("startTime").asText());
    }
}
