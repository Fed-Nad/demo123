package com.sample.clinic_system.exception;

import com.sample.clinic_system.DTO.ApiResponse;
import jakarta.persistence.Converts;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** 全域例外處理中心
 * 以 ResponseEntityExceptionHandler 回傳 MVC exceptions(200、400...)。
 */

@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 商業性質的錯誤(自定義) */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusinessException(BusinessException ex) {
        return error(ex.getStatus(), ex.getCode(), ex.getMessage());
    }

    /** DataIntegrityViolationException 資料完整性衝突 (尚未被服務層轉譯的唯一鍵、外件違規 > 避免500)。 */
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiResponse<Void>> handleDataIntegrity(DataIntegrityViolationException ex) {
        log.warn("資料完整性衝突: {}", ex.getMostSpecificCause().getClass().getSimpleName());
        return error(HttpStatus.CONFLICT, "DATA_CONFLICT", "資料衝突，請重新整理後再試");
    }

    /** 其他錯誤(尤其是權限問題 > 回傳401/403而不是500)  */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnexpectedException(Exception ex) throws Exception {
        // 權限驗證相關錯誤 > Spring Security
        if (ex instanceof AccessDeniedException || ex instanceof AuthenticationException) {
            throw ex;
        }
        log.error("未預期的伺服器錯誤", ex);
        return error(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_SERVER_ERROR", "系統發生錯誤");
    }

    /** 覆蓋MVC內建的錯誤處理 */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {

        int status = statusCode.value();
        String code;
        String message;

        /** 其他錯誤(結合MVC狀態) */
        if (ex instanceof MethodArgumentNotValidException invalid) {
            code = "INVALID_REQUEST";
            message = invalid.getBindingResult().getFieldErrors().stream()
                    .findFirst()
                    .map(error -> error.getField() + ": " + error.getDefaultMessage())
                    .orElse("請求資料格式錯誤");
        } else if (ex instanceof HttpMessageNotReadableException) {
            code = "INVALID_REQUEST";
            message = "請求 JSON 格式錯誤";
        } else if (ex instanceof MissingServletRequestParameterException missing) {
            code = "INVALID_REQUEST";
            message = "缺少必要參數: " + missing.getParameterName();
        } else if (ex instanceof TypeMismatchException mismatch) {
            code = "INVALID_REQUEST";
            message = "參數格式錯誤: " + mismatch.getPropertyName();
        } else {
            code = switch (status) {
                case 400 -> "INVALID_REQUEST";
                case 404 -> "NOT_FOUND";
                case 405 -> "METHOD_NOT_ALLOWED";
                case 406 -> "NOT_ACCEPTABLE";
                case 415 -> "UNSUPPORTED_MEDIA_TYPE";
                default -> status >= 500 ? "INTERNAL_SERVER_ERROR" : "REQUEST_ERROR";
            };
            message = switch (status) {
                case 400 -> "請求參數錯誤";
                case 404 -> "找不到請求的資源";
                case 405 -> "不支援此 HTTP 方法";
                case 406 -> "不支援要求的回應格式";
                case 415 -> "不支援的內容格式，請使用 application/json";
                default -> status >= 500 ? "系統發生錯誤" : "請求無法處理";
            };
        }

        if (status >= 500) {
            log.error("Spring MVC 伺服器錯誤", ex);
        }
        return ResponseEntity.status(statusCode).headers(headers)
                .body(new ApiResponse<Void>(false, code, message, null));
    }

    private static ResponseEntity<ApiResponse<Void>> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ApiResponse<>(false, code, message, null));
    }
}
