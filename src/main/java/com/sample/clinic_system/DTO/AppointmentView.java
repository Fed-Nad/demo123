package com.sample.clinic_system.DTO;

import com.sample.clinic_system.enums.AppointmentStatus;
import com.sample.clinic_system.enums.ScheduleStatus;
import com.sample.clinic_system.enums.TimeSlot;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 對外-掛號資料：刻意不含電話、身分證字號、出生日期與醫師內部編號。
 */

public record AppointmentView(
        String appointmentId,
        String patientName,
        String doctorName,
        String doctorTitle,
        String department,
        LocalDate appointmentDate,
        TimeSlot timeSlot,
        LocalTime slotStartTime,
        LocalTime slotEndTime,
        Integer queueNumber,
        AppointmentStatus status,
        ScheduleStatus scheduleStatus,
        String closureReason,
        LocalDateTime cancelDeadline,
        boolean cancellable) {
}
