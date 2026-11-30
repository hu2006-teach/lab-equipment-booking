package edu.lab.booking;

import java.util.concurrent.*;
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

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:workflow;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
    "spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver","spring.sql.init.mode=always"})
@AutoConfigureMockMvc
class BookingWorkflowTest {
    @Autowired BookingService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    long device;
    @BeforeEach void setup() {
        jdbc.update("DELETE FROM booking");jdbc.update("DELETE FROM equipment");jdbc.update("DELETE FROM app_user");
        jdbc.update("INSERT INTO app_user(username,password_hash,role,enabled) VALUES ('alice','unused','USER',true),('bob','unused','USER',true)");
        service.saveEquipment(null,new BookingService.EquipmentInput("T-1","测试设备","测量","A101","AVAILABLE"));
        device=jdbc.queryForObject("SELECT id FROM equipment WHERE code='T-1'",Long.class);
    }
    long create(String user,int start,int end) {
        var time=BookingService.now().plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0);
        service.create(user,device,time.plusHours(start),time.plusHours(end),"实验教学");
        return service.list(user,false).get(0).id();
    }
    String state(long id){return jdbc.queryForObject("SELECT status FROM booking WHERE id=?",String.class,id);}
    @Test void approvalDetectsOverlapButAllowsAdjacentSlots(){
        long a=create("alice",0,1),b=create("bob",0,1),c=create("bob",1,2);
        service.review(a,true,"","admin");
        assertThrows(ResponseStatusException.class,()->service.review(b,true,"","admin"));
        service.review(c,true,"","admin");
        assertEquals("PENDING",state(b));assertEquals("APPROVED",state(c));
    }
    @Test void concurrentApprovalsHaveExactlyOneWinner() throws Exception {
        long a=create("alice",0,2),b=create("bob",1,3);
        var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{
            var first=pool.submit(()->approveAfterGate(a,gate));var second=pool.submit(()->approveAfterGate(b,gate));gate.countDown();
            assertEquals(1,first.get(15,TimeUnit.SECONDS)+second.get(15,TimeUnit.SECONDS));
        }finally{pool.shutdownNow();}
    }
    int approveAfterGate(long id,CountDownLatch gate) throws Exception {
        gate.await();try{service.review(id,true,"","admin");return 1;}catch(ResponseStatusException e){assertEquals(409,e.getStatusCode().value());return 0;}
    }
    @Test void cancellationChecksOwnershipAndReleasesSlot(){
        long a=create("alice",0,1),b=create("bob",0,1);
        service.review(a,true,"","admin");
        assertThrows(ResponseStatusException.class,()->service.cancel(a,"bob"));
        service.cancel(a,"alice");service.review(b,true,"","admin");
        assertEquals("CANCELLED",state(a));assertEquals(1,service.list("alice",false).size());
    }
    @Test void fullLifecycleAndDuplicateReturn(){
        long id=create("alice",0,1);service.review(id,true,"同意","admin");
        assertThrows(ResponseStatusException.class,()->service.use(id));
        jdbc.update("UPDATE booking SET start_time=?,end_time=? WHERE id=?",BookingService.now().minusMinutes(1),BookingService.now().plusMinutes(30),id);
        service.use(id);assertEquals("IN_USE",state(id));
        assertThrows(ResponseStatusException.class,()->service.cancel(id,"alice"));
        service.giveBack(id);assertEquals("COMPLETED",state(id));
        assertNotNull(service.list("alice",false).get(0).returnedAt());
        assertThrows(ResponseStatusException.class,()->service.giveBack(id));
    }
    @Test void overdueDeviceBlocksNextPickup(){
        long old=create("alice",0,1),next=create("bob",1,2);
        service.review(old,true,"","admin");service.review(next,true,"","admin");
        jdbc.update("UPDATE booking SET status='IN_USE',start_time=?,end_time=? WHERE id=?",BookingService.now().minusHours(2),BookingService.now().minusHours(1),old);
        jdbc.update("UPDATE booking SET start_time=?,end_time=? WHERE id=?",BookingService.now().minusMinutes(1),BookingService.now().plusMinutes(30),next);
        assertThrows(ResponseStatusException.class,()->service.use(next));
        service.giveBack(old);service.use(next);assertEquals("IN_USE",state(next));
    }
    @Test void rejectsInvalidInputsAndMaintenance(){
        assertThrows(ResponseStatusException.class,()->service.create("alice",device,BookingService.now().minusHours(1),BookingService.now(),"实验"));
        assertThrows(ResponseStatusException.class,()->service.create("alice",device,BookingService.now().plusDays(1),BookingService.now().plusDays(2)," "));
        service.saveEquipment(device,new BookingService.EquipmentInput("T-1","测试设备","测量","A101","MAINTENANCE"));
        assertThrows(ResponseStatusException.class,()->create("alice",0,1));
    }
    @Test void rejectionRequiresReasonAndCannotBeReviewedTwice(){
        long id=create("alice",0,1);
        assertThrows(ResponseStatusException.class,()->service.review(id,false," ","admin"));
        service.review(id,false,"设备安排调整","admin");
        assertThrows(ResponseStatusException.class,()->service.review(id,true,"","admin"));
        assertEquals("REJECTED",state(id));
    }
    @Test void apiEnforcesRoleOwnershipAndPayloadValidation() throws Exception {
        long id=create("alice",0,1);
        mvc.perform(post("/api/admin/bookings/"+id+"/review").with(user("alice")).with(csrf())
            .contentType("application/json").content("{\"approve\":true}" )).andExpect(status().isForbidden());
        mvc.perform(post("/api/bookings/"+id+"/cancel").with(user("bob")).with(csrf())).andExpect(status().isForbidden());
        mvc.perform(post("/api/bookings").with(user("alice")).with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/bookings").with(user("bob"))).andExpect(jsonPath("$.length()").value(0));
    }
}
