package com.sample.clinic_system.Entity;

import com.sample.clinic_system.config.ClockConfig;
import com.sample.clinic_system.enums.CloseSource;
import com.sample.clinic_system.enums.ScheduleSource;
import com.sample.clinic_system.enums.ScheduleStatus;
import com.sample.clinic_system.enums.TimeSlot;
import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "doctor_schedules")
@Getter
@Setter
@NoArgsConstructor
public class DoctorSchedule {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "doctor_id", nullable = false)
    private Doctor doctor;

    @Column(name = "schedule_date", nullable = false)
    private LocalDate scheduleDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "time_slot", nullable = false, length = 20)
    private TimeSlot timeSlot;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private ScheduleSource source = ScheduleSource.AUTO;

    @Column(nullable = false)
    private int capacity = 20;

    @Column(nullable = false)
    private int bookedCount;

    @Column(nullable = false)
    private int nextQueueNumber = 1;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ScheduleStatus status = ScheduleStatus.OPEN;

    @Column(length = 255)
    private String closureReason;

    @Enumerated(EnumType.STRING)
    @Column(length = 10)
    private CloseSource closeSource;

    private LocalDateTime closedAt;

    private LocalDateTime updatedAt;

    public int getRemainingCount() {
        return Math.max(0, capacity - bookedCount);
    }

    public void close(String reason, CloseSource source, LocalDateTime at) {
        status = ScheduleStatus.CLOSED;
        closureReason = reason;
        closeSource = source;
        closedAt = at;
    }

    public void reopen() {
        status = ScheduleStatus.OPEN;
        closureReason = null;
        closeSource = null;
        closedAt = null;
    }

    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now(ClockConfig.TAIPEI);
    }
}
