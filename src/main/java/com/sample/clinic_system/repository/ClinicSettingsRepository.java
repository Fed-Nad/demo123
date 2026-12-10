package com.sample.clinic_system.repository;

import com.sample.clinic_system.Entity.ClinicSettings;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ClinicSettingsRepository extends JpaRepository<ClinicSettings, Byte> {
}
