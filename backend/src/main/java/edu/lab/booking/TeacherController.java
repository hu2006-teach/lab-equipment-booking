package edu.lab.booking;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/teacher")
public class TeacherController {
    private final ApprovalService approvals;
    public TeacherController(ApprovalService approvals) { this.approvals=approvals; }
    public record ReviewInput(Boolean approve,String note) {}
    private boolean admin(Authentication auth){return auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_ADMIN"));}

    @GetMapping("/bookings")
    public List<ApprovalService.TeacherBooking> list(Authentication auth){return approvals.teacherList(auth.getName(),admin(auth));}

    @PostMapping("/bookings/{id}/review") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void review(@PathVariable long id,@RequestBody ReviewInput input,Authentication auth){
        if(input.approve()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请选择审核结果");
        approvals.teacherReview(id,input.approve(),input.note(),auth.getName(),admin(auth));
    }
}
