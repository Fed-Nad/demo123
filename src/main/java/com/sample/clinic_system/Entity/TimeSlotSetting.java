package com.sample.clinic_system.Entity;

import com.sample.clinic_system.config.ClockConfig;
import com.sample.clinic_system.enums.TimeSlot;
import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.LocalTime;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 各時段的看診時間與當天掛號／取消截止時間。 */
@Entity
@Table(name = "time_slot_settings")
@Getter
@Setter
@NoArgsConstructor
public class TimeSlotSetting {
    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "time_slot", length = 20)
    private TimeSlot timeSlot;

    @Column(nullable = false)
    private LocalTime startTime;

    @Column(nullable = false)
    private LocalTime endTime;

    @Column(nullable = false)
    private LocalTime bookingCutoff;

    private LocalDateTime updatedAt;

    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now(ClockConfig.TAIPEI);
    }
}
