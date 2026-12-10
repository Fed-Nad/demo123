package com.sample.clinic_system.controller;

import com.sample.clinic_system.DTO.ApiResponse;
import com.sample.clinic_system.DTO.AppointmentRequest;
import com.sample.clinic_system.DTO.AppointmentView;
import com.sample.clinic_system.DTO.PatientIdentityRequest;
import com.sample.clinic_system.service.AppointmentService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.*;

/** 病患（免註冊）掛號、查詢、取消。 */
@RestController
@RequestMapping("/appointments")
public class AppointmentController {
    private final AppointmentService service;

    public AppointmentController(AppointmentService service) {
        this.service = service;
    }

    @PostMapping
    public ApiResponse<AppointmentView> create(@Valid @RequestBody AppointmentRequest request) {
        return ApiResponse.ok("掛號成功", service.create(request));
    }

    @PostMapping("/search")
    public ApiResponse<List<AppointmentView>> search(@Valid @RequestBody PatientIdentityRequest request) {
        return ApiResponse.ok(service.search(request));
    }

    @PostMapping("/{appointmentId}/cancel")
    public ApiResponse<Void> cancel(@PathVariable String appointmentId,
                                    @Valid @RequestBody PatientIdentityRequest request) {
        service.cancelByPatient(appointmentId, request);
        return ApiResponse.ok("已取消掛號", null);
    }
}
