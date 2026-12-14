package com.campusforge.api;

public class ApiException extends RuntimeException {
    private final ApiError error;

    public ApiException(int status, String code, String message) {
        this(new ApiError(status, code, message));
    }

    public ApiException(ApiError error) {
        super(error.message());
        this.error = error;
    }

    ApiError error() {
        return error;
    }
}
