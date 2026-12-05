package com.tiet.ticketing.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Uniform error body returned by every failing API call.
 */
public record ApiError(String code, String message, List<String> details, LocalDateTime timestamp) {

    public static ApiError of(String code, String message) {
        return new ApiError(code, message, List.of(), LocalDateTime.now());
    }

    public static ApiError of(String code, String message, List<String> details) {
        return new ApiError(code, message, details, LocalDateTime.now());
    }
}
