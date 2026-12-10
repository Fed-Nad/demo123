package com.sample.clinic_system.controller.admin;

import com.sample.clinic_system.DTO.ApiResponse;
import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.service.admin.DoctorAdminService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/doctors")
public class AdminDoctorController {
    private final DoctorAdminService service;

    public AdminDoctorController(DoctorAdminService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<DoctorView>> list() {
        return ApiResponse.ok(service.list());
    }

    @GetMapping("/{id}")
    public ApiResponse<DoctorView> get(@PathVariable Long id) {
        return ApiResponse.ok(service.get(id));
    }

    @PostMapping
    public ApiResponse<DoctorView> create(@Valid @RequestBody DoctorRequest request) {
        return ApiResponse.ok("醫師已建立", service.create(request));
    }

    @PutMapping("/{id}")
    public ApiResponse<DoctorView> update(@PathVariable Long id, @Valid @RequestBody DoctorRequest request) {
        return ApiResponse.ok("醫師資料已更新", service.update(id, request));
    }

    /** 停用時會關閉該醫師今天起的所有診次，回傳受影響的掛號名單。 */
    @PatchMapping("/{id}/active")
    public ApiResponse<DoctorActiveResult> setActive(@PathVariable Long id, @Valid @RequestBody ActiveRequest request) {
        return ApiResponse.ok(request.active() ? "醫師已啟用" : "醫師已停用", service.setActive(id, request.active()));
    }
}
