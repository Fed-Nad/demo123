package com.sample.clinic_system.repository;

import com.sample.clinic_system.Entity.Holiday;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface HolidayRepository extends JpaRepository<Holiday, Long> {
    List<Holiday> findByHolidayTypeInAndHolidayDateBetween(
            Collection<Holiday.Type> types, LocalDate startDate, LocalDate endDate);

    List<Holiday> findByHolidayDateBetweenOrderByHolidayDate(LocalDate startDate, LocalDate endDate);

    Optional<Holiday> findByHolidayDate(LocalDate date);
}
