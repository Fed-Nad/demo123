package com.sample.clinic_system.exception;

import org.springframework.http.HttpStatus;

/** 可預期的業務錯誤；code 給前端判斷，message 可直接顯示給使用者。 */
public class BusinessException extends RuntimeException {
    private final String code;
    private final HttpStatus status;

    public BusinessException(String code, String message) {
        this(defaultStatus(code), code, message);
    }

    public BusinessException(HttpStatus status, String code, String message) {
        super(message);
        this.code = code;
        this.status = status;
    }

    public String getCode() {
        return code;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public static BusinessException notFound(String message) {
        return new BusinessException(HttpStatus.NOT_FOUND, "NOT_FOUND", message);
    }

    public static BusinessException conflict(String code, String message) {
        return new BusinessException(HttpStatus.CONFLICT, code, message);
    }

    public static BusinessException badRequest(String code, String message) {
        return new BusinessException(HttpStatus.BAD_REQUEST, code, message);
    }

    private static HttpStatus defaultStatus(String code) {
        return switch (code) {
            case "NOT_FOUND", "DOCTOR_NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "DUPLICATE_APPOINTMENT", "APPOINTMENT_FULL",
                 "SCHEDULE_CLOSED", "ALREADY_CANCELLED",
                 "DUPLICATE_SCHEDULE", "SCHEDULE_EXPIRED",
                 "BOOKING_CLOSED", "CANCEL_CLOSED" -> HttpStatus.CONFLICT;
            default -> HttpStatus.BAD_REQUEST;
        };
    }
}
