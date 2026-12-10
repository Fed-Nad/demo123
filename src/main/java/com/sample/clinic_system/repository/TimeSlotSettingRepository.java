package com.sample.clinic_system.repository;

import com.sample.clinic_system.Entity.TimeSlotSetting;
import com.sample.clinic_system.enums.TimeSlot;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TimeSlotSettingRepository extends JpaRepository<TimeSlotSetting, TimeSlot> {
}
