package com.sample.clinic_system.controller.admin;

import com.sample.clinic_system.DTO.ApiResponse;
import com.sample.clinic_system.DTO.ScheduleAppointmentView;
import com.sample.clinic_system.DTO.SchedulePlan;
import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.enums.ScheduleStatus;
import com.sample.clinic_system.service.admin.ScheduleAdminService;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/schedules")
public class AdminScheduleController {
    private final ScheduleAdminService service;

    public AdminScheduleController(ScheduleAdminService service) {
        this.service = service;
    }

    /** 診次清單（含停診）；未指定日期時為今天起的預約開放期間。 */
    @GetMapping
    public ApiResponse<List<AdminScheduleView>> list(@RequestParam(required = false) LocalDate from,
                                                     @RequestParam(required = false) LocalDate to,
                                                     @RequestParam(required = false) Long doctorId,
                                                     @RequestParam(required = false) ScheduleStatus status) {
        return ApiResponse.ok(service.list(from, to, doctorId, status));
    }

    @GetMapping("/{id}")
    public ApiResponse<AdminScheduleView> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    public ApiResponse<AdminScheduleView> create(@Valid @RequestBody CreateScheduleRequest request) {
        return ApiResponse.ok("診次已建立", service.create(request));
    }

    @PatchMapping("/{id}/close")
    public ApiResponse<ClosedScheduleView> close(@PathVariable Long id,
                                                 @Valid @RequestBody(required = false) CloseScheduleRequest request) {
        return ApiResponse.ok("已停診，請通知下列病患", service.close(id, request == null ? null : request.reason()));
    }

    @PatchMapping("/{id}/reopen")
    public ApiResponse<AdminScheduleView> reopen(@PathVariable Long id) {
        return ApiResponse.ok("已恢復開診", service.reopen(id));
    }

    @PatchMapping("/{id}/capacity")
    public ApiResponse<AdminScheduleView> capacity(@PathVariable Long id, @Valid @RequestBody CapacityRequest request) {
        return ApiResponse.ok("名額已更新", service.updateCapacity(id, request.capacity()));
    }

    @GetMapping("/{id}/appointments")
    public ApiResponse<List<ScheduleAppointmentView>> appointments(@PathVariable Long id) {
        return ApiResponse.ok(service.appointmentsOf(id));
    }

    @GetMapping(value = "/{id}/appointments/export", produces = "text/csv")
    public ResponseEntity<byte[]> export(@PathVariable Long id) {
        byte[] body = service.exportCsv(id).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("schedule-" + id + "-appointments.csv").build().toString())
                .body(body);
    }

    /** 立即依目前設定排班 > ?dryRun=true 只預覽/試跑。 */
    @PostMapping("/generation")
    public ApiResponse<SchedulePlan> generate(@RequestParam(defaultValue = "false") boolean dryRun) {
        return ApiResponse.ok(dryRun ? "預覽" : "排班完成", service.runGeneration(!dryRun));
    }
}
