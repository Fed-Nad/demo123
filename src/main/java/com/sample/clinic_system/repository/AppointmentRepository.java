package com.sample.clinic_system.repository;

import com.sample.clinic_system.Entity.Appointment;
import com.sample.clinic_system.enums.AppointmentStatus;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AppointmentRepository extends JpaRepository<Appointment, Long> {
    boolean existsByPatientIdAndDoctorScheduleIdAndStatus(Long patientId, Long scheduleId, AppointmentStatus status);
    boolean existsByDoctorScheduleId(Long scheduleId);

    // 只讀取schedule id，避免Appointment Entity 提前匯入Persistence Context(變成舊資料)
    @Query("select a.doctorSchedule.id from Appointment a where a.appointmentId = :appointmentId")
    Optional<Long> findScheduleIdByAppointmentId(@Param("appointmentId") String appointmentId);

    /** 鎖定 appointment (SELECT ... FOR UPDATE:回傳較新的資料)。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from Appointment a join fetch a.patient where a.appointmentId = :appointmentId")
    Optional<Appointment> findByAppointmentIdForUpdate(@Param("appointmentId") String appointmentId);

    @Query("""
            select a from Appointment a
            join fetch a.doctorSchedule s
            join fetch a.doctor
            where a.patient.id = :patientId
              and a.status = com.sample.clinic_system.enums.AppointmentStatus.BOOKED
              and s.scheduleDate >= :fromDate
            order by s.scheduleDate, s.timeSlot
            """)
    List<Appointment> findActiveByPatient(@Param("patientId") Long patientId, @Param("fromDate") LocalDate fromDate);

    @Query("""
            select a from Appointment a
            join fetch a.patient
            where a.doctorSchedule.id = :scheduleId
            order by a.queueNumber asc
            """)
    List<Appointment> findByDoctorScheduleIdWithPatientOrderByQueueNumberAsc(@Param("scheduleId") Long scheduleId);

    @Query("""
            select a from Appointment a
            join fetch a.patient
            where a.doctorSchedule.id = :scheduleId
              and a.status = com.sample.clinic_system.enums.AppointmentStatus.BOOKED
            order by a.queueNumber asc
            """)
    List<Appointment> findBookedByScheduleId(@Param("scheduleId") Long scheduleId);


    // 管理端掛號搜尋(條件為 null 時不篩選)。
    @Query("""
            select a from Appointment a
            join fetch a.patient p
            join fetch a.doctorSchedule s
            join fetch a.doctor d
            where s.scheduleDate between :fromDate and :toDate
              and (:patientName is null or p.name = :patientName)
              and (:contact is null or p.contact = :contact)
              and (:status is null or a.status = :status)
              and (:doctorId is null or d.id = :doctorId)
            order by s.scheduleDate, s.timeSlot, d.name, a.queueNumber
            """)
    List<Appointment> searchForAdmin(@Param("fromDate") LocalDate fromDate,
                                     @Param("toDate") LocalDate toDate,
                                     @Param("patientName") String patientName,
                                     @Param("contact") String contact,
                                     @Param("status") AppointmentStatus status,
                                     @Param("doctorId") Long doctorId,
                                     org.springframework.data.domain.Limit limit);
}
