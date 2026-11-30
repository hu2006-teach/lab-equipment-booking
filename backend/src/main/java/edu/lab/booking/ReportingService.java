package edu.lab.booking;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReportingService {
    private final JdbcTemplate jdbc;
    private final ComplianceService compliance;

    public ReportingService(JdbcTemplate jdbc, ComplianceService compliance) {
        this.jdbc = jdbc;
        this.compliance = compliance;
    }

    public record StatusCount(String status, long total) {}
    public record DailyCount(LocalDate date, long count) {}
    public record DeviceUsage(long equipmentId, String code, String name, String category, String location,
                              long bookingCount, double actualUsageHours, double reservedHours, double utilizationPercent) {}
    public record Report(LocalDate from, LocalDate to, String scope, String timezone, double observationHours,
                         double capacityHours, long bookingCount, double actualUsageHours, double reservedHours,
                         double utilizationPercent, long violationCount, List<StatusCount> bookingCounts,
                         List<DeviceUsage> equipment, List<DailyCount> daily, String utilizationDefinition) {}
    private record Usage(long equipmentId, String status, LocalDateTime start, LocalDateTime end,
                         LocalDateTime used, LocalDateTime returned) {}
    private static final class Totals { long bookings; double actual; double reserved; }

    private static double round(double value, int decimals) {
        double scale = Math.pow(10, decimals);
        return Math.round(value * scale) / scale;
    }

    private static double hours(LocalDateTime begin, LocalDateTime end, LocalDateTime windowStart, LocalDateTime windowEnd) {
        if (begin == null || end == null || !windowEnd.isAfter(windowStart)) return 0;
        LocalDateTime start = begin.isBefore(windowStart) ? windowStart : begin;
        LocalDateTime finish = end.isAfter(windowEnd) ? windowEnd : end;
        return finish.isAfter(start) ? Duration.between(start, finish).toNanos() / 3_600_000_000_000.0 : 0;
    }

    public Report report(LocalDate from, LocalDate to, String username, boolean all) {
        LocalDateTime now = BookingService.now();
        if (to == null) to = now.toLocalDate();
        if (from == null) from = to.minusDays(6);
        if (from.getYear() < 1000 || to.getYear() > 9998 || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) >= 366)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "统计起止日期须有效，范围最多366天");
        LocalDateTime start = from.atStartOfDay(), end = to.plusDays(1).atStartOfDay();
        LocalDateTime observedEnd = end.isAfter(now) ? now : end;
        double observationHours = Math.max(0, Duration.between(start, observedEnd).toSeconds() / 3600.0);
        compliance.sync();

        Map<Long, Totals> totals = new LinkedHashMap<>();
        record Device(long id, String code, String name, String category, String location) {}
        List<Device> devices = jdbc.query("SELECT id,code,name,category,location FROM equipment ORDER BY id",
            (rs, n) -> new Device(rs.getLong("id"), rs.getString("code"), rs.getString("name"), rs.getString("category"), rs.getString("location")));
        devices.forEach(d -> totals.put(d.id(), new Totals()));

        String owner = all ? "" : " AND u.username=?";
        List<Object> args = new ArrayList<>(List.of(end, start, now, start));
        if (!all) args.add(username);
        List<Usage> usage = jdbc.query("SELECT b.equipment_id,b.status,b.start_time,b.end_time,b.used_at,b.returned_at FROM booking b "
            + "JOIN app_user u ON u.id=b.user_id WHERE ((b.start_time<? AND b.end_time>?) OR "
            + "(b.used_at IS NOT NULL AND b.used_at<? AND (b.returned_at IS NULL OR b.returned_at>?)))" + owner,
            (rs, n) -> new Usage(rs.getLong("equipment_id"), rs.getString("status"), rs.getObject("start_time", LocalDateTime.class),
                rs.getObject("end_time", LocalDateTime.class), rs.getObject("used_at", LocalDateTime.class),
                rs.getObject("returned_at", LocalDateTime.class)), args.toArray());
        Map<String, Long> status = new LinkedHashMap<>();
        for (String value : List.of("PENDING", "APPROVED", "REJECTED", "CANCELLED", "IN_USE", "COMPLETED")) status.put(value, 0L);
        Map<LocalDate, Long> days = new LinkedHashMap<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) days.put(day, 0L);
        long bookings = 0;
        for (Usage row : usage) {
            Totals device = totals.get(row.equipmentId());
            if (device == null) continue;
            if (!row.start().isBefore(start) && row.start().isBefore(end)) {
                bookings++; device.bookings++;
                status.merge(row.status(), 1L, Long::sum);
                days.computeIfPresent(row.start().toLocalDate(), (day, count) -> count + 1);
            }
            if (List.of("APPROVED", "IN_USE", "COMPLETED").contains(row.status()))
                device.reserved += hours(row.start(), row.end(), start, end);
            if (List.of("IN_USE", "COMPLETED").contains(row.status()) && row.used() != null)
                device.actual += hours(row.used(), row.returned() == null ? now : row.returned(), start, observedEnd);
        }
        List<DeviceUsage> equipment = new ArrayList<>();
        double actual = 0, reserved = 0;
        for (Device device : devices) {
            Totals value = totals.get(device.id()); actual += value.actual; reserved += value.reserved;
            equipment.add(new DeviceUsage(device.id(), device.code(), device.name(), device.category(), device.location(), value.bookings,
                round(value.actual, 4), round(value.reserved, 4), observationHours == 0 ? 0 : round(value.actual / observationHours * 100, 2)));
        }
        double capacity = observationHours * devices.size();
        args = new ArrayList<>(List.of(start, end));
        if (!all) args.add(username);
        long violationCount = jdbc.queryForObject("SELECT COUNT(*) FROM violation v JOIN booking b ON b.id=v.booking_id "
            + "JOIN app_user u ON u.id=b.user_id WHERE v.detected_at>=? AND v.detected_at<?" + owner, Long.class, args.toArray());
        String definition = "北京时间自然日闭区间；实际使用=签到至归还（未归还计至当前时刻），裁剪至已观察时间；"
            + "可用容量=当前登记设备数×区间起点至min(区间终点次日零点,当前时刻)的小时数，按每日24小时，不扣除维修/停用；"
            + "预约统计按预约开始日期，批准预约小时按完整日期区间裁剪，违约数按首次发现日期（含已解决/已免除）。"
            + (all ? "使用率为全平台实际使用/容量。" : "个人使用率为你的实际使用/全平台登记设备容量，不代表全实验室使用率。");
        return new Report(from, to, all ? "ALL" : "SELF", "Asia/Shanghai", round(observationHours, 4), round(capacity, 4), bookings,
            round(actual, 4), round(reserved, 4), capacity == 0 ? 0 : round(actual / capacity * 100, 2), violationCount,
            status.entrySet().stream().map(e -> new StatusCount(e.getKey(), e.getValue())).toList(), equipment,
            days.entrySet().stream().map(e -> new DailyCount(e.getKey(), e.getValue())).toList(), definition);
    }

    /** Text cells are always quoted and neutralized if spreadsheets could interpret a formula. */
    private static String csvText(String value) {
        String text = value == null ? "" : value;
        String leading = text.stripLeading();
        if ((!leading.isEmpty() && "=+-@".indexOf(leading.charAt(0)) >= 0) || text.startsWith("\t") || text.startsWith("\r") || text.startsWith("\n"))
            text = "'" + text;
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }

    public String csv(Report report) {
        StringBuilder output = new StringBuilder("\uFEFF");
        output.append("统计起日,统计止日,统计范围,登记设备编号,设备名称,设备分类,设备位置,预约条数,实际使用小时,批准预约小时,设备使用率百分比\r\n");
        for (DeviceUsage device : report.equipment()) {
            output.append(report.from()).append(',').append(report.to()).append(',').append(csvText(report.scope())).append(',')
                .append(csvText(device.code())).append(',').append(csvText(device.name())).append(',').append(csvText(device.category())).append(',')
                .append(csvText(device.location())).append(',').append(device.bookingCount()).append(',').append(device.actualUsageHours()).append(',')
                .append(device.reservedHours()).append(',').append(device.utilizationPercent()).append("\r\n");
        }
        output.append("\r\n统计口径,").append(csvText(report.utilizationDefinition())).append("\r\n")
            .append("预约总数,").append(report.bookingCount()).append("\r\n")
            .append("实际使用总小时,").append(report.actualUsageHours()).append("\r\n")
            .append("总容量小时,").append(report.capacityHours()).append("\r\n")
            .append("总体使用率百分比,").append(report.utilizationPercent()).append("\r\n")
            .append("违约记录数,").append(report.violationCount()).append("\r\n");
        return output.toString();
    }
}
