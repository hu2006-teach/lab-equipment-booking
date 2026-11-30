package edu.lab.booking;

import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler(TransientDataAccessException.class)
    public ResponseEntity<?> retry(TransientDataAccessException error) {
        return ResponseEntity.status(409).body(Map.of("message", "设备或账号正在被其他操作更新，请刷新后重试"));
    }
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> business(ResponseStatusException error) {
        return ResponseEntity.status(error.getStatusCode()).body(Map.of("message", error.getReason() == null ? "操作失败" : error.getReason()));
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<?> constraint(DataIntegrityViolationException error) {
        return ResponseEntity.status(409).body(Map.of("message", "数据冲突，请检查设备编号是否重复及字段是否合法"));
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<?> malformed(HttpMessageNotReadableException error) {
        return ResponseEntity.badRequest().body(Map.of("message", "请求格式或日期时间无效"));
    }
}
