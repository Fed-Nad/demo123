package com.sample.clinic_system.repository;

import com.sample.clinic_system.Entity.DoctorSchedule;
import com.sample.clinic_system.enums.ScheduleStatus;
import com.sample.clinic_system.enums.TimeSlot;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.hibernate.Hibernate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface DoctorScheduleRepository extends JpaRepository<DoctorSchedule, Long> {

    /**只有 uk(醫師,日期,時段) 不存在時才會自動生成診別 */
    @Modifying
    @Query(value = """
            INSERT INTO doctor_schedules
                (doctor_id, schedule_date, time_slot, source, capacity, booked_count,
                 next_queue_number, status, closure_reason, close_source, closed_at)
            VALUES
                (:doctorId, :scheduleDate, :timeSlot, 'AUTO', :capacity, 0, 1,
                 'OPEN', NULL, NULL, NULL)
            ON DUPLICATE KEY UPDATE id = id
            """, nativeQuery = true)
    int insertIfAbsent(@Param("doctorId") Long doctorId,
                       @Param("scheduleDate") LocalDate scheduleDate,
                       @Param("timeSlot") String timeSlot,
                       @Param("capacity") int capacity);


    /** 悲觀鎖(from JPA / Hibernate) */
    // 鎖定某日之後的所有診次
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from DoctorSchedule s join fetch s.doctor where s.id = :id")
    Optional<DoctorSchedule> findByIdForUpdate(@Param("id") Long id);

    @Query("select s from DoctorSchedule s join fetch s.doctor where s.id = :id")
    Optional<DoctorSchedule> findWithDoctor(@Param("id") Long id);

    @Query("""
            select s from DoctorSchedule s join fetch s.doctor
            where s.scheduleDate between :start and :end and s.status = 'OPEN'
            order by s.scheduleDate
            """)
    List<DoctorSchedule> findOpenBetween(@Param("start") LocalDate start, @Param("end") LocalDate end);

    @Query("""
            select s from DoctorSchedule s join fetch s.doctor d
            where s.scheduleDate = :date and s.timeSlot = :slot and s.status = 'OPEN' and d.active = true
            order by d.sortOrder, d.name
            """)
    List<DoctorSchedule> findOpenByDateAndSlot(@Param("date") LocalDate date, @Param("slot") TimeSlot slot);

    // 排班對帳用：讀取某日起所有診次（預覽，不鎖定）。
    @Query("select s from DoctorSchedule s join fetch s.doctor where s.scheduleDate >= :from")
    List<DoctorSchedule> findFrom(@Param("from") LocalDate from);


    // 排班對帳用：套用變更時鎖定某日起所有診次，避免與掛號同時修改。
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from DoctorSchedule s join fetch s.doctor where s.scheduleDate >= :from")
    List<DoctorSchedule> findFromForUpdate(@Param("from") LocalDate from);

    // (排班) 依日期鎖住當天已開放且可預約的診次 -> 假日或臨時原因導致的當日不看診
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from DoctorSchedule s join fetch s.doctor where s.scheduleDate = :date and s.status = 'OPEN'")
    List<DoctorSchedule> findOpenOnDateForUpdate(@Param("date") LocalDate date);

    /** 鎖定 某醫師未來有開放預約診次 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select s from DoctorSchedule s join fetch s.doctor d
            where d.id = :doctorId and s.scheduleDate >= :from and s.status = 'OPEN'
            """)
    List<DoctorSchedule> findOpenByDoctorFromForUpdate(@Param("doctorId") Long doctorId, @Param("from") LocalDate from);

    // 管理端診次清單；條件為 null 時不篩選。
    @Query("""
            select s from DoctorSchedule s join fetch s.doctor d
            where s.scheduleDate between :fromDate and :toDate
              and (:doctorId is null or d.id = :doctorId)
              and (:status is null or s.status = :status)
            order by s.scheduleDate, s.timeSlot, d.sortOrder, d.name
            """)
    List<DoctorSchedule> searchForAdmin(@Param("fromDate") LocalDate fromDate,
                                        @Param("toDate") LocalDate toDate,
                                        @Param("doctorId") Long doctorId,
                                        @Param("status") ScheduleStatus status);
}
