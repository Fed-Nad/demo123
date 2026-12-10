package com.sample.clinic_system.controller.admin;

import com.sample.clinic_system.DTO.ApiResponse;
import com.sample.clinic_system.DTO.admin.AdminDtos.AdminAppointmentView;
import com.sample.clinic_system.enums.AppointmentStatus;
import com.sample.clinic_system.service.AppointmentService;
import com.sample.clinic_system.service.admin.ScheduleAdminService;
import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/appointments")
public class AdminAppointmentController {
    private final ScheduleAdminService schedules;
    private final AppointmentService appointments;

    public AdminAppointmentController(ScheduleAdminService schedules, AppointmentService appointments) {
        this.schedules = schedules;
        this.appointments = appointments;
    }

    /** 依看診日期區間、病患姓名、電話、狀態、醫師搜尋看診資料。 */
    @GetMapping
    public ApiResponse<List<AdminAppointmentView>> search(@RequestParam(required = false) LocalDate from,
                                                          @RequestParam(required = false) LocalDate to,
                                                          @RequestParam(required = false) String patientName,
                                                          @RequestParam(required = false) String contact,
                                                          @RequestParam(required = false) AppointmentStatus status,
                                                          @RequestParam(required = false) Long doctorId) {
        return ApiResponse.ok(schedules.searchAppointments(from, to, patientName, contact, status, doctorId));
    }

    /** 代病患取消(cancelledBy = ADMIN)。 */
    @PostMapping("/{appointmentId}/cancel")
    public ApiResponse<Void> cancel(@PathVariable String appointmentId) {
        appointments.cancelByAdmin(appointmentId);
        return ApiResponse.ok("已取消掛號", null);
    }
}
