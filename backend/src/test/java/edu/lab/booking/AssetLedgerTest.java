package edu.lab.booking;

import java.math.BigDecimal;
import java.time.LocalDateTime;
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

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:asset-ledger;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
    "spring.datasource.username=sa","spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver","spring.sql.init.mode=always"})
@AutoConfigureMockMvc
class AssetLedgerTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired AssetService assets;
    @Autowired MockMvc mvc;
    long device, userId;

    @BeforeEach void setUp() {
        jdbc.update("DELETE FROM equipment_asset");
        // This dedicated test database keeps each fixture on its own asset; unrelated demo data is not deleted.
        String suffix = Long.toString(System.nanoTime());
        jdbc.update("INSERT INTO app_user(username,password_hash,role,enabled) VALUES (?,?,'USER',true)", "asset_student_"+suffix, "unused");
        userId = jdbc.queryForObject("SELECT id FROM app_user WHERE username=?", Long.class, "asset_student_"+suffix);
        jdbc.update("INSERT INTO equipment(code,name,category,location,status) VALUES (?,?,'电子测量','A201','AVAILABLE')", "ASSET-"+suffix, "台账测试设备");
        device = jdbc.queryForObject("SELECT id FROM equipment WHERE code=?",Long.class,"ASSET-"+suffix);
    }

    private long booking(String status, LocalDateTime start, LocalDateTime end) {
        jdbc.update("INSERT INTO booking(user_id,equipment_id,start_time,end_time,purpose,status,created_at) VALUES (?,?,?,?,?,?,?)",
            userId,device,start,end,"不得暴露的用途",status,BookingService.now());
        return jdbc.queryForObject("SELECT MAX(id) FROM booking WHERE equipment_id=?",Long.class,device);
    }

    @Test void equipmentWithoutExtraLedgerHasSafeDefaults() {
        var asset=assets.get(device);
        assertEquals("",asset.model());assertNull(asset.assetValue());assertNull(asset.purchasedOn());
        assertEquals("IDLE",asset.borrowingState());assertNull(asset.nextBookingAt());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->assets.get(-1)).getStatusCode().value());
    }

    @Test void ledgerCreateAndReplaceArePersistentAndDoNotChangeEquipment() {
        var day=BookingService.now().toLocalDate().minusDays(10);
        assets.save(device,new AssetService.AssetInput(" MS-20 "," SN-1 ","工厂",day,new BigDecimal("1200.50"),"实验中心","年度检定"));
        var actual=assets.get(device);
        assertEquals("MS-20",actual.model());assertEquals("SN-1",actual.serialNumber());
        assertEquals(0,new BigDecimal("1200.50").compareTo(actual.assetValue()));assertEquals(day,actual.purchasedOn());
        assets.save(device,new AssetService.AssetInput("MS-21",null,null,null,null,null,null));
        assertEquals("MS-21",assets.get(device).model());assertEquals("",assets.get(device).serialNumber());
        assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM equipment_asset WHERE equipment_id=?",Integer.class,device));
        assertEquals("AVAILABLE",jdbc.queryForObject("SELECT status FROM equipment WHERE id=?",String.class,device));
    }

    @Test void validationRejectsInvalidValuesAndMissingEquipment() {
        for(String money:new String[]{"-1","1.001","10000000000"}) {
            assertEquals(400,assertThrows(ResponseStatusException.class,()->assets.save(device,
                new AssetService.AssetInput("","","",null,new BigDecimal(money),"",""))).getStatusCode().value());
        }
        assertEquals(400,assertThrows(ResponseStatusException.class,()->assets.save(device,
            new AssetService.AssetInput("x".repeat(101),"","",null,null,"",""))).getStatusCode().value());
        assertEquals(400,assertThrows(ResponseStatusException.class,()->assets.save(device,
            new AssetService.AssetInput("","","",BookingService.now().toLocalDate().plusDays(1),null,"",""))).getStatusCode().value());
        assertEquals(404,assertThrows(ResponseStatusException.class,()->assets.save(-1,
            new AssetService.AssetInput("","","",null,null,"",""))).getStatusCode().value());
    }

    @Test void currentApprovedAndFutureReservationsHaveSeparateMeanings() {
        var now=BookingService.now();
        booking("PENDING",now.minusMinutes(1),now.plusMinutes(15));
        assertEquals("IDLE",assets.get(device).borrowingState());
        long current=booking("APPROVED",now.minusMinutes(1),now.plusMinutes(15));
        var future=now.plusDays(1).withNano(0);booking("APPROVED",future,future.plusHours(1));
        assertEquals("RESERVED",assets.get(device).borrowingState());assertEquals(future,assets.get(device).nextBookingAt());
        jdbc.update("UPDATE booking SET status='CANCELLED' WHERE id=?",current);
        assertEquals("IDLE",assets.get(device).borrowingState());
    }

    @Test void overdueLoanStaysBorrowedAndDeviceStopStateTakesPriority() {
        var now=BookingService.now();booking("IN_USE",now.minusHours(2),now.minusHours(1));
        assertEquals("IN_USE",assets.get(device).borrowingState());
        jdbc.update("UPDATE equipment SET status='MAINTENANCE' WHERE id=?",device);
        assertEquals("MAINTENANCE",assets.get(device).borrowingState());
        jdbc.update("UPDATE equipment SET status='DISABLED' WHERE id=?",device);
        assertEquals("DISABLED",assets.get(device).borrowingState());
    }

    @Test void accessRequiresLoginAndLedgerDoesNotExposeBookingIdentity() throws Exception {
        booking("IN_USE",BookingService.now().minusHours(1),BookingService.now().plusHours(1));
        String student=jdbc.queryForObject("SELECT username FROM app_user WHERE id=?",String.class,userId);
        mvc.perform(get("/api/assets")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/assets/"+device).with(user(student)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.borrowingState").value("IN_USE"))
            .andExpect(jsonPath("$.username").doesNotExist()).andExpect(jsonPath("$.purpose").doesNotExist());
        mvc.perform(put("/api/admin/assets/"+device).with(user(student)).with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/assets/-1").with(user(student))).andExpect(status().isNotFound());
    }
}
