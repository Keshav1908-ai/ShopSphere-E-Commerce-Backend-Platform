package com.shopsphere.dto.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

/**
 * Standard envelope for every API response.
 * <pre>{ "success": true, "message": "...", "data": {...}, "timestamp": "2026-12-15T10:00:00" }</pre>
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@Schema(description = "Standard response envelope")
public record ApiResponse<T>(
        @Schema(example = "true") boolean success,
        @Schema(example = "Product retrieved successfully") String message,
        T data,
        @Schema(example = "2026-12-15T10:00:00") LocalDateTime timestamp) {

    public static <T> ApiResponse<T> ok(String message, T data) {
        return new ApiResponse<>(true, message, data, LocalDateTime.now());
    }

    public static ApiResponse<Void> ok(String message) {
        return new ApiResponse<>(true, message, null, LocalDateTime.now());
    }

    public static <T> ApiResponse<T> error(String message, T details) {
        return new ApiResponse<>(false, message, details, LocalDateTime.now());
    }
}
