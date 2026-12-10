package com.sample.clinic_system.security;

import com.sample.clinic_system.Entity.AdminUser;
import com.sample.clinic_system.repository.AdminUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 沒有擁有者時（第一次啟動，或技術人員救援時刪除了擁有者帳號），以 .env 的
 * APP_SECURITY_ADMIN_USERNAME／PASSWORD 建立擁有者，並要求第一次登入後變更密碼。
 * 已有擁有者時不使用這兩個變數。
 */

@Component
//ApplicationRunner裡的優先順序
@Order(0)
/** spring boot 執行完成後自動執行run() 。*/
public class AdminBootstrap implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final AdminUserRepository users;
    private final PasswordEncoder encoder;
    private final String username;
    private final String password;

    public AdminBootstrap(AdminUserRepository users, PasswordEncoder encoder,
                          @Value("${app.security.admin-username:}") String username,
                          @Value("${app.security.admin-password:}") String password) {
        this.users = users;
        this.encoder = encoder;
        this.username = username;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (users.existsByOwnerTrue()) {
            return;
        }
        boolean configured = username != null && !username.isBlank() && password != null && !password.isBlank();
        if (users.count() == 0 && !configured) {
            throw new IllegalStateException(
                    "尚未建立管理者帳號：請在 .env 設定 APP_SECURITY_ADMIN_USERNAME 與 APP_SECURITY_ADMIN_PASSWORD 後再啟動");
        }
        // 已有管理者但沒有擁有者（例如技術人員為了救援刪除了擁有者帳號）：以 .env 建立新的擁有者。
        if (!configured || users.existsByUsername(username.trim())) {
            log.warn("目前沒有擁有者帳號：請在 .env 設定一個尚未使用的 APP_SECURITY_ADMIN_USERNAME 與 "
                    + "APP_SECURITY_ADMIN_PASSWORD 後重新啟動，以建立擁有者");
            return;
        }
        AdminUser owner = new AdminUser();
        owner.setUsername(username.trim());
        owner.setPasswordHash(encoder.encode(password));
        owner.setMustChangePassword(true);
        owner.setOwner(true);
        users.save(owner);
        log.info("已建立擁有者帳號 {}，第一次登入後須變更密碼", owner.getUsername());
    }
}
