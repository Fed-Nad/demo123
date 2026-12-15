package com.sample.clinic_system.Entity;

import com.sample.clinic_system.config.ClockConfig;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "audit_logs")
@Getter
@Setter
@NoArgsConstructor
public class AuditLog {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50)
    private String username;

    @Column(nullable = false, length = 50)
    private String action;

    @Column(length = 30)
    private String targetType;

    @Column(length = 50)
    private String targetId;

    @Column(length = 1000)
    private String detail;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    void initializeCreatedAt() {
        createdAt = LocalDateTime.now(ClockConfig.TAIPEI);
    }
}
