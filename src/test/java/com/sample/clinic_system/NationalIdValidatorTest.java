package com.sample.clinic_system;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sample.clinic_system.exception.BusinessException;
import com.sample.clinic_system.service.NationalIdValidator;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class NationalIdValidatorTest {

    @Test
    void validatesTaiwanNationalIdChecksum() {
        assertThat(NationalIdValidator.isValid("A123456789")).isTrue();
        assertThat(NationalIdValidator.isValid("A123456788")).isFalse();
        assertThat(NationalIdValidator.isValid("A323456789")).isFalse();
        assertThat(NationalIdValidator.normalize(" a123456789 ")).isEqualTo("A123456789");
    }

    @Test
    void normalizesMobileNumbers() {
        assertThat(NationalIdValidator.normalizeMobile("0912-345 678")).isEqualTo("0912345678");
        assertThatThrownBy(() -> NationalIdValidator.normalizeMobile("02-12345678"))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsFutureOrAncientBirthDates() {
        LocalDate today = LocalDate.of(2027, 3, 8);
        NationalIdValidator.checkBirthDate(LocalDate.of(1990, 1, 1), today);
        assertThatThrownBy(() -> NationalIdValidator.checkBirthDate(today.plusDays(1), today))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> NationalIdValidator.checkBirthDate(LocalDate.of(1899, 12, 31), today))
                .isInstanceOf(BusinessException.class);
    }
}
