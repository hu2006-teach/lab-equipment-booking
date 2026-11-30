package edu.lab.booking;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class OperationsController {
    private final MaintenanceService maintenance;
    private final JdbcTemplate jdbc;
    public OperationsController(MaintenanceService maintenance,JdbcTemplate jdbc){this.maintenance=maintenance;this.jdbc=jdbc;}
    private boolean admin(Authentication auth){return auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_ADMIN"));}
    public record Report(Long equipmentId,String description){}
    public record Handling(String note,boolean restore){}
    @GetMapping("/maintenance")
    public List<Map<String,Object>> list(Authentication auth){return maintenance.list(auth.getName(),admin(auth));}
    @PostMapping("/maintenance") @ResponseStatus(HttpStatus.CREATED)
    public void report(@RequestBody Report input,Authentication auth){
        if(input.equipmentId()==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"请选择设备");
        maintenance.report(input.equipmentId(),auth.getName(),input.description());
    }
    @PostMapping("/admin/maintenance/{id}/{action}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void handle(@PathVariable long id,@PathVariable String action,@RequestBody Handling input,Authentication auth){maintenance.handle(id,action,input.note(),input.restore(),auth.getName());}
    @GetMapping("/workbench")
    public Map<String,Object> workbench(Authentication auth){
        boolean all=admin(auth);String scope=all?"":" AND u.username=?";
        Object[] owner=all?new Object[]{}:new Object[]{auth.getName()};
        var counts=jdbc.queryForList("SELECT b.status,COUNT(*) AS total FROM booking b JOIN app_user u ON b.user_id=u.id WHERE 1=1"+scope+" GROUP BY b.status",owner);
        List<Object> overdueArgs=new ArrayList<>();overdueArgs.add(BookingService.now());if(!all)overdueArgs.add(auth.getName());
        var overdue=jdbc.queryForList("SELECT b.id,e.name AS equipmentName,u.username,b.end_time AS endTime FROM booking b JOIN app_user u ON b.user_id=u.id JOIN equipment e ON b.equipment_id=e.id WHERE b.status='IN_USE' AND b.end_time<?"+scope+" ORDER BY b.end_time",overdueArgs.toArray());
        var trend=new ArrayList<Map<String,Object>>();
        LocalDate today=LocalDate.now(ZoneId.of("Asia/Shanghai"));
        for(int i=6;i>=0;i--){LocalDate day=today.minusDays(i);List<Object> args=new ArrayList<>(List.of(day.atStartOfDay(),day.plusDays(1).atStartOfDay()));if(!all)args.add(auth.getName());
            Long count=jdbc.queryForObject("SELECT COUNT(*) FROM booking b JOIN app_user u ON b.user_id=u.id WHERE b.created_at>=? AND b.created_at<?"+scope,Long.class,args.toArray());trend.add(Map.of("date",day.toString(),"count",count));}
        String ticketScope=all?"":" WHERE (reporter=? OR reporter IN (SELECT a.username FROM account_alias a JOIN app_user u ON u.id=a.user_id WHERE u.username=?))";
        Object[] ticketOwner=all?new Object[]{}:new Object[]{auth.getName(),auth.getName()};
        var ticketCounts=jdbc.queryForList("SELECT status,COUNT(*) AS total FROM maintenance_ticket"+ticketScope+" GROUP BY status",ticketOwner);
        var result=new LinkedHashMap<String,Object>();result.put("bookingCounts",counts);result.put("overdue",overdue);result.put("trend",trend);result.put("ticketCounts",ticketCounts);
        result.put("categories",jdbc.queryForList("SELECT category,COUNT(*) AS total FROM equipment GROUP BY category ORDER BY category"));
        result.put("scope",all?"ALL":"SELF");return result;
    }
}
