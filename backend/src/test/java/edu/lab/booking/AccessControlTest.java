package edu.lab.booking;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:lab;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=",
    "spring.datasource.driver-class-name=org.h2.Driver", "spring.sql.init.mode=always"
})
@AutoConfigureMockMvc
class AccessControlTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder encoder;

    @Test void anonymousCannotReadEquipment() throws Exception {
        mvc.perform(get("/api/equipment")).andExpect(status().isUnauthorized());
    }

    @Test void ordinaryUserCannotAccessAdmin() throws Exception {
        mvc.perform(get("/api/admin/summary").with(user("student").roles("USER")))
            .andExpect(status().isForbidden());
        mvc.perform(get("/api/equipment").with(user("student").roles("USER")))
            .andExpect(status().isOk());
    }

    @Test void loginRequiresCsrfAndCreatesSession() throws Exception {
        jdbc.update("INSERT INTO app_user(username,password_hash,role,enabled) VALUES (?,?,?,?)",
            "test-login", encoder.encode("Test-only-password-2026"), "USER", true);
        mvc.perform(post("/api/auth/login").param("username", "test-login")
            .param("password", "Test-only-password-2026")).andExpect(status().isForbidden());
        var result = mvc.perform(post("/api/auth/login").with(csrf())
            .param("username", "test-login").param("password", "Test-only-password-2026"))
            .andExpect(status().isNoContent()).andReturn();
        var session = (MockHttpSession) result.getRequest().getSession(false);
        mvc.perform(get("/api/auth/me").session(session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.username").value("test-login"));
        mvc.perform(post("/api/auth/logout").session(session).with(csrf()))
            .andExpect(status().isNoContent());
    }

    @Test void invalidPasswordDoesNotAuthenticate() throws Exception {
        mvc.perform(post("/api/auth/login").with(csrf()).param("username", "missing")
            .param("password", "wrong")).andExpect(status().isUnauthorized());
    }
}
