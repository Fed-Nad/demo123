package com.sample.clinic_system.DTO;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** 病患查詢或取消掛號時的身分驗證：姓名＋身分證字號＋出生日期(勿含個人資料)。 */
public record PatientIdentityRequest(
        @NotBlank @Size(max = 50) String name,
        @NotBlank @Size(max = 10) String nationalId,
        @NotNull LocalDate birthDate) {
}
