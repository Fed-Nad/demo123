package com.sample.clinic_system.Entity;

import com.sample.clinic_system.config.ClockConfig;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "patients")
@Getter
@Setter
@NoArgsConstructor
public class Patient {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 50)
    private String name;
    @Column(nullable = false, length = 512)
    private String nationalIdEncrypted;
    @Column(nullable = false, unique = true, length = 64)
    private String nationalIdHash;
    /** 出生日期的 HMAC（與身分證字號綁定），只用於身分驗證，不保存明文。 */
    @Column(length = 64)
    private String birthDateHash;
    @Column(nullable = false, length = 30)
    private String contact;
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @PrePersist
    void initializeCreatedAt() {
        createdAt = LocalDateTime.now(ClockConfig.TAIPEI);
    }

    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now(ClockConfig.TAIPEI);
    }
}
