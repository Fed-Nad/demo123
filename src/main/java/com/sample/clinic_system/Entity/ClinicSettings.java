package com.sample.clinic_system.Entity;

import com.sample.clinic_system.config.ClockConfig;
import jakarta.persistence.*;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** 診所設定，只有一列（id = 1）。 */
@Entity
@Table(name = "clinic_settings")
@Getter
@Setter
@NoArgsConstructor
public class ClinicSettings {
    public static final byte SINGLETON_ID = 1;

    @Id
    private Byte id = SINGLETON_ID;

    @Column(nullable = false, length = 100)
    private String clinicName;

    // 逗號分隔，1=週一 … 7=週日。
    @Column(nullable = false, length = 20)
    private String openWeekdays;

    @Column(nullable = false)
    private int weeksAhead;

    @Column(nullable = false)
    private int defaultCapacity;

    @Column(nullable = false)
    private int maxCapacity;

    @Column(nullable = false)
    private boolean setupCompleted;

    private LocalDateTime updatedAt;

    public Set<DayOfWeek> openDays() {
        if (openWeekdays == null || openWeekdays.isBlank()) {
            return EnumSet.noneOf(DayOfWeek.class);
        }
        return Arrays.stream(openWeekdays.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> DayOfWeek.of(Integer.parseInt(s)))
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(DayOfWeek.class)));
    }

    public void setOpenDays(Collection<Integer> weekdays) {
        openWeekdays = weekdays.stream().distinct().sorted()
                .map(String::valueOf).collect(Collectors.joining(","));
    }

    @PreUpdate
    void touch() {
        updatedAt = LocalDateTime.now(ClockConfig.TAIPEI);
    }
}
