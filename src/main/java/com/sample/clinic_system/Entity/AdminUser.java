package com.sample.clinic_system.Entity;

import com.sample.clinic_system.config.ClockConfig;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "admin_users")
@Getter
@Setter
@NoArgsConstructor
public class AdminUser {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(nullable = false, length = 100)
    private String passwordHash;

    @Column(nullable = false)
    private boolean mustChangePassword = true;

    /** 擁有者：唯一可新增、刪除其他管理者的帳號。 */
    @Column(name = "is_owner", nullable = false)
    private boolean owner;

    @Column(nullable = false)
    private int failedAttempts;

    private LocalDateTime lockedUntil;
    private LocalDateTime lastLoginAt;
    private LocalDateTime passwordChangedAt;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void initializeCreatedAt() {
        createdAt = LocalDateTime.now(ClockConfig.TAIPEI);
    }
}
