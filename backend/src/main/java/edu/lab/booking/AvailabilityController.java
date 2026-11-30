package edu.lab.booking;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class AvailabilityController {
    private final JdbcTemplate jdbc;
    public AvailabilityController(JdbcTemplate jdbc){this.jdbc=jdbc;}
    public record Slot(LocalDateTime startTime,LocalDateTime endTime,String status){}
    @GetMapping("/api/equipment/{id}/availability")
    public Map<String,Object> slots(@PathVariable long id,@RequestParam LocalDate date){
        if(date.getYear()<1000||date.getYear()>9998)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"查询日期超出支持范围");
        var states=jdbc.query("SELECT status FROM equipment WHERE id=?",(rs,row)->rs.getString(1),id);
        if(states.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"设备不存在");
        List<Slot> slots=jdbc.query("SELECT start_time,end_time,status FROM booking WHERE equipment_id=? AND status IN ('APPROVED','IN_USE') AND start_time<? AND end_time>? ORDER BY start_time",
            (rs,row)->new Slot(rs.getObject(1,LocalDateTime.class),rs.getObject(2,LocalDateTime.class),rs.getString(3)),id,date.plusDays(1).atStartOfDay(),date.atStartOfDay());
        return Map.of("date",date,"timezone","Asia/Shanghai","equipmentStatus",states.get(0),"slots",slots);
    }
}
