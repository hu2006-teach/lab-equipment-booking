package edu.lab.booking;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class MaintenanceService {
    private final JdbcTemplate jdbc;
    public MaintenanceService(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    private String lockDevice(long id) {
        var rows=jdbc.query("SELECT status FROM equipment WHERE id=? FOR UPDATE",(rs,n)->rs.getString(1),id);
        if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"设备不存在");
        return rows.get(0);
    }
    public List<Map<String,Object>> list(String username,boolean admin) {
        String sql="SELECT t.id,t.equipment_id AS equipmentId,e.name AS equipmentName,t.reporter,t.description,t.status,t.handler,t.result_note AS resultNote,t.previous_status AS previousStatus,t.created_at AS createdAt,t.started_at AS startedAt,t.closed_at AS closedAt FROM maintenance_ticket t JOIN equipment e ON t.equipment_id=e.id";
        return admin?jdbc.queryForList(sql+" ORDER BY t.id DESC"):jdbc.queryForList(sql+" WHERE (t.reporter=? OR t.reporter IN (SELECT a.username FROM account_alias a JOIN app_user u ON u.id=a.user_id WHERE u.username=?)) ORDER BY t.id DESC",username,username);
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void report(long equipmentId,String username,String description) {
        String content=BookingService.text(description,1000,"故障描述");lockDevice(equipmentId);
        BookingService.require(jdbc.queryForObject("SELECT COUNT(*) FROM maintenance_ticket WHERE equipment_id=? AND status IN ('OPEN','PROCESSING')",Long.class,equipmentId)==0,"该设备已有未结束的报修工单，请勿重复提交");
        jdbc.update("INSERT INTO maintenance_ticket(equipment_id,reporter,description,status,created_at) VALUES (?,?,?,'OPEN',?)",equipmentId,username,content,BookingService.now());
    }
    @Transactional(isolation=Isolation.READ_COMMITTED)
    public void handle(long id,String action,String note,boolean restore,String username) {
        var ids=jdbc.query("SELECT equipment_id FROM maintenance_ticket WHERE id=?",(rs,n)->rs.getLong(1),id);
        if(ids.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"工单不存在");
        long equipmentId=ids.get(0);String deviceStatus=lockDevice(equipmentId);
        var ticket=jdbc.queryForMap("SELECT * FROM maintenance_ticket WHERE id=? FOR UPDATE",id);
        String status=(String)ticket.get("status");
        if("start".equals(action)){
            BookingService.require(status.equals("OPEN"),"只有待受理工单可以开始维修");
            jdbc.update("UPDATE maintenance_ticket SET status='PROCESSING',handler=?,previous_status=?,started_at=? WHERE id=?",username,deviceStatus,BookingService.now(),id);
            if(!deviceStatus.equals("DISABLED"))jdbc.update("UPDATE equipment SET status='MAINTENANCE' WHERE id=?",equipmentId);
        }else if("resolve".equals(action)||"dismiss".equals(action)){
            String result=BookingService.text(note,1000,"处理结果");
            boolean resolved=action.equals("resolve");
            BookingService.require(status.equals(resolved?"PROCESSING":"OPEN"),resolved?"只有维修中工单可以完成":"只有待受理工单可以驳回");
            if(resolved&&restore){
                BookingService.require(!deviceStatus.equals("DISABLED")&&!"DISABLED".equals(ticket.get("previous_status")),"已停用设备不能通过工单自动恢复");
                BookingService.require(jdbc.queryForObject("SELECT COUNT(*) FROM booking WHERE equipment_id=? AND status='IN_USE'",Long.class,equipmentId)==0,"仍有未归还的使用记录，请确认归还后再恢复设备");
                jdbc.update("UPDATE equipment SET status='AVAILABLE' WHERE id=?",equipmentId);
            }
            jdbc.update("UPDATE maintenance_ticket SET status=?,handler=?,result_note=?,closed_at=? WHERE id=?",resolved?"RESOLVED":"DISMISSED",username,result,BookingService.now(),id);
        }else throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"不支持的工单操作");
    }
}
