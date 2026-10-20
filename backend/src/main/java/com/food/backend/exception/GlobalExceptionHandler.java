package com.food.backend.exception;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * แปลง exception เป็น {@link ErrorResponse}. ครอบเฉพาะที่ไปถึง dispatcher servlet —
 * error ระดับ security filter (401/403) จัดการใน SecurityConfig (advice จับไม่ได้).
 * Phase 4.8 จะขยาย/ยกเป็น RFC 9457 ถ้าจำเป็น.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        String details = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + " " + e.getDefaultMessage())
                .collect(Collectors.joining("; "));
        // 1 ข้อความต่อช่อง — frontend โชว์ใต้ช่องตรงๆ. validator รายงานไม่เรียงลำดับ
        // จึงให้ "ต้องกรอก" (NotBlank) ชนะเสมอ ช่องว่างจะไม่ขึ้นว่า "สั้นเกินไป"
        Map<String, String> fields = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(e -> {
            if ("NotBlank".equals(e.getCode())) {
                fields.put(e.getField(), e.getDefaultMessage());
            } else {
                fields.putIfAbsent(e.getField(), e.getDefaultMessage());
            }
        });
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of("VALIDATION_FAILED", details, fields));
    }

    @ExceptionHandler(OtpVerificationException.class)
    public ResponseEntity<ErrorResponse> handleOtp(OtpVerificationException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(ex.getCode(), ex.getMessage(), Map.of("otp", ex.getMessage())));
    }

    @ExceptionHandler(ResetTokenInvalidException.class)
    public ResponseEntity<ErrorResponse> handleResetToken(ResetTokenInvalidException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of("RESET_TOKEN_INVALID", ex.getMessage()));
    }

    @ExceptionHandler(EmailTicketInvalidException.class)
    public ResponseEntity<ErrorResponse> handleEmailTicket(EmailTicketInvalidException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of("EMAIL_TICKET_INVALID", ex.getMessage()));
    }

    @ExceptionHandler(SamePasswordException.class)
    public ResponseEntity<ErrorResponse> handleSamePassword(SamePasswordException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of("SAME_PASSWORD", ex.getMessage(), Map.of("newPassword", ex.getMessage())));
    }

    @ExceptionHandler(TooManyRequestsException.class)
    public ResponseEntity<ErrorResponse> handleTooMany(TooManyRequestsException ex) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, String.valueOf(ex.getRetryAfterSeconds()))
                .body(ErrorResponse.retryAfter(ex.getCode(), ex.getMessage(), ex.getRetryAfterSeconds()));
    }

    /** body มี code ตามที่ frontend ใช้ (+ error เพื่อให้รูปแบบเดียวกับ ErrorResponse อื่นๆ) */
    @ExceptionHandler(DailySpinLimitException.class)
    public ResponseEntity<Map<String, Object>> handleDailySpinLimit(DailySpinLimitException ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", "DAILY_SPIN_LIMIT");
        body.put("error", "DAILY_SPIN_LIMIT");
        body.put("message", ex.getMessage());
        body.put("remaining", 0);
        body.put("resetsAt", ex.getResetsAt());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(body);
    }

    @ExceptionHandler(NoRecipeAvailableException.class)
    public ResponseEntity<ErrorResponse> handleNoRecipe(NoRecipeAvailableException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ErrorResponse.of("NO_RECIPE_AVAILABLE", ex.getMessage()));
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ErrorResponse> handleForbidden(ForbiddenException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ErrorResponse.of("FORBIDDEN", ex.getMessage()));
    }

    @ExceptionHandler(AuthenticationRequiredException.class)
    public ResponseEntity<ErrorResponse> handleAuthRequired(AuthenticationRequiredException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ErrorResponse.of("UNAUTHORIZED", ex.getMessage()));
    }

    @ExceptionHandler(FieldValidationException.class)
    public ResponseEntity<ErrorResponse> handleFieldValidation(FieldValidationException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of("VALIDATION_FAILED", ex.getMessage(), ex.getFieldErrors()));
    }

    @ExceptionHandler(DuplicateAccountException.class)
    public ResponseEntity<ErrorResponse> handleDuplicateAccount(DuplicateAccountException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of("ACCOUNT_ALREADY_EXISTS", ex.getMessage(), ex.getFieldErrors()));
    }

    @ExceptionHandler(EmailNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleEmailNotFound(EmailNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorResponse.of("EMAIL_NOT_FOUND", ex.getMessage(), Map.of("email", ex.getMessage())));
    }

    @ExceptionHandler(MailDeliveryFailedException.class)
    public ResponseEntity<ErrorResponse> handleMailFailed(MailDeliveryFailedException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ErrorResponse.of("MAIL_DELIVERY_FAILED", ex.getMessage()));
    }

    @ExceptionHandler(AvatarUploadFailedException.class)
    public ResponseEntity<ErrorResponse> handleAvatarUpload(AvatarUploadFailedException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ErrorResponse.of(ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(AdminRuleException.class)
    public ResponseEntity<ErrorResponse> handleAdminRule(AdminRuleException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of("ADMIN_RULE", ex.getMessage()));
    }

    @ExceptionHandler(ImageStorageException.class)
    public ResponseEntity<ErrorResponse> handleImageStorage(ImageStorageException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(ErrorResponse.of(ex.getCode(), ex.getMessage()));
    }

    /** ไฟล์ใหญ่เกินขีดของ multipart (spring.servlet.multipart) — ข้อความเดียวกับที่ตรวจในโค้ด */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleUploadTooLarge(MaxUploadSizeExceededException ex) {
        String msg = com.food.backend.service.account.AccountService.AVATAR_TOO_LARGE;
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of("VALIDATION_FAILED", msg, Map.of("avatar", msg)));
    }

    @ExceptionHandler(AccountSuspendedException.class)
    public ResponseEntity<ErrorResponse> handleSuspended(AccountSuspendedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ErrorResponse.of("ACCOUNT_SUSPENDED", ex.getMessage()));
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ErrorResponse> handleBadCredentials(InvalidCredentialsException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ErrorResponse.of("INVALID_CREDENTIALS", ex.getMessage()));
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    public ResponseEntity<ErrorResponse> handleBadRefresh(InvalidRefreshTokenException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ErrorResponse.of("INVALID_REFRESH_TOKEN", ex.getMessage()));
    }

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(NotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorResponse.of("NOT_FOUND", ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of("BAD_REQUEST", ex.getMessage()));
    }
}
