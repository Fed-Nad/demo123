package com.sample.clinic_system.DTO.admin;

import com.sample.clinic_system.DTO.ScheduleAppointmentView;
import com.sample.clinic_system.DTO.SchedulePlan;
import com.sample.clinic_system.Entity.Holiday;
import com.sample.clinic_system.enums.CloseSource;
import com.sample.clinic_system.enums.ScheduleSource;
import com.sample.clinic_system.enums.ScheduleStatus;
import com.sample.clinic_system.enums.TimeSlot;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

/** 管理端 API 的請求與回應格式。 */
public final class AdminDtos {
    private AdminDtos() {
    }

    // 登入與帳號
    public record LoginRequest(@NotBlank @Size(max = 50) String username, @NotBlank @Size(max = 72) String password) {}
    public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword) {}
    public record MeView(String username, boolean owner, boolean mustChangePassword, boolean setupCompleted,
                         String clinicName, String csrfToken) {}
    public record AdminUserView(Long id, String username, boolean owner, boolean mustChangePassword,
                                LocalDateTime lastLoginAt,
                                boolean locked, LocalDateTime createdAt) {}
    public record CreateAdminUserRequest(@NotBlank @Size(max = 50) @Pattern(regexp = "^[A-Za-z0-9._-]+$",
            message = "只能使用英文字母、數字與 . _ -") String username, @NotBlank String password) {}

    //  醫師
    public record DoctorRequest(
            @NotBlank @Size(max = 50) String name,
            @Size(max = 50) String title,
            @Size(max = 100) String department,
            @Size(max = 255) String specialty,
            @Size(max = 2000) String intro,
            @Min(0) @Max(9999) Integer sortOrder) {}
    public record DoctorView(Long id, String name, String title, String department, String specialty,
                             String intro, int sortOrder, boolean active) {}
    public record ActiveRequest(@NotNull Boolean active) {}

    /** 停用醫師的結果：被關閉的未來診次與受影響病患（供電話通知）。 */
    public record DoctorActiveResult(DoctorView doctor, List<ClosedScheduleView> closedSchedules,
                                     SchedulePlan plan) {
    }

    // 週班表
    public record WeeklyScheduleRequest(
            @NotNull Long doctorId,
            @NotNull @Min(1) @Max(7) Integer weekday,
            @NotNull TimeSlot timeSlot,
            @Min(1) Integer capacity,
            @NotNull LocalDate effectiveFrom,
            LocalDate effectiveTo) {
    }
    public record WeeklyScheduleView(Long id, Long doctorId, String doctorName, int weekday, TimeSlot timeSlot,
                                     int capacity, LocalDate effectiveFrom, LocalDate effectiveTo, boolean active) {}

    /** dryRun = true 時班表變更不會寫入，plan 為預覽。 */
    public record WeeklyScheduleResult(boolean dryRun, WeeklyScheduleView weeklySchedule, SchedulePlan plan) {}

    // 假日
    public record HolidayRequest(@NotNull LocalDate date, @NotBlank @Size(max = 100) String name,
                                 @NotNull Holiday.Type type) {
    }

    public record HolidayView(Long id, LocalDate date, String name, Holiday.Type type) {}
    public record HolidayResult(HolidayView holiday, List<ClosedScheduleView> closedSchedules, SchedulePlan plan) {}

    // 診次
    public record CreateScheduleRequest(@NotNull Long doctorId, @NotNull LocalDate scheduleDate,
                                        @NotNull TimeSlot timeSlot, @Min(1) Integer capacity) {}
    public record CloseScheduleRequest(@Size(max = 255) String reason) {}
    public record CapacityRequest(@NotNull @Min(1) Integer capacity) {}
    public record AdminScheduleView(Long id, Long doctorId, String doctorName, LocalDate date, TimeSlot timeSlot,
                                    ScheduleSource source, int capacity, int bookedCount, int remainingCount,
                                    ScheduleStatus status, String closureReason, CloseSource closeSource,
                                    LocalDateTime closedAt) {}
    /** 停診的診次與該診仍有效的掛號名單（含聯絡電話），供櫃台電話通知。 */
    public record ClosedScheduleView(AdminScheduleView schedule, List<ScheduleAppointmentView> appointments) {}
    public record AdminAppointmentView(String appointmentId, LocalDate date, TimeSlot timeSlot, Long scheduleId,
                                       String doctorName, Integer queueNumber, String patientName,
                                       String patientContact,
                                       com.sample.clinic_system.enums.AppointmentStatus status,
                                       LocalDateTime createdAt, LocalDateTime cancelledAt,
                                       com.sample.clinic_system.enums.CancelledBy cancelledBy) {}

    // 診別時間設定
    public record TimeSlotRequest(@NotNull TimeSlot timeSlot, @NotNull LocalTime startTime,
                                  @NotNull LocalTime endTime, @NotNull LocalTime bookingCutoff) {}
    public record SettingsRequest(
            @NotBlank @Size(max = 100) String clinicName,
            @NotEmpty List<@Min(1) @Max(7) Integer> openWeekdays,
            @NotNull @Min(1) @Max(26) Integer weeksAhead,
            @NotNull @Min(1) Integer defaultCapacity,
            @NotNull @Min(1) @Max(500) Integer maxCapacity,
            @NotNull @Size(min = 3, max = 3) List<@Valid TimeSlotRequest> timeSlots) {}
    public record SettingsView(String clinicName, List<Integer> openWeekdays, int weeksAhead, int defaultCapacity,
                               int maxCapacity, boolean setupCompleted, List<TimeSlotRequest> timeSlots) {}
    public record SettingsResult(boolean dryRun, SettingsView settings, SchedulePlan plan) {}
    public record AuditLogView(Long id, String username, String action, String targetType, String targetId,
                               String detail, LocalDateTime createdAt) {}
}
