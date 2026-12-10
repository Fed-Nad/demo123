package com.sample.clinic_system.controller;

import com.sample.clinic_system.DTO.ApiResponse;
import com.sample.clinic_system.Entity.ClinicSettings;
import com.sample.clinic_system.enums.TimeSlot;
import com.sample.clinic_system.service.ClinicSettingsService;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 診間時段設定。 */
@RestController
@RequestMapping("/clinic")
public class ClinicController {
    private final ClinicSettingsService clinic;

    public ClinicController(ClinicSettingsService clinic) {
        this.clinic = clinic;
    }

    //診間的時段資訊
    public record SlotInfo(TimeSlot timeSlot, LocalTime startTime, LocalTime endTime, LocalTime bookingCutoff) {
    }

    public record ClinicInfo(String clinicName, List<DayOfWeek> openWeekdays, List<SlotInfo> timeSlots) {
    }

    @GetMapping("/info")
    public ApiResponse<ClinicInfo> info() {
        ClinicSettings s = clinic.settings();
        List<SlotInfo> slots = clinic.timeSlots().values().stream()
                .map(t -> new SlotInfo(t.getTimeSlot(), t.getStartTime(), t.getEndTime(), t.getBookingCutoff()))
                .toList();
        return ApiResponse.ok(new ClinicInfo(s.getClinicName(), s.openDays().stream().sorted().toList(), slots));
    }
}
