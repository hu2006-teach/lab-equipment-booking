package edu.lab.booking;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class ReportingController {
    private final ReportingService reports;
    private final ComplianceService compliance;
    public ReportingController(ReportingService reports, ComplianceService compliance) {
        this.reports = reports; this.compliance = compliance;
    }

    private boolean admin(Authentication auth) { return has(auth, "ROLE_ADMIN"); }
    private boolean aggregates(Authentication auth) { return admin(auth) || has(auth, "ROLE_TEACHER"); }
    private boolean has(Authentication auth, String authority) { return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals(authority)); }

    @GetMapping("/reports")
    public ReportingService.Report report(@RequestParam(required = false) LocalDate from,
                                          @RequestParam(required = false) LocalDate to, Authentication auth) {
        return reports.report(from, to, auth.getName(), aggregates(auth));
    }

    @GetMapping(value = "/reports/export.csv", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<byte[]> export(@RequestParam(required = false) LocalDate from,
                                         @RequestParam(required = false) LocalDate to, Authentication auth) {
        var report = reports.report(from, to, auth.getName(), aggregates(auth));
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"equipment-report-" + report.from() + "-" + report.to() + ".csv\"")
            .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
            .body(reports.csv(report).getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/reminders")
    public List<ComplianceService.Reminder> reminders(Authentication auth) {
        return compliance.reminders(auth.getName(), admin(auth));
    }

    @GetMapping("/violations")
    public List<ComplianceService.Violation> violations(Authentication auth) {
        return compliance.list(auth.getName(), admin(auth));
    }

    public record Waiver(String note) {}
    @PutMapping("/admin/violations/{id}/waive")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void waive(@PathVariable long id, @RequestBody Waiver input) { compliance.waive(id, input.note()); }
}
