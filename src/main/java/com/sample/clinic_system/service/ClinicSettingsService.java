package com.sample.clinic_system.service;

import com.sample.clinic_system.Entity.ClinicSettings;
import com.sample.clinic_system.Entity.TimeSlotSetting;
import com.sample.clinic_system.enums.TimeSlot;
import com.sample.clinic_system.repository.ClinicSettingsRepository;
import com.sample.clinic_system.repository.TimeSlotSettingRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 讀取診所設定與時段設定，並判斷掛號／取消是否已過截止時間。 */
@Service
public class ClinicSettingsService {
    private final ClinicSettingsRepository settings;
    private final TimeSlotSettingRepository timeSlots;
    private final Clock clock;

    public ClinicSettingsService(ClinicSettingsRepository settings, TimeSlotSettingRepository timeSlots, Clock clock) {
        this.settings = settings;
        this.timeSlots = timeSlots;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ClinicSettings settings() {
        return settings.findById(ClinicSettings.SINGLETON_ID)
                .orElseThrow(() -> new IllegalStateException("clinic_settings 缺少設定資料"));
    }

    @Transactional(readOnly = true)
    public Map<TimeSlot, TimeSlotSetting> timeSlots() {
        Map<TimeSlot, TimeSlotSetting> map = new EnumMap<>(TimeSlot.class);
        timeSlots.findAll().forEach(s -> map.put(s.getTimeSlot(), s));
        if (map.size() != TimeSlot.values().length) {
            throw new IllegalStateException("time_slot_settings 缺少時段設定");
        }
        return map;
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    public LocalDateTime now() {
        return LocalDateTime.now(clock);
    }

    /** 某診次的掛號／取消截止時間：看診當天的 booking_cutoff。 */
    @Transactional(readOnly = true)
    public LocalDateTime cutoffOf(LocalDate date, TimeSlot slot) {
        return date.atTime(timeSlots().get(slot).getBookingCutoff());
    }

    public boolean isBeforeCutoff(LocalDateTime cutoff) {
        return now().isBefore(cutoff);
    }
}
