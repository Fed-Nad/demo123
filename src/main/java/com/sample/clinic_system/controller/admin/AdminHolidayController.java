package com.sample.clinic_system.controller.admin;

import com.sample.clinic_system.DTO.ApiResponse;
import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.service.admin.HolidayAdminService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/admin/holidays")
public class AdminHolidayController {
    private final HolidayAdminService service;

    public AdminHolidayController(HolidayAdminService service) {
        this.service = service;
    }

    @GetMapping
    public ApiResponse<List<HolidayView>> list(@RequestParam(required = false) Integer year) {
        return ApiResponse.ok(service.list(year));
    }

    /** 新增休診假日會關閉當天診次，回傳受影響的掛號名單。 */
    @PostMapping
    public ApiResponse<HolidayResult> create(@Valid @RequestBody HolidayRequest request) {
        return ApiResponse.ok("假日已新增", service.create(request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<HolidayResult> delete(@PathVariable Long id) {
        return ApiResponse.ok("假日已刪除", service.delete(id));
    }
}
