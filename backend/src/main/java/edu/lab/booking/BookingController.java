package edu.lab.booking;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class BookingController {
    private final BookingService service;
    public BookingController(BookingService service) { this.service = service; }
    public record BookingInput(Long equipmentId, LocalDateTime startTime, LocalDateTime endTime, String purpose,Long teacherId) {}
    public record ReviewInput(Boolean approve, String note) {}
    @GetMapping("/bookings")
    public List<BookingService.Booking> mine(Authentication auth) { return service.list(auth.getName(), false); }
    @PostMapping("/bookings") @ResponseStatus(HttpStatus.CREATED)
    public void create(@RequestBody BookingInput input, Authentication auth) {
        if (input.equipmentId() == null) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择设备");
        service.create(auth.getName(), input.equipmentId(), input.startTime(), input.endTime(), input.purpose(),input.teacherId());
    }
    @PostMapping("/bookings/{id}/cancel") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cancel(@PathVariable long id, Authentication auth) { service.cancel(id, auth.getName()); }
    @PostMapping("/bookings/{id}/check-in") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void checkIn(@PathVariable long id,Authentication auth){service.checkIn(id,auth.getName());}
    @PostMapping("/bookings/{id}/return") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void returnMine(@PathVariable long id,Authentication auth){service.returnMine(id,auth.getName());}
    @GetMapping("/admin/bookings")
    public List<BookingService.Booking> all(Authentication auth) { return service.list(auth.getName(), true); }
    @PostMapping("/admin/bookings/{id}/review") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void review(@PathVariable long id, @RequestBody ReviewInput input, Authentication auth) {
        if (input.approve() == null) throw new org.springframework.web.server.ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择审批结果");
        service.review(id, input.approve(), input.note(), auth.getName());
    }
    @PostMapping("/admin/bookings/{id}/use") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void use(@PathVariable long id) { service.use(id); }
    @PostMapping("/admin/bookings/{id}/return") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void giveBack(@PathVariable long id) { service.giveBack(id); }
    @PostMapping("/admin/equipment") @ResponseStatus(HttpStatus.CREATED)
    public void add(@RequestBody BookingService.EquipmentInput input) { service.saveEquipment(null, input); }
    @PutMapping("/admin/equipment/{id}") @ResponseStatus(HttpStatus.NO_CONTENT)
    public void edit(@PathVariable long id, @RequestBody BookingService.EquipmentInput input) { service.saveEquipment(id, input); }
}
