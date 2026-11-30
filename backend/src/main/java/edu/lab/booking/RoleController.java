package edu.lab.booking;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class RoleController {
    private final RoleService roles;
    public RoleController(RoleService roles) { this.roles=roles; }
    public record RoleInput(String role) {}

    @GetMapping("/teachers")
    public List<RoleService.Teacher> teachers() { return roles.assignableTeachers(); }

    @GetMapping("/admin/users")
    public List<RoleService.UserSummary> users() { return roles.listUsers(); }

    @PutMapping("/admin/users/{id}/role") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeRole(@PathVariable long id,@RequestBody RoleInput input,Authentication authentication) {
        roles.changeRole(authentication.getName(),id,input.role());
    }
}
