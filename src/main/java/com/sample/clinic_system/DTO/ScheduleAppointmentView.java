package com.sample.clinic_system.DTO;

import com.sample.clinic_system.enums.AppointmentStatus;
import com.sample.clinic_system.enums.CancelledBy;
import java.time.LocalDateTime;

public record ScheduleAppointmentView(
        String appointmentId,
        String patientName,
        String patientContact,
        Integer queueNumber,
        AppointmentStatus status,
        LocalDateTime cancelledAt,
        CancelledBy cancelledBy) {
}
