package com.sample.clinic_system.security;

import com.sample.clinic_system.Entity.AdminUser;
import com.sample.clinic_system.exception.BusinessException;
import com.sample.clinic_system.repository.AdminUserRepository;
import com.sample.clinic_system.service.AuditService;
import com.sample.clinic_system.service.ClinicSettingsService;
import java.time.Duration;
import java.time.LocalDateTime;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminAuthService {
    public static final int MAX_FAILED_ATTEMPTS = 5;
    public static final Duration LOCK_DURATION = Duration.ofMinutes(15);
    public static final int MIN_PASSWORD_LENGTH = 8;

    private final AdminUserRepository users;
    private final PasswordEncoder encoder;
    private final ClinicSettingsService clinic;
    private final AuditService audit;
    // 帳號不存在時仍執行一次 BCrypt 比對，避免以回應時間長短 被作為試探帳號存在與否的依據。
    private final String dummyHash;

    public AdminAuthService(AdminUserRepository users, PasswordEncoder encoder,
                            ClinicSettingsService clinic, AuditService audit) {
        this.users = users;
        this.encoder = encoder;
        this.clinic = clinic;
        this.audit = audit;
        this.dummyHash = encoder.encode("dummy-password-for-timing");
    }

    /** 驗證帳密；失敗次數達上限即鎖定。noRollbackFor 讓失敗次數在丟出例外時仍會寫入。 */
    @Transactional(noRollbackFor = BusinessException.class)
    public AdminUser authenticate(String username, String password) {
        AdminUser user = users.findByUsername(username == null ? "" : username.trim()).orElse(null);

        //檢查:帳號存在?
        if (user == null) {
            encoder.matches(password == null ? "" : password, dummyHash);
            //帳號密碼驗證錯誤，仍回傳 401，避免被試探帳號存在與否。
            throw invalidCredentials();
        }
        //檢查:帳號被鎖?
        LocalDateTime now = clinic.now();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            long minutes = Math.max(1, Duration.between(now, user.getLockedUntil()).toMinutes() + 1);
            throw new BusinessException(HttpStatus.LOCKED, "ACCOUNT_LOCKED",
                    "登入失敗次數過多，帳號已暫時鎖定，請約 " + minutes + " 分鐘後再試");
        }
        //密碼錯誤+防暴力上鎖
        if (password == null || !encoder.matches(password, user.getPasswordHash())) {
            int failed = user.getFailedAttempts() + 1;
            if (failed >= MAX_FAILED_ATTEMPTS) {
                user.setFailedAttempts(0);
                user.setLockedUntil(now.plus(LOCK_DURATION));
            } else {
                user.setFailedAttempts(failed);
            }
            throw invalidCredentials();
        }
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        user.setLastLoginAt(now);
        return user;
    }

    @Transactional
    public void changePassword(String username, String currentPassword, String newPassword) {
        AdminUser user = users.findByUsername(username)
                .orElseThrow(() -> new BusinessException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "請重新登入"));
        if (!encoder.matches(currentPassword, user.getPasswordHash())) {
            throw BusinessException.badRequest("INVALID_PASSWORD", "目前密碼錯誤");
        }
        if (encoder.matches(newPassword, user.getPasswordHash())) {
            throw BusinessException.badRequest("WEAK_PASSWORD", "新密碼不可與目前密碼相同");
        }
        user.setPasswordHash(encodeValid(newPassword));
        user.setMustChangePassword(false);
        user.setPasswordChangedAt(clinic.now());
        audit.record("ADMIN_PASSWORD_CHANGE", "ADMIN_USER", user.getUsername(), null);
    }

    @Transactional(readOnly = true, propagation = Propagation.SUPPORTS)
    public AdminUser find(String username) {
        return users.findByUsername(username).orElse(null);
    }

    public String encodeValid(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH || password.length() > 72
                || !password.matches(".*[A-Za-z].*") || !password.matches(".*[0-9].*")) {
            throw BusinessException.badRequest("WEAK_PASSWORD", "密碼需 8 到 72 個字元，且同時包含英文字母與數字");
        }
        return encoder.encode(password);
    }

    private static BusinessException invalidCredentials() {
        return new BusinessException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "帳號或密碼錯誤");
    }
}
