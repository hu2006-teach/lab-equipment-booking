package edu.lab.booking;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:registration;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver","spring.sql.init.mode=always"})
@AutoConfigureMockMvc
class RegistrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;
    String payload(String username,String password,String confirm){
        return "{\"username\":\""+username+"\",\"password\":\""+password+"\",\"confirmPassword\":\""+confirm+"\",\"role\":\"ADMIN\"}";
    }
    @Test void registersNormalUserWithHashedPasswordAndCanLogin() throws Exception {
        mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json")
            .content(payload("New_Student","Test-password-123","Test-password-123")))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.username").value("new_student"));
        var hash=jdbc.queryForObject("SELECT password_hash FROM app_user WHERE username='new_student'",String.class);
        assertNotEquals("Test-password-123",hash);assertTrue(encoder.matches("Test-password-123",hash));
        assertEquals("USER",jdbc.queryForObject("SELECT role FROM app_user WHERE username='new_student'",String.class));
        mvc.perform(post("/api/auth/login").with(csrf()).param("username","new_student").param("password","Test-password-123"))
            .andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json")
            .content(payload("NEW_STUDENT","Another-password","Another-password"))).andExpect(status().isConflict());
    }
    @Test void validatesPasswordsUsernamesAndMissingFields() throws Exception {
        for(String body:new String[]{payload("123bad","password123","password123"),payload("validname","short","short"),
            payload("validname","password123","different"),payload("validname","密".repeat(25),"密".repeat(25)),"{}"})
            mvc.perform(post("/api/auth/register").with(csrf()).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM app_user WHERE username='validname'",Integer.class));
    }
    @Test void registrationStillRequiresCsrf() throws Exception {
        mvc.perform(post("/api/auth/register").contentType("application/json")
            .content(payload("csrfuser","password123","password123"))).andExpect(status().isForbidden());
    }
}
