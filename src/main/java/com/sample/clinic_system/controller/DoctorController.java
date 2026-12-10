package com.sample.clinic_system.controller;

import com.sample.clinic_system.DTO.ApiResponse;
import com.sample.clinic_system.repository.DoctorRepository;
import java.util.List;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 公開醫師資料：只列出啟用中的醫師，不揭露內部編號。 */
@RestController
@RequestMapping("/doctors")
public class DoctorController {
    private final DoctorRepository doctors;

    public DoctorController(DoctorRepository doctors) {
        this.doctors = doctors;
    }

    public record PublicDoctorView(String name, String title, String department, String specialty, String intro) {
    }

    @GetMapping
    @Transactional(readOnly = true)
    public ApiResponse<List<PublicDoctorView>> list() {
        return ApiResponse.ok(doctors.findActiveOrdered().stream()
                .map(d -> new PublicDoctorView(d.getName(), d.getTitle(), d.getDepartment(),
                        d.getSpecialty(), d.getIntro()))
                .toList());
    }
}
