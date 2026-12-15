package com.sample.clinic_system.Entity;

import com.sample.clinic_system.config.ClockConfig;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "doctors")
@Getter
@Setter
@NoArgsConstructor
public class Doctor {
    /** 內部識別碼，建檔時產生；不在公開 API 中揭露。 */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50)
    private String name;

    @Column(length = 50)
    private String title;

    @Column(length = 100)
    private String department;

    @Column(length = 255)
    private String specialty;

    @Column(columnDefinition = "TEXT")
    private String intro;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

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
