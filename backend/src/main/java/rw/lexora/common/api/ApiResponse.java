package rw.lexora.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;

/** Consistent envelope for all API responses. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(boolean success, T data, ApiError error, Instant timestamp) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null, Instant.now());
    }

    public static ApiResponse<Void> failure(String code, String message, List<FieldError> fields, String correlationId) {
        return failure(code, message, fields, correlationId, null);
    }

    public static ApiResponse<Void> failure(String code, String message, List<FieldError> fields, String correlationId,
                                            Object details) {
        return new ApiResponse<>(false, null, new ApiError(code, message, fields, correlationId, details), Instant.now());
    }

    public record ApiError(String code, String message, List<FieldError> fields, String correlationId, Object details) {}

    public record FieldError(String field, String message) {}
}
