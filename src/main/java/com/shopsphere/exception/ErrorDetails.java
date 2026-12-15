package com.shopsphere.exception;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/** The {@code data} part of an error response. */
@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record ErrorDetails(int status, String errorCode, String path, Map<String, String> fieldErrors) {

    public static ErrorDetails of(int status, String errorCode, String path) {
        return new ErrorDetails(status, errorCode, path, Map.of());
    }
}
