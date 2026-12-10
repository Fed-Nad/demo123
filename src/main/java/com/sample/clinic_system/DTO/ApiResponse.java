package com.sample.clinic_system.DTO;

public record ApiResponse<T>(boolean success, String code, String message, T data) {
    public static <T> ApiResponse<T> ok(T data){return new ApiResponse<>(true,null,null, data);}
    public static <T> ApiResponse<T> ok(String message,T data){return new ApiResponse<>(true,null,message,data);}

}
