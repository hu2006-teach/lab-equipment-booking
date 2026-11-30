package edu.lab.booking;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.hasItem;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:account-settings;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
    "spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver","spring.sql.init.mode=always"})
@AutoConfigureMockMvc
class AccountSettingsTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired AccountService accounts;
    @Autowired RoleService roles;
    @Autowired BookingService bookings;
    @Autowired ApprovalService approvals;
    @Autowired MaintenanceService maintenance;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    private static final String ORIGINAL="Account-test-password-2026";
    private static final String UPDATED="Changed-test-password-2026";
    long teacherId,studentId,deviceId;

    @BeforeEach void setup() {
        jdbc.update("DELETE FROM maintenance_ticket");jdbc.update("DELETE FROM booking");
        jdbc.update("DELETE FROM equipment");jdbc.update("DELETE FROM app_user");
        jdbc.update("DELETE FROM app_setting WHERE setting_key='demo.accounts.initialized'");
        String hash=encoder.encode(ORIGINAL);
        for(String name:new String[]{"admin","teacher","alice"})
            jdbc.update("INSERT INTO app_user(username,password_hash,role,enabled) VALUES (?,?,?,true)",name,hash,name.equals("admin")?"ADMIN":"USER");
        teacherId=id("teacher");studentId=id("alice");
        jdbc.update("INSERT INTO user_profile(user_id,role) VALUES (?,'TEACHER')",teacherId);
        bookings.saveEquipment(null,new BookingService.EquipmentInput("ACCOUNT-1","账号测试设备","测试","A101","AVAILABLE"));
        deviceId=jdbc.queryForObject("SELECT id FROM equipment WHERE code='ACCOUNT-1'",Long.class);
    }
    long id(String username){return jdbc.queryForObject("SELECT id FROM app_user WHERE username=?",Long.class,username);}
    Authentication identity(String username) {
        var principal=User.withUsername(username).password("unused").roles(username.equals("admin")?"ADMIN":"USER").build();
        return UsernamePasswordAuthenticationToken.authenticated(principal,null,principal.getAuthorities());
    }
    MockHttpSession login(String name,String password) throws Exception {
        return (MockHttpSession)mvc.perform(post("/api/auth/login").with(csrf()).param("username",name).param("password",password))
            .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
    }
    String body(String name,String current,String next,String confirm) throws Exception {
        return mapper.writeValueAsString(Map.of("username",name,"currentPassword",current,"newPassword",next,"confirmPassword",confirm));
    }

    @Test void administratorCanRenameAndChangePasswordWhilePreservingIdentityAndRole() throws Exception {
        long originalId=id("admin");var session=login("admin",ORIGINAL);
        mvc.perform(get("/api/account").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(originalId))
            .andExpect(jsonPath("$.role").value("ADMIN")).andExpect(jsonPath("$.password").doesNotExist());
        mvc.perform(put("/api/account").session(session).with(csrf()).contentType("application/json")
            .content(body(" Laboratory_Admin ",ORIGINAL,UPDATED,UPDATED)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.username").value("laboratory_admin"));
        assertTrue(session.isInvalid());assertEquals(originalId,id("laboratory_admin"));assertEquals("ADMIN",roles.effectiveRole("laboratory_admin"));
        String stored=jdbc.queryForObject("SELECT password_hash FROM app_user WHERE id=?",String.class,originalId);
        assertNotEquals(UPDATED,stored);assertTrue(encoder.matches(UPDATED,stored));
        mvc.perform(post("/api/auth/login").with(csrf()).param("username","admin").param("password",ORIGINAL)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/login").with(csrf()).param("username","laboratory_admin").param("password",ORIGINAL)).andExpect(status().isUnauthorized());
        var next=login("laboratory_admin",UPDATED);
        mvc.perform(get("/api/admin/users").session(next)).andExpect(status().isOk());
    }

    @Test void teacherRenamePreservesApprovalOwnershipAndStringSnapshotAttribution() throws Exception {
        bookings.create("alice",deviceId,BookingService.now().plusDays(1),BookingService.now().plusDays(1).plusHours(1),"保留教师审核",teacherId);
        long bookingId=bookings.list("alice",false).get(0).id();
        maintenance.report(deviceId,"teacher","改名前报修");
        accounts.change(identity("teacher"),new AccountService.Change("instructor",ORIGINAL,null,null));
        assertEquals(teacherId,id("instructor"));assertEquals("TEACHER",roles.effectiveRole("instructor"));
        assertEquals(1,approvals.teacherList("instructor",false).size());
        approvals.teacherReview(bookingId,true,"批准","instructor",false);bookings.review(bookingId,true,"管理员确认","admin");
        assertEquals("APPROVED",bookings.list("alice",false).get(0).status());
        assertEquals(1,maintenance.list("instructor",false).size());
        assertEquals("teacher",jdbc.queryForObject("SELECT reporter FROM maintenance_ticket",String.class));
    }

    @Test void incorrectCurrentPasswordDuplicateNameAndInvalidPasswordRollBack() throws Exception {
        long userId=id("admin");
        for(AccountService.Change input:new AccountService.Change[]{
            new AccountService.Change("renamed_admin","wrong",UPDATED,UPDATED),
            new AccountService.Change("teacher",ORIGINAL,UPDATED,UPDATED),
            new AccountService.Change("bad-name",ORIGINAL,UPDATED,UPDATED),
            new AccountService.Change("renamed_admin",ORIGINAL,"short","short"),
            new AccountService.Change("renamed_admin",ORIGINAL,"密".repeat(25),"密".repeat(25)),
            new AccountService.Change("renamed_admin",ORIGINAL,UPDATED,"different"),
            new AccountService.Change("admin",ORIGINAL,ORIGINAL,ORIGINAL),
            new AccountService.Change(null,ORIGINAL,null,null)}) {
            assertThrows(ResponseStatusException.class,()->accounts.change(identity("admin"),input));
            assertEquals(userId,id("admin"));assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM account_security WHERE user_id=?",Long.class,userId));
            assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM account_alias WHERE username='renamed_admin'",Long.class));
        }
        assertTrue(encoder.matches(ORIGINAL,jdbc.queryForObject("SELECT password_hash FROM app_user WHERE id=?",String.class,userId)));
    }

    @Test void changingTeacherPasswordRevokesEveryExistingRealSession() throws Exception {
        var changing=login("teacher",ORIGINAL);
        var other=login("teacher",ORIGINAL);
        mvc.perform(put("/api/account").session(changing).with(csrf()).contentType("application/json")
            .content(body("teacher",ORIGINAL,UPDATED,UPDATED))).andExpect(status().isOk());
        assertTrue(changing.isInvalid());
        mvc.perform(get("/api/auth/me").session(other)).andExpect(status().isUnauthorized());
        assertTrue(other.isInvalid());
        mvc.perform(post("/api/auth/login").with(csrf()).param("username","teacher").param("password",ORIGINAL)).andExpect(status().isUnauthorized());
        var fresh=login("teacher",UPDATED);
        mvc.perform(get("/api/auth/me").session(fresh)).andExpect(jsonPath("$.roles",hasItem("ROLE_TEACHER")));
    }

    @Test void formerNamesCannotBeTakenAndOldSessionsNeverBecomeAnotherUser() throws Exception {
        var changing=login("teacher",ORIGINAL);
        var old=login("teacher",ORIGINAL);
        mvc.perform(put("/api/account").session(changing).with(csrf()).contentType("application/json")
            .content(body("new_teacher",ORIGINAL,"",""))).andExpect(status().isOk());
        mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(Map.of("username","teacher","password",UPDATED,"confirmPassword",UPDATED))))
            .andExpect(status().isConflict());
        assertThrows(ResponseStatusException.class,()->accounts.change(identity("alice"),new AccountService.Change("teacher",ORIGINAL,null,null)));
        // Defense in depth: even if an out-of-band SQL writer reuses an old name, an old session
        // is tied to the original id/version rather than resolving to the replacement account.
        jdbc.update("INSERT INTO app_user(username,password_hash,role,enabled) VALUES ('teacher',?,'USER',true)",encoder.encode(UPDATED));
        mvc.perform(get("/api/auth/me").session(old)).andExpect(status().isUnauthorized());
        var replacement=login("teacher",UPDATED);
        mvc.perform(get("/api/auth/me").session(replacement)).andExpect(jsonPath("$.roles",hasItem("ROLE_STUDENT")));
    }

    @Test void sameOwnerMayReturnToAnOldNameAndStudentHistoryRemainsOwned() {
        bookings.create("alice",deviceId,BookingService.now().plusDays(1),BookingService.now().plusDays(1).plusHours(1),"原预约");
        long original=studentId;
        accounts.change(identity("alice"),new AccountService.Change("student_new",ORIGINAL,null,null));
        assertEquals(original,id("student_new"));assertEquals(1,bookings.list("student_new",false).size());
        accounts.change(identity("student_new"),new AccountService.Change("alice",ORIGINAL,null,null));
        assertEquals(original,id("alice"));assertEquals(1,bookings.list("alice",false).size());
        assertEquals(2L,jdbc.queryForObject("SELECT credential_version FROM account_security WHERE user_id=?",Long.class,original));
    }

    @Test void selfServiceCannotChangeAnotherAccountAndRequiresAuthenticationAndCsrf() throws Exception {
        mvc.perform(get("/api/account")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/account").with(csrf()).contentType("application/json").content("{}"))
            .andExpect(status().isUnauthorized());
        var alice=login("alice",ORIGINAL);
        mvc.perform(put("/api/account").session(alice).contentType("application/json").content(body("another_alice",ORIGINAL,"","")))
            .andExpect(status().isForbidden());
        mvc.perform(put("/api/account").session(alice).with(csrf()).contentType("application/json")
            .content(mapper.writeValueAsString(Map.of("id",id("admin"),"username","another_alice","currentPassword",ORIGINAL))))
            .andExpect(status().isOk());
        assertEquals(studentId,id("another_alice"));assertEquals("ADMIN",roles.effectiveRole("admin"));
    }

    @Test void concurrentUpdatesFromSameCredentialVersionHaveOneWinner() throws Exception {
        var current=jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username='teacher'",String.class);
        var principal=new SecurityConfiguration.DatabaseUser(teacherId,0,"teacher",current,true,"TEACHER");
        Authentication authenticated=UsernamePasswordAuthenticationToken.authenticated(principal,null,principal.getAuthorities());
        var gate=new CountDownLatch(1);var pool=Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->changeAfterGate(authenticated,"teacher_one",gate));
            var b=pool.submit(()->changeAfterGate(authenticated,"teacher_two",gate));
            gate.countDown();assertEquals(1,a.get(15,TimeUnit.SECONDS)+b.get(15,TimeUnit.SECONDS));
            assertEquals(1L,jdbc.queryForObject("SELECT credential_version FROM account_security WHERE user_id=?",Long.class,teacherId));
        }finally{pool.shutdownNow();}
    }
    int changeAfterGate(Authentication auth,String name,CountDownLatch gate) throws Exception {
        gate.await();try{accounts.change(auth,new AccountService.Change(name,ORIGINAL,null,null));return 1;}
        catch(ResponseStatusException error){assertEquals(401,error.getStatusCode().value());return 0;}
    }

    @Test void demoAccountsAreInitializedOnceAndNeverRecreatedAfterRename() {
        var seed=new DemoData(jdbc,encoder,ORIGINAL);seed.run(new DefaultApplicationArguments());
        assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM app_setting WHERE setting_key='demo.accounts.initialized'",Long.class));
        accounts.change(identity("admin"),new AccountService.Change("custom_admin",ORIGINAL,UPDATED,UPDATED));
        accounts.change(identity("teacher"),new AccountService.Change("custom_teacher",ORIGINAL,null,null));
        long count=jdbc.queryForObject("SELECT COUNT(*) FROM app_user",Long.class);
        new DemoData(jdbc,encoder,"").run(new DefaultApplicationArguments());
        assertEquals(count,jdbc.queryForObject("SELECT COUNT(*) FROM app_user",Long.class));
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE username IN ('admin','teacher')",Long.class));
        assertTrue(encoder.matches(UPDATED,jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username='custom_admin'",String.class)));
    }

    @Test void upgradedDatabaseWithCustomPrivilegedAccountsDoesNotGainDefaultEntryPoints() {
        jdbc.update("UPDATE app_user SET username='existing_admin' WHERE username='admin'");
        jdbc.update("UPDATE app_user SET username='existing_teacher' WHERE username='teacher'");
        new DemoData(jdbc,encoder,ORIGINAL).run(new DefaultApplicationArguments());
        assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE username IN ('admin','teacher')",Long.class));
        assertEquals("ADMIN",roles.effectiveRole("existing_admin"));assertEquals("TEACHER",roles.effectiveRole("existing_teacher"));
    }
}
