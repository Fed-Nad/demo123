package com.sample.clinic_system.controller.admin;

import com.sample.clinic_system.DTO.ApiResponse;
import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.Entity.AuditLog;
import com.sample.clinic_system.repository.AuditLogRepository;
import com.sample.clinic_system.service.admin.AdminUserService;
import com.sample.clinic_system.service.admin.SettingsAdminService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;

/** 診所設定（首次設定精靈也使用這裡）、管理者帳號、操作紀錄。 */
@RestController
@RequestMapping("/admin")
public class AdminSettingsController {
    private final SettingsAdminService settings;
    private final AdminUserService users;
    //稽核日誌(Java Record)
    private final AuditLogRepository auditLogs;

    public AdminSettingsController(SettingsAdminService settings, AdminUserService users,
                                   AuditLogRepository auditLogs) {
        this.settings = settings;
        this.users = users;
        this.auditLogs = auditLogs;
    }

    @GetMapping("/settings")
    public ApiResponse<SettingsView> getSettings() {
        return ApiResponse.ok(settings.get());
    }

    @PutMapping("/settings")
    public ApiResponse<SettingsResult> updateSettings(@Valid @RequestBody SettingsRequest request,
                                                      @RequestParam(defaultValue = "false") boolean dryRun) {
        return ApiResponse.ok(dryRun ? "預覽" : "設定已儲存", settings.update(request, dryRun));
    }

    @GetMapping("/users")
    public ApiResponse<List<AdminUserView>> users() {
        return ApiResponse.ok(users.list());
    }

    @PostMapping("/users")
    public ApiResponse<AdminUserView> createUser(@Valid @RequestBody CreateAdminUserRequest request) {
        return ApiResponse.ok("管理者已建立", users.create(request));
    }

    @DeleteMapping("/users/{id}")
    public ApiResponse<Void> deleteUser(@PathVariable Long id) {
        users.delete(id);
        return ApiResponse.ok("管理者已刪除", null);
    }

    public record AuditPage(List<AuditLogView> items, int page, int size, long total) {
    }

    @GetMapping("/audit-logs")
    public ApiResponse<AuditPage> auditLogs(@RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "50") int size) {
        Page<AuditLog> result = auditLogs.findAllByOrderByIdDesc(
                PageRequest.of(Math.max(0, page), Math.min(200, Math.max(1, size))));
        return ApiResponse.ok(new AuditPage(result.getContent().stream()
                .map(l -> new AuditLogView(l.getId(), l.getUsername(), l.getAction(), l.getTargetType(),
                        l.getTargetId(), l.getDetail(), l.getCreatedAt()))
                .toList(), result.getNumber(), result.getSize(), result.getTotalElements()));
    }
}
