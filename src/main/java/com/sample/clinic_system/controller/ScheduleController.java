package com.sample.clinic_system.controller;

import com.sample.clinic_system.DTO.ApiResponse;
import com.sample.clinic_system.Entity.DoctorSchedule;
import com.sample.clinic_system.Entity.TimeSlotSetting;
import com.sample.clinic_system.enums.ScheduleStatus;
import com.sample.clinic_system.enums.TimeSlot;
import com.sample.clinic_system.exception.BusinessException;
import com.sample.clinic_system.repository.DoctorScheduleRepository;
import com.sample.clinic_system.service.ClinicSettingsService;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

/** 公開門診查詢：可掛號日期、某日某時段的醫師與名額、單一診次狀態。 */
@RestController
@RequestMapping("/schedules")
public class ScheduleController {
    private final DoctorScheduleRepository schedules;
    private final ClinicSettingsService clinic;

    public ScheduleController(DoctorScheduleRepository schedules, ClinicSettingsService clinic) {
        this.schedules = schedules;
        this.clinic = clinic;
    }

    public record DateView(LocalDate date, DayOfWeek weekday) {
    }

    public record SlotView(Long scheduleId, String doctorName, String doctorTitle, String department,
                           LocalDate date, TimeSlot timeSlot, int capacity, int bookedCount, int remainingCount,
                           ScheduleStatus status, String closureReason, LocalDateTime bookingDeadline,
                           boolean available) {
    }

    /** 某月份中，今天以後有開放門診的日期。 */
    @GetMapping("/dates")
    @Transactional(readOnly = true)
    public ApiResponse<List<DateView>> dates(@RequestParam YearMonth month) {
        LocalDate today = clinic.today();
        LocalDate start = month.atDay(1).isBefore(today) ? today : month.atDay(1);
        LocalDate end = month.atEndOfMonth();
        if (start.isAfter(end)) {
            return ApiResponse.ok(List.of());
        }
        Map<TimeSlot, TimeSlotSetting> slots = clinic.timeSlots();
        return ApiResponse.ok(schedules.findOpenBetween(start, end).stream()
                .filter(s -> s.getDoctor().isActive())
                .filter(s -> clinic.isBeforeCutoff(
                        s.getScheduleDate().atTime(slots.get(s.getTimeSlot()).getBookingCutoff())))
                .map(DoctorSchedule::getScheduleDate)
                .distinct()
                .map(d -> new DateView(d, d.getDayOfWeek()))
                .toList());
    }

    @GetMapping("/doctors")
    @Transactional(readOnly = true)
    public ApiResponse<List<SlotView>> doctors(@RequestParam LocalDate date, @RequestParam TimeSlot timeSlot) {
        Map<TimeSlot, TimeSlotSetting> slots = clinic.timeSlots();
        return ApiResponse.ok(schedules.findOpenByDateAndSlot(date, timeSlot).stream()
                .map(s -> view(s, slots))
                .toList());
    }

    @GetMapping("/{id}/availability")
    @Transactional(readOnly = true)
    public ApiResponse<SlotView> availability(@PathVariable Long id) {
        DoctorSchedule s = schedules.findWithDoctor(id)
                .orElseThrow(() -> BusinessException.notFound("找不到該診次"));
        return ApiResponse.ok(view(s, clinic.timeSlots()));
    }

    private SlotView view(DoctorSchedule s, Map<TimeSlot, TimeSlotSetting> slots) {
        LocalDateTime deadline = s.getScheduleDate().atTime(slots.get(s.getTimeSlot()).getBookingCutoff());
        boolean available = s.getStatus() == ScheduleStatus.OPEN
                && s.getDoctor().isActive()
                && s.getRemainingCount() > 0
                && clinic.isBeforeCutoff(deadline);
        return new SlotView(s.getId(), s.getDoctor().getName(), s.getDoctor().getTitle(),
                s.getDoctor().getDepartment(), s.getScheduleDate(), s.getTimeSlot(), s.getCapacity(),
                s.getBookedCount(), s.getRemainingCount(), s.getStatus(),
                s.getStatus() == ScheduleStatus.CLOSED ? s.getClosureReason() : null, deadline, available);
    }
}
