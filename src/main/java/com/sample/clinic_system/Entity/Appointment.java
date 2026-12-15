package com.sample.clinic_system.Entity;
import com.sample.clinic_system.config.ClockConfig;
import com.sample.clinic_system.enums.AppointmentStatus;
import com.sample.clinic_system.enums.CancelledBy;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Getter @Setter @NoArgsConstructor
@Table(name = "appointments", uniqueConstraints = {
        @UniqueConstraint(name = "uk_schedule_queue", columnNames = {"doctor_schedule_id", "queue_number"})})

public class Appointment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, unique = true, length = 36) private String appointmentId;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "patient_id", nullable = false) private Patient patient;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "doctor_id", nullable = false) private Doctor doctor;
    @ManyToOne(fetch = FetchType.LAZY, optional = false) @JoinColumn(name = "doctor_schedule_id", nullable = false) private DoctorSchedule doctorSchedule;
    @Column(nullable = false) private int queueNumber;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 20) private AppointmentStatus status = AppointmentStatus.BOOKED;
    @Column(nullable = false, updatable = false) private LocalDateTime createdAt;
    private LocalDateTime cancelledAt;
    @Enumerated(EnumType.STRING) @Column(length = 10) private CancelledBy cancelledBy;

    @PrePersist
    void initializeCreatedAt() { createdAt = LocalDateTime.now(ClockConfig.TAIPEI); }
}