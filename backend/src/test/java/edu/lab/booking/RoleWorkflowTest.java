package edu.lab.booking;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:role-workflow;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
    "spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver","spring.sql.init.mode=always"})
@AutoConfigureMockMvc
class RoleWorkflowTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired BookingService bookings;
    @Autowired ApprovalService approvals;
    @Autowired RoleService roles;
    @Autowired MockMvc mvc;
    @Autowired PasswordEncoder encoder;
    long device,teacherId,otherTeacherId;
    static final String PASSWORD="Workflow-test-password-2026";

    @BeforeEach void setup(){
        jdbc.update("DELETE FROM maintenance_ticket");jdbc.update("DELETE FROM booking");
        jdbc.update("DELETE FROM equipment");jdbc.update("DELETE FROM app_user");
        String hash=encoder.encode(PASSWORD);
        for(String name:new String[]{"admin","admin2","alice","teachera","teacherb"})
            jdbc.update("INSERT INTO app_user(username,password_hash,role,enabled) VALUES (?,?,?,true)",name,hash,name.startsWith("admin")?"ADMIN":"USER");
        teacherId=userId("teachera");otherTeacherId=userId("teacherb");
        jdbc.update("INSERT INTO user_profile(user_id,role) VALUES (?,'TEACHER'),(?,'TEACHER')",teacherId,otherTeacherId);
        bookings.saveEquipment(null,new BookingService.EquipmentInput("ROLE-1","角色验证设备","教学","A101","AVAILABLE"));
        device=jdbc.queryForObject("SELECT id FROM equipment WHERE code='ROLE-1'",Long.class);
    }
    long userId(String name){return jdbc.queryForObject("SELECT id FROM app_user WHERE username=?",Long.class,name);}
    long create(Long teacher){bookings.create("alice",device,BookingService.now().plusDays(1),BookingService.now().plusDays(1).plusHours(1),"课程实验",teacher);return bookings.list("alice",false).get(0).id();}
    String state(long id){return jdbc.queryForObject("SELECT status FROM booking WHERE id=?",String.class,id);}

    @Test void requiresAssignedTeacherThenAdministratorAndScopesQueue() throws Exception {
        long id=create(teacherId);
        assertThrows(ResponseStatusException.class,()->bookings.review(id,true,"","admin"));
        assertThrows(ResponseStatusException.class,()->approvals.teacherReview(id,true,"","teacherb",false));
        assertThrows(ResponseStatusException.class,()->approvals.teacherReview(id,true,"","admin",true));
        mvc.perform(get("/api/teacher/bookings").with(user("alice").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/teacher/bookings").with(user("teachera").roles("TEACHER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].teacherName").value("teachera"));
        mvc.perform(get("/api/teacher/bookings").with(user("teacherb").roles("TEACHER")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        approvals.teacherReview(id,true,"符合课程要求","teachera",false);
        assertEquals("PENDING",state(id));
        assertThrows(ResponseStatusException.class,()->approvals.teacherReview(id,true,"","teachera",false));
        bookings.review(id,true,"设备可用，同意","admin");assertEquals("APPROVED",state(id));
        assertEquals("APPROVED",bookings.list("alice",false).get(0).teacherDecision());
    }

    @Test void teacherRejectionNeedsReasonAndBecomesTerminal(){
        long id=create(teacherId);
        assertThrows(ResponseStatusException.class,()->approvals.teacherReview(id,false," ","teachera",false));
        approvals.teacherReview(id,false,"不符合课程安排","teachera",false);
        assertEquals("REJECTED",state(id));
        assertEquals("teachera",bookings.list("alice",false).get(0).reviewer());
        assertThrows(ResponseStatusException.class,()->bookings.review(id,true,"","admin"));
    }

    @Test void cancelledBookingCannotBeTeacherApproved(){
        long id=create(teacherId);bookings.cancel(id,"alice");
        assertThrows(ResponseStatusException.class,()->approvals.teacherReview(id,true,"","teachera",false));
        assertEquals("CANCELLED",state(id));
    }

    @Test void assignmentValidatesTeachersAndRollsBackFailedBooking(){
        assertThrows(ResponseStatusException.class,()->create(null));
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM booking",Long.class));
        assertThrows(ResponseStatusException.class,()->create(userId("alice")));
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM booking",Long.class));
        jdbc.update("UPDATE app_user SET enabled=false WHERE id=?",otherTeacherId);
        assertThrows(ResponseStatusException.class,()->create(otherTeacherId));
        long id=create(null);
        assertEquals("teachera",bookings.list("alice",false).get(0).teacherName());
        assertEquals("PENDING",state(id));
    }

    @Test void teacherOwnRequestsSkipTeacherStageButCannotSelfReview(){
        bookings.create("teachera",device,BookingService.now().plusDays(1),BookingService.now().plusDays(1).plusHours(1),"教师实验",teacherId);
        var b=bookings.list("teachera",false).get(0);
        assertNull(b.teacherName());
        assertThrows(ResponseStatusException.class,()->bookings.review(b.id(),true,"","teachera"));
        bookings.review(b.id(),true,"","admin");assertEquals("APPROVED",state(b.id()));
    }

    @Test void publicRegistrationCannotGrantTeacherAndOnlyAdminMayConfigureRoles() throws Exception {
        mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json")
            .content("{\"username\":\"registered\",\"password\":\"Test-password-2026\",\"confirmPassword\":\"Test-password-2026\",\"role\":\"TEACHER\"}"))
            .andExpect(status().isCreated());
        assertEquals("STUDENT",roles.effectiveRole("registered"));
        mvc.perform(put("/api/admin/users/"+userId("alice")+"/role").with(user("teachera").roles("TEACHER")).with(csrf())
            .contentType("application/json").content("{\"role\":\"ADMIN\"}")).andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/users/"+userId("alice")+"/role").with(user("admin").roles("ADMIN")).with(csrf())
            .contentType("application/json").content("{\"role\":\"TEACHER\"}")).andExpect(status().isNoContent());
        assertEquals("TEACHER",roles.effectiveRole("alice"));
        mvc.perform(get("/api/admin/users").with(user("admin").roles("ADMIN")))
            .andExpect(jsonPath("$[0].password_hash").doesNotExist()).andExpect(jsonPath("$[0].password").doesNotExist());
        assertThrows(ResponseStatusException.class,()->roles.changeRole("alice",userId("teacherb"),"ADMIN"));
    }

    @Test void roleRevocationAndDisablingAffectExistingRealLoginSession() throws Exception {
        var result=mvc.perform(post("/api/auth/login").with(csrf()).param("username","admin2").param("password",PASSWORD))
            .andExpect(status().isNoContent()).andReturn();
        var session=(MockHttpSession)result.getRequest().getSession(false);
        mvc.perform(get("/api/admin/users").session(session)).andExpect(status().isOk());
        roles.changeRole("admin",userId("admin2"),"STUDENT");
        mvc.perform(get("/api/admin/users").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk())
            .andExpect(jsonPath("$.roles",hasItem("ROLE_STUDENT"))).andExpect(jsonPath("$.roles",not(hasItem("ROLE_ADMIN"))));
        jdbc.update("UPDATE app_user SET enabled=false WHERE username='admin2'");
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
        assertThrows(ResponseStatusException.class,()->roles.changeRole("admin",userId("admin"),"STUDENT"));
    }

    @Test void concurrentDemotionsCannotRemoveEveryAdministrator() throws Exception {
        var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try{
            var first=pool.submit(()->demoteAfterGate("admin",gate));
            var second=pool.submit(()->demoteAfterGate("admin2",gate));
            gate.countDown();
            assertEquals(1,first.get(15,TimeUnit.SECONDS)+second.get(15,TimeUnit.SECONDS));
            assertEquals(1L,roles.listUsers().stream().filter(u->u.enabled()&&u.role().equals("ADMIN")).count());
        }finally{pool.shutdownNow();}
    }
    @Test void teacherWithPendingReviewCannotBeDemoted(){
        long id=create(teacherId);
        assertThrows(ResponseStatusException.class,()->roles.changeRole("admin",teacherId,"STUDENT"));
        assertEquals("TEACHER",roles.effectiveRole("teachera"));
        approvals.teacherReview(id,true,"已完成审核","teachera",false);
        roles.changeRole("admin",teacherId,"STUDENT");
        assertEquals("STUDENT",roles.effectiveRole("teachera"));
        bookings.review(id,true,"已核验教师历史审核","admin");
        assertEquals("APPROVED",state(id));
    }
    int demoteAfterGate(String name,CountDownLatch gate) throws Exception {
        gate.await();
        try{roles.changeRole(name,userId(name),"STUDENT");return 1;}
        catch(ResponseStatusException error){assertEquals(409,error.getStatusCode().value());return 0;}
    }
}
