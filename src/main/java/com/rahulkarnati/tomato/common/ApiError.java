package com.rahulkarnati.tomato.common;

import java.util.Map;

public record ApiError(Body error) {
    public record Body(String code, String message, Map<String, String> details) {}

    public static ApiError of(String code, String message) {
        return new ApiError(new Body(code, message, Map.of()));
    }
}