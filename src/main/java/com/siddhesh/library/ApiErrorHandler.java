package com.siddhesh.library;

import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.bind.annotation.*;
import org.slf4j.*;

@RestControllerAdvice
public class ApiErrorHandler {
    private static final Logger log=LoggerFactory.getLogger(ApiErrorHandler.class);
    @ExceptionHandler(ApiException.class)
    ResponseEntity<?> expected(ApiException ex) {
        return ResponseEntity.status(ex.status).body(Map.of("error",ex.error,"fields",ex.fields));
    }
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<?> badJson(HttpMessageNotReadableException ex) {
        return expected(ApiException.invalid("body","must contain valid JSON"));
    }
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<?> badNumber(MethodArgumentTypeMismatchException ex) {
        return expected(ApiException.invalid(ex.getName(),"must be an integer within range"));
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<?> conflict(DataIntegrityViolationException ex) {
        return ResponseEntity.status(409).body(Map.of("error","data_conflict","message","The operation conflicts with stored data"));
    }
    @ExceptionHandler(DataAccessException.class)
    ResponseEntity<?> database(DataAccessException ex) {
        log.error("Database operation failed: {}",ex.getClass().getSimpleName());
        return ResponseEntity.status(503).header("Retry-After","5")
                .body(Map.of("error","service_unavailable","message","Please try again later"));
    }
}
