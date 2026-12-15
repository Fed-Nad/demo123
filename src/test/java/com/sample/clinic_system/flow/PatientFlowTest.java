package com.sample.clinic_system.flow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sample.clinic_system.DTO.AppointmentRequest;
import com.sample.clinic_system.Entity.Doctor;
import com.sample.clinic_system.Entity.DoctorSchedule;
import com.sample.clinic_system.enums.ContactMode;
import com.sample.clinic_system.enums.TimeSlot;
import com.sample.clinic_system.exception.BusinessException;
import com.sample.clinic_system.repository.PatientRepository;
import com.sample.clinic_system.security.RateLimitProperties;
import com.sample.clinic_system.service.AppointmentService;
import com.sample.clinic_system.service.CryptoService;
import com.sample.clinic_system.support.IntegrationTestBase;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

class PatientFlowTest extends IntegrationTestBase {
    private static final LocalDate DAY = LocalDate.of(2027, 3, 10); // 週三
    private static final String BIRTH = "1990-05-17";

    @Autowired AppointmentService appointmentService;
    @Autowired PatientRepository patients;
    @Autowired CryptoService crypto;
    @Autowired RateLimitProperties rateLimit;

    @Test
    void bookSearchAndCancel_withoutExposingPhoneOrNationalId() throws Exception {
        DoctorSchedule s = newSchedule(newDoctor(), DAY, TimeSlot.MORNING, 5);
        String id = nationalId();
        String name = uniqueName("王小明");

        MvcResult booked = mvc.perform(postJson("/appointments",
                        booking(s.getId(), patient(name, id, BIRTH, null, "0912-345-678"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.queueNumber").value(1))
                .andExpect(jsonPath("$.data.doctorTitle").value("主治醫師"))
                .andExpect(jsonPath("$.data.cancellable").value(true))
                .andReturn();
        String appointmentId = read(booked, "$.data.appointmentId");

        MvcResult search = mvc.perform(postJson("/appointments/search", identity(name, id, BIRTH)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].appointmentId").value(appointmentId))
                .andReturn();
        String body = search.getResponse().getContentAsString();
        assertThat(body).doesNotContain("0912345678", id, "contact", "nationalId", "birth", "doctorId");

        mvc.perform(postJson("/appointments/" + appointmentId + "/cancel", identity(name, id, "1990-05-18")))
                .andExpect(status().isNotFound());
        mvc.perform(postJson("/appointments/" + appointmentId + "/cancel", identity(name, id, BIRTH)))
                .andExpect(status().isOk());
        mvc.perform(postJson("/appointments/" + appointmentId + "/cancel", identity(name, id, BIRTH)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_CANCELLED"));
        mvc.perform(postJson("/appointments/search", identity(name, id, BIRTH)))
                .andExpect(jsonPath("$.data.length()").value(0));
        assertThat(schedules.findById(s.getId()).orElseThrow().getBookedCount()).isZero();
    }

    @Test
    void firstBookingRequiresValidMobile() throws Exception {
        DoctorSchedule s = newSchedule(newDoctor(), DAY, TimeSlot.MORNING, 5);
        String id = nationalId();
        mvc.perform(postJson("/appointments", booking(s.getId(), patient("林小華", id, BIRTH, "KEEP", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CONTACT_REQUIRED"));
        mvc.perform(postJson("/appointments", booking(s.getId(), patient("林小華", id, BIRTH, null, "02-12345678"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CONTACT"));
        mvc.perform(postJson("/appointments", booking(s.getId(), patient("林小華", "A123456788", BIRTH, null, "0911111111"))))
                .andExpect(jsonPath("$.code").value("INVALID_NATIONAL_ID"));
        mvc.perform(postJson("/appointments", booking(s.getId(), patient("林小華", id, "2999-01-01", null, "0911111111"))))
                .andExpect(jsonPath("$.code").value("INVALID_BIRTH_DATE"));
    }

    @Test
    void existingPatientCanKeepOrUpdatePhone() throws Exception {
        Doctor doctor = newDoctor();
        DoctorSchedule s1 = newSchedule(doctor, DAY, TimeSlot.MORNING, 5);
        DoctorSchedule s2 = newSchedule(doctor, DAY, TimeSlot.AFTERNOON, 5);
        DoctorSchedule s3 = newSchedule(doctor, DAY, TimeSlot.EVENING, 5);
        String id = nationalId();
        String name = uniqueName("陳大文");

        mvc.perform(postJson("/appointments", booking(s1.getId(), patient(name, id, BIRTH, null, "0911000111"))))
                .andExpect(status().isOk());
        // 沿用：不需輸入電話，原電話不變
        mvc.perform(postJson("/appointments", booking(s2.getId(), patient(name, id, BIRTH, "KEEP", null))))
                .andExpect(status().isOk());
        assertThat(patients.findByNationalIdHash(crypto.hash(id)).orElseThrow().getContact()).isEqualTo("0911000111");
        // 更新但沒填號碼
        mvc.perform(postJson("/appointments", booking(s3.getId(), patient(name, id, BIRTH, "UPDATE", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CONTACT_REQUIRED"));
        mvc.perform(postJson("/appointments", booking(s3.getId(), patient(name, id, BIRTH, "UPDATE", "0922333444"))))
                .andExpect(status().isOk());
        assertThat(patients.findByNationalIdHash(crypto.hash(id)).orElseThrow().getContact()).isEqualTo("0922333444");
    }

    @Test
    void identityMustMatchNameAndBirthDate() throws Exception {
        Doctor doctor = newDoctor();
        DoctorSchedule s1 = newSchedule(doctor, DAY, TimeSlot.MORNING, 5);
        DoctorSchedule s2 = newSchedule(doctor, DAY, TimeSlot.AFTERNOON, 5);
        String id = nationalId();
        String name = uniqueName("張美玲");
        mvc.perform(postJson("/appointments", booking(s1.getId(), patient(name, id, BIRTH, null, "0911222333"))))
                .andExpect(status().isOk());

        mvc.perform(postJson("/appointments", booking(s2.getId(), patient(name, id, "1991-01-01", "KEEP", null))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PATIENT_IDENTITY_MISMATCH"));
        mvc.perform(postJson("/appointments", booking(s2.getId(), patient("別人", id, BIRTH, "KEEP", null))))
                .andExpect(jsonPath("$.code").value("PATIENT_IDENTITY_MISMATCH"));
        mvc.perform(postJson("/appointments/search", identity(name, id, "1991-01-01")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(postJson("/appointments", booking(s1.getId(), patient(name, id, BIRTH, "KEEP", null))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_APPOINTMENT"));
    }

    @Test
    void bookingAndCancellationCutoffs() throws Exception {
        Doctor doctor = newDoctor();
        DoctorSchedule morning = newSchedule(doctor, DAY, TimeSlot.MORNING, 5);
        DoctorSchedule afternoon = newSchedule(doctor, DAY, TimeSlot.AFTERNOON, 5);
        DoctorSchedule evening = newSchedule(doctor, DAY, TimeSlot.EVENING, 5);
        String id = nationalId();
        String name = uniqueName("截止測試");

        clock.set(DAY.atTime(7, 59));
        MvcResult m = mvc.perform(postJson("/appointments", booking(morning.getId(), patient(name, id, BIRTH, null, "0933000111"))))
                .andExpect(status().isOk()).andReturn();
        String morningAppointment = read(m, "$.data.appointmentId");
        MvcResult a = mvc.perform(postJson("/appointments", booking(afternoon.getId(), patient(name, id, BIRTH, "KEEP", null))))
                .andExpect(status().isOk()).andReturn();
        String afternoonAppointment = read(a, "$.data.appointmentId");

        clock.set(DAY.atTime(8, 0));
        mvc.perform(postJson("/appointments", booking(morning.getId(), patient(uniqueName("晚到"), nationalId(), BIRTH, null, "0933000222"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BOOKING_CLOSED"));
        mvc.perform(postJson("/appointments/" + morningAppointment + "/cancel", identity(name, id, BIRTH)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANCEL_CLOSED"));
        mvc.perform(get("/schedules/{id}/availability", morning.getId()))
                .andExpect(jsonPath("$.data.available").value(false));

        clock.set(DAY.atTime(11, 59));
        mvc.perform(postJson("/appointments/" + afternoonAppointment + "/cancel", identity(name, id, BIRTH)))
                .andExpect(status().isOk());
        clock.set(DAY.atTime(12, 0));
        mvc.perform(postJson("/appointments", booking(afternoon.getId(), patient(name, id, BIRTH, "KEEP", null))))
                .andExpect(jsonPath("$.code").value("BOOKING_CLOSED"));

        clock.set(DAY.atTime(17, 29));
        mvc.perform(postJson("/appointments", booking(evening.getId(), patient(name, id, BIRTH, "KEEP", null))))
                .andExpect(status().isOk());
        clock.set(DAY.atTime(17, 30));
        mvc.perform(postJson("/appointments", booking(evening.getId(), patient(uniqueName("晚到"), nationalId(), BIRTH, null, "0933000333"))))
                .andExpect(jsonPath("$.code").value("BOOKING_CLOSED"));
        // 當天三個時段都已截止，可掛號日期不再列出這一天
        String dates = mvc.perform(get("/schedules/dates?month=2027-03")).andReturn().getResponse().getContentAsString();
        assertThat(dates).doesNotContain("\"" + DAY + "\"");

        // 截止後管理者仍可代為取消（例如病患當天來電）
        mvc.perform(adminJson(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/admin/appointments/" + morningAppointment + "/cancel"), admin(), null))
                .andExpect(status().isOk());
    }

    @Test
    void concurrentBookingsNeverExceedCapacity() throws Exception {
        DoctorSchedule s = newSchedule(newDoctor(), DAY, TimeSlot.MORNING, 3);
        ExecutorService pool = Executors.newFixedThreadPool(12);
        List<Future<String>> results = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            String name = uniqueName("併發");
            String id = nationalId();
            results.add(pool.submit(() -> {
                try {
                    var request = new AppointmentRequest(s.getId(), new AppointmentRequest.PatientInput(
                            name, id, LocalDate.parse(BIRTH), ContactMode.KEEP, "0900000000"));
                    return "OK:" + appointmentService.create(request).queueNumber();
                } catch (BusinessException e) {
                    return e.getCode();
                }
            }));
        }
        List<String> outcomes = new ArrayList<>();
        for (Future<String> f : results) {
            outcomes.add(f.get());
        }
        pool.shutdown();
        assertThat(outcomes.stream().filter(o -> o.startsWith("OK")).sorted().toList())
                .containsExactly("OK:1", "OK:2", "OK:3");
        assertThat(outcomes.stream().filter("APPOINTMENT_FULL"::equals).count()).isEqualTo(9);
        assertThat(schedules.findById(s.getId()).orElseThrow().getBookedCount()).isEqualTo(3);
    }

    @Test
    void publicDoctorListHidesInternalIdAndInactiveDoctors() throws Exception {
        Doctor active = newDoctor();
        Doctor inactive = newDoctor();
        inactive.setActive(false);
        doctors.saveAndFlush(inactive);
        MvcResult r = mvc.perform(get("/doctors")).andExpect(status().isOk()).andReturn();
        String body = r.getResponse().getContentAsString();
        assertThat(body).contains(active.getName()).doesNotContain(inactive.getName()).doesNotContain("\"id\"");
    }

    @Test
    void closedScheduleCannotBeBooked() throws Exception {
        DoctorSchedule s = newSchedule(newDoctor(), DAY, TimeSlot.MORNING, 5);
        s.close("醫師請假", com.sample.clinic_system.enums.CloseSource.ADMIN, LocalDateTime.now());
        schedules.saveAndFlush(s);
        mvc.perform(postJson("/appointments", booking(s.getId(), patient("王一", nationalId(), BIRTH, null, "0911111111"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SCHEDULE_CLOSED"));
    }

    @Test
    void publicWriteEndpointsAreRateLimited() throws Exception {
        int original = rateLimit.getPublicWritePerMinute();
        rateLimit.setPublicWritePerMinute(3);
        try {
            for (int i = 0; i < 3; i++) {
                mvc.perform(postJson("/appointments/search", identity("某人", nationalId(), BIRTH)))
                        .andExpect(status().isOk());
            }
            mvc.perform(postJson("/appointments/search", identity("某人", nationalId(), BIRTH)))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
            // 公開查詢（GET）不受寫入限制影響
            mvc.perform(get("/doctors")).andExpect(status().isOk());
        } finally {
            rateLimit.setPublicWritePerMinute(original);
            rateLimitFilter.reset();
        }
    }
}
