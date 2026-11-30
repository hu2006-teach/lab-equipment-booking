package edu.lab.booking;

import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:maintenance;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
 "spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver","spring.sql.init.mode=always"})
@AutoConfigureMockMvc
class MaintenanceTest {
 @Autowired JdbcTemplate jdbc;@Autowired MaintenanceService service;@Autowired BookingService booking;@Autowired OperationsController operations;@Autowired MockMvc mvc;
 long device;
 @BeforeEach void setup(){jdbc.update("DELETE FROM maintenance_ticket");jdbc.update("DELETE FROM booking");jdbc.update("DELETE FROM equipment");jdbc.update("DELETE FROM app_user");
  jdbc.update("INSERT INTO app_user(username,password_hash,role,enabled) VALUES ('alice','unused','USER',true),('bob','unused','USER',true)");
  booking.saveEquipment(null,new BookingService.EquipmentInput("M-1","设备","电子","A101","AVAILABLE"));device=jdbc.queryForObject("SELECT id FROM equipment WHERE code='M-1'",Long.class);
 }
 long report(){service.report(device,"alice","显示屏故障");return jdbc.queryForObject("SELECT MAX(id) FROM maintenance_ticket",Long.class);}
 String deviceStatus(){return jdbc.queryForObject("SELECT status FROM equipment WHERE id=?",String.class,device);}
 @Test void repairLifecycleControlsAvailability(){long id=report();service.handle(id,"start","",false,"admin");assertEquals("MAINTENANCE",deviceStatus());
  assertThrows(ResponseStatusException.class,()->booking.create("alice",device,BookingService.now().plusHours(1),BookingService.now().plusHours(2),"实验"));
  assertThrows(ResponseStatusException.class,()->booking.saveEquipment(device,new BookingService.EquipmentInput("M-1","设备","电子","A101","AVAILABLE")));
  assertThrows(ResponseStatusException.class,()->service.handle(id,"resolve"," ",true,"admin"));
  service.handle(id,"resolve","更换显示模块并测试",true,"admin");assertEquals("AVAILABLE",deviceStatus());
  assertEquals("RESOLVED",jdbc.queryForObject("SELECT status FROM maintenance_ticket WHERE id=?",String.class,id));
  assertThrows(ResponseStatusException.class,()->service.handle(id,"resolve","再次完成",true,"admin"));
 }
 @Test void disabledDeviceIsNotSilentlyRestored(){booking.saveEquipment(device,new BookingService.EquipmentInput("M-1","设备","电子","A101","DISABLED"));long id=report();service.handle(id,"start","",false,"admin");
  assertEquals("DISABLED",deviceStatus());assertThrows(ResponseStatusException.class,()->service.handle(id,"resolve","修复",true,"admin"));service.handle(id,"resolve","已修复，保留停用",false,"admin");assertEquals("DISABLED",deviceStatus());}
 @Test void dismissalRequiresReasonAndDoesNotStopDevice(){long id=report();assertThrows(ResponseStatusException.class,()->service.handle(id,"dismiss","",false,"admin"));service.handle(id,"dismiss","非设备故障，指导正确操作",false,"admin");assertEquals("AVAILABLE",deviceStatus());assertThrows(ResponseStatusException.class,()->service.handle(id,"start","",false,"admin"));}
 @Test void concurrentDuplicateReportsAreBlocked() throws Exception{var pool=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);
  try{Callable<Integer> task=()->{gate.await();try{report();return 1;}catch(ResponseStatusException e){return 0;}};var a=pool.submit(task);var b=pool.submit(task);gate.countDown();assertEquals(1,a.get(15,TimeUnit.SECONDS)+b.get(15,TimeUnit.SECONDS));}finally{pool.shutdownNow();}}
 @Test void reportingIsPrivateAndAdminActionsRequireRole() throws Exception{long id=report();assertEquals(0,service.list("bob",false).size());assertEquals(1,service.list("alice",false).size());assertEquals(1,service.list("admin",true).size());
  mvc.perform(post("/api/admin/maintenance/"+id+"/start").with(user("alice")).with(csrf()).contentType("application/json").content("{}" )).andExpect(status().isForbidden());
  mvc.perform(get("/api/maintenance")).andExpect(status().isUnauthorized());
  mvc.perform(post("/api/maintenance").with(user("alice")).with(csrf()).contentType("application/json").content("{}" )).andExpect(status().isBadRequest());}
 @Test void overdueStatsAreScopedAndReturnClearsTodo(){var start=BookingService.now().plusHours(1);booking.create("alice",device,start,start.plusHours(1),"实验");long id=booking.list("alice",false).get(0).id();booking.review(id,true,"","admin");
  jdbc.update("UPDATE booking SET status='IN_USE',start_time=?,end_time=? WHERE id=?",BookingService.now().minusHours(2),BookingService.now().minusHours(1),id);
  var alice=new UsernamePasswordAuthenticationToken("alice","unused",List.of(new SimpleGrantedAuthority("ROLE_USER")));var bob=new UsernamePasswordAuthenticationToken("bob","unused",List.of(new SimpleGrantedAuthority("ROLE_USER")));
  assertEquals(1,((List<?>)operations.workbench(alice).get("overdue")).size());assertEquals(0,((List<?>)operations.workbench(bob).get("overdue")).size());
  long ticket=report();service.handle(ticket,"start","",false,"admin");assertThrows(ResponseStatusException.class,()->service.handle(ticket,"resolve","修复",true,"admin"));
  booking.giveBack(id);assertEquals(0,((List<?>)operations.workbench(alice).get("overdue")).size());service.handle(ticket,"resolve","修复并归还",true,"admin");assertEquals("AVAILABLE",deviceStatus());}
}
