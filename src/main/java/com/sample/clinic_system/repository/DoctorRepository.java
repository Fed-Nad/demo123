package com.sample.clinic_system.repository;

import com.sample.clinic_system.Entity.Doctor;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DoctorRepository extends JpaRepository<Doctor, Long> {
    @Query("select d from Doctor d where d.active = true order by d.sortOrder, d.name")
    List<Doctor> findActiveOrdered();

    @Query("select d from Doctor d order by d.active desc, d.sortOrder, d.name")
    List<Doctor> findAllOrdered();
}
