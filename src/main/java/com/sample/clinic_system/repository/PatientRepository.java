package com.sample.clinic_system.repository;

import com.sample.clinic_system.Entity.Patient;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PatientRepository extends JpaRepository<Patient, Long> {
    Optional<Patient> findByNationalIdHash(String hash);
}
