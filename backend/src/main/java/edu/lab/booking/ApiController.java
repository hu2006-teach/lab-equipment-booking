package edu.lab.booking;

import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ApiController {
    private final JdbcTemplate jdbc;
    private final MembershipService members;
    public ApiController(JdbcTemplate jdbc, MembershipService members) { this.jdbc = jdbc; this.members=members; }

    @GetMapping("/health")
    public Map<String, String> health() { jdbc.queryForObject("SELECT 1", Integer.class); return Map.of("status", "UP"); }

    @GetMapping("/auth/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    @GetMapping("/auth/me")
    public Map<String, Object> me(Authentication authentication) {
        return Map.of("username", authentication.getName(), "membership", members.status(authentication.getName()), "roles",
            authentication.getAuthorities().stream().map(Object::toString).toList());
    }

    @GetMapping("/equipment")
    public List<Equipment> equipment() {
        return jdbc.query("SELECT id, code, name, category, location, status FROM equipment ORDER BY id",
            (rs, row) -> new Equipment(rs.getLong("id"), rs.getString("code"), rs.getString("name"),
                rs.getString("category"), rs.getString("location"), rs.getString("status")));
    }

    @GetMapping("/admin/summary")
    public Map<String, Object> summary() {
        return Map.of("equipmentCount", jdbc.queryForObject("SELECT COUNT(*) FROM equipment", Long.class));
    }

    public record Equipment(long id, String code, String name, String category, String location, String status) {}
}
