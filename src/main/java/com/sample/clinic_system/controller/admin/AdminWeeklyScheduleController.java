package com.sample.clinic_system.controller.admin;

import com.sample.clinic_system.DTO.ApiResponse;
import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.service.admin.WeeklyScheduleAdminService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.*;

/** 週班表。加上 ?dryRun=true 先取得排班變化預覽（不寫入），確認後再不帶 dryRun 送出。 */
@RestController
@RequestMapping("/admin/weekly-schedules")
public class AdminWeeklyScheduleController {
    private final WeeklyScheduleAdminService service;

    public AdminWeeklyScheduleController(WeeklyScheduleAdminService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<WeeklyScheduleView>> list(@RequestParam(required = false) Long doctorId) {
        return ApiResponse.ok(service.list(doctorId));
    }

    @PostMapping
    public ApiResponse<WeeklyScheduleResult> create(@Valid @RequestBody WeeklyScheduleRequest request,
                                                    @RequestParam(defaultValue = "false") boolean dryRun) {
        return ApiResponse.ok(dryRun ? "預覽" : "週班表已建立", service.create(request, dryRun));
    }

    @PutMapping("/{id}")
    public ApiResponse<WeeklyScheduleResult> update(@PathVariable Long id,
                                                    @Valid @RequestBody WeeklyScheduleRequest request,
                                                    @RequestParam(defaultValue = "false") boolean dryRun) {
        return ApiResponse.ok(dryRun ? "預覽" : "週班表已更新", service.update(id, request, dryRun));
    }

    @PatchMapping("/{id}/active")
    public ApiResponse<WeeklyScheduleResult> setActive(@PathVariable Long id,
                                                       @Valid @RequestBody ActiveRequest request,
                                                       @RequestParam(defaultValue = "false") boolean dryRun) {
        return ApiResponse.ok(dryRun ? "預覽" : (request.active() ? "週班表已啟用" : "週班表已停用"),
                service.setActive(id, request.active(), dryRun));
    }
}
