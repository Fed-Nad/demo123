package com.sample.clinic_system.repository;

import com.sample.clinic_system.Entity.DoctorsWeeklySchedule;
import com.sample.clinic_system.enums.TimeSlot;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DoctorsWeeklyScheduleRepository extends JpaRepository<DoctorsWeeklySchedule, Long> {

    @Query("""
            select w from DoctorsWeeklySchedule w
            join fetch w.doctor d
            where w.active = true
              and d.active = true
              and w.effectiveFrom <= :endDate
              and (w.effectiveTo is null or w.effectiveTo >= :startDate)
            order by d.name, w.weekday, w.timeSlot
            """)
    List<DoctorsWeeklySchedule> findActiveOverlapping(@Param("startDate") LocalDate startDate,
                                                      @Param("endDate") LocalDate endDate);

    @Query("""
            select w from DoctorsWeeklySchedule w join fetch w.doctor d
            where (:doctorId is null or d.id = :doctorId)
            order by d.sortOrder, d.name, w.weekday, w.timeSlot, w.effectiveFrom
            """)
    List<DoctorsWeeklySchedule> findForAdmin(@Param("doctorId") Long doctorId);

    @Query("""
            select w from DoctorsWeeklySchedule w
            where w.doctor.id = :doctorId and w.weekday = :weekday and w.timeSlot = :timeSlot
              and w.active = true and (:excludeId is null or w.id <> :excludeId)
            """)
    List<DoctorsWeeklySchedule> findActiveSameSlot(@Param("doctorId") Long doctorId,
                                                   @Param("weekday") int weekday,
                                                   @Param("timeSlot") TimeSlot timeSlot,
                                                   @Param("excludeId") Long excludeId);
}
