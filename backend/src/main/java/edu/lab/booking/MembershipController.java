package edu.lab.booking;

import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class MembershipController {
    private final MembershipService members;
    MembershipController(MembershipService members) { this.members=members; }
    public record Decision(String action,String note) {}
    public record Recovery(String code,String password) {}

    @PostMapping("/admin/users/{id}/membership")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decide(@PathVariable long id,@RequestBody Decision input,Authentication auth) {
        members.decide(auth.getName(),id,input.action(),input.note());
    }
    @PostMapping("/admin/users/{id}/recovery")
    public Map<String,String> recoveryCode(@PathVariable long id,@RequestBody Decision input,Authentication auth) {
        return Map.of("code",members.issueCode(auth.getName(),id,input.note()));
    }
    @PostMapping("/auth/recover")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void recover(@RequestBody Recovery input) { members.recover(input.code(),input.password()); }
}
