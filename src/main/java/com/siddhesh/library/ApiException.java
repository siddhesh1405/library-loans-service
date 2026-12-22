package com.siddhesh.library;

import java.util.Map;

public class ApiException extends RuntimeException {
    final int status;
    final String error;
    final Map<String, String> fields;
    public ApiException(int status, String error, Map<String, String> fields) {
        super(error); this.status = status; this.error = error; this.fields = fields;
    }
    public static ApiException invalid(String field, String rule) {
        return new ApiException(400, "validation_failed", Map.of(field, rule));
    }
}
