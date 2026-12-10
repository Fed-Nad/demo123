package com.sample.clinic_system.DTO;

import com.sample.clinic_system.enums.ContactMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;


public record AppointmentRequest(
        @NotNull Long doctorScheduleId,
        @Valid @NotNull PatientInput patient) {

    public record PatientInput(
            @NotBlank @Size(max = 50) String name,
            @NotBlank @Size(max = 10) String nationalId,
            @NotNull LocalDate birthDate,
            ContactMode contactMode,
            @Size(max = 20) String contact) {
    }
}
