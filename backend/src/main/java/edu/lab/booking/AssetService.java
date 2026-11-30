package edu.lab.booking;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** The asset ledger extends equipment data without conflating availability and a loan. */
@Service
public class AssetService {
    private final JdbcTemplate jdbc;

    public AssetService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Asset(long id, String code, String name, String category, String location,
                        String status, String model, String serialNumber, String manufacturer,
                        LocalDate purchasedOn, BigDecimal assetValue, String custodian,
                        String description, String borrowingState, LocalDateTime nextBookingAt) {}

    public record AssetInput(String model, String serialNumber, String manufacturer,
                             LocalDate purchasedOn, BigDecimal assetValue,
                             String custodian, String description) {}

    private static final String SELECT = """
        SELECT e.id,e.code,e.name,e.category,e.location,e.status,
               COALESCE(a.model,'') AS model,COALESCE(a.serial_number,'') AS serial_number,
               COALESCE(a.manufacturer,'') AS manufacturer,a.purchased_on,a.asset_value,
               COALESCE(a.custodian,'') AS custodian,COALESCE(a.description,'') AS description,
               CASE WHEN e.status='MAINTENANCE' THEN 'MAINTENANCE'
                    WHEN e.status='DISABLED' THEN 'DISABLED'
                    WHEN EXISTS (SELECT 1 FROM booking b WHERE b.equipment_id=e.id AND b.status='IN_USE') THEN 'IN_USE'
                    WHEN EXISTS (SELECT 1 FROM booking b WHERE b.equipment_id=e.id AND b.status='APPROVED'
                                 AND b.start_time<=? AND b.end_time>?) THEN 'RESERVED'
                    ELSE 'IDLE' END AS borrowing_state,
               (SELECT MIN(b.start_time) FROM booking b WHERE b.equipment_id=e.id
                AND b.status='APPROVED' AND b.start_time>?) AS next_booking_at
          FROM equipment e LEFT JOIN equipment_asset a ON e.id=a.equipment_id
        """;

    private static final RowMapper<Asset> MAPPER = (rs, row) -> new Asset(
        rs.getLong("id"), rs.getString("code"), rs.getString("name"),
        rs.getString("category"), rs.getString("location"), rs.getString("status"),
        rs.getString("model"), rs.getString("serial_number"), rs.getString("manufacturer"),
        rs.getObject("purchased_on", LocalDate.class), rs.getBigDecimal("asset_value"),
        rs.getString("custodian"), rs.getString("description"), rs.getString("borrowing_state"),
        rs.getObject("next_booking_at", LocalDateTime.class));

    public List<Asset> list() {
        LocalDateTime now = BookingService.now();
        return jdbc.query(SELECT + " ORDER BY e.id", MAPPER, now, now, now);
    }

    public Asset get(long id) {
        LocalDateTime now = BookingService.now();
        return jdbc.query(SELECT + " WHERE e.id=?", MAPPER, now, now, now, id).stream()
            .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "设备不存在"));
    }

    private String optional(String value, int max, String label) {
        String clean = value == null ? "" : value.trim();
        if (clean.length() > max)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + "不能超过" + max + "字");
        return clean;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void save(long equipmentId, AssetInput input) {
        if (input == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请填写设备台账信息");
        String model = optional(input.model(), 100, "型号");
        String serialNumber = optional(input.serialNumber(), 100, "出厂序列号");
        String manufacturer = optional(input.manufacturer(), 100, "生产厂家");
        String custodian = optional(input.custodian(), 100, "保管责任人");
        String description = optional(input.description(), 1000, "台账备注");
        if (input.purchasedOn() != null && input.purchasedOn().isAfter(BookingService.now().toLocalDate()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "购置日期不能晚于今天");
        BigDecimal value = input.assetValue();
        if (value != null && (value.signum() < 0 || value.scale() > 2
                || value.compareTo(new BigDecimal("9999999999.99")) > 0))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "资产原值须为0至9999999999.99，最多两位小数");

        // Use the same equipment-first lock order as booking and maintenance operations.
        if (jdbc.query("SELECT id FROM equipment WHERE id=? FOR UPDATE", (rs, row) -> rs.getLong(1), equipmentId).isEmpty())
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "设备不存在");
        int changed = jdbc.update("""
            UPDATE equipment_asset SET model=?,serial_number=?,manufacturer=?,purchased_on=?,asset_value=?,custodian=?,description=?
             WHERE equipment_id=?
            """, model, serialNumber, manufacturer, input.purchasedOn(), value, custodian, description, equipmentId);
        if (changed == 0) jdbc.update("""
            INSERT INTO equipment_asset(equipment_id,model,serial_number,manufacturer,purchased_on,asset_value,custodian,description)
            VALUES (?,?,?,?,?,?,?,?)
            """, equipmentId, model, serialNumber, manufacturer, input.purchasedOn(), value, custodian, description);
    }
}
