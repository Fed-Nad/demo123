package com.sample.clinic_system.service.admin;

import com.sample.clinic_system.DTO.SchedulePlan;
import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.Entity.Doctor;
import com.sample.clinic_system.exception.BusinessException;
import com.sample.clinic_system.repository.DoctorRepository;
import com.sample.clinic_system.repository.DoctorScheduleRepository;
import com.sample.clinic_system.service.AuditService;
import com.sample.clinic_system.service.ClinicSettingsService;
import com.sample.clinic_system.service.ScheduleGenerationService;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 管理端醫師資料。醫師不提供刪除，只能停用，以保留歷史掛號紀錄。 */
@Service
public class DoctorAdminService {
    private final DoctorRepository doctors;
    private final DoctorScheduleRepository schedules;
    private final ScheduleClosingService closing;
    private final ScheduleGenerationService generation;
    private final ClinicSettingsService clinic;
    private final AuditService audit;

    public DoctorAdminService(DoctorRepository doctors, DoctorScheduleRepository schedules,
                              ScheduleClosingService closing, ScheduleGenerationService generation,
                              ClinicSettingsService clinic, AuditService audit) {
        this.doctors = doctors;
        this.schedules = schedules;
        this.closing = closing;
        this.generation = generation;
        this.clinic = clinic;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<DoctorView> list() {
        return doctors.findAllOrdered().stream().map(AdminViews::doctor).toList();
    }

    @Transactional(readOnly = true)
    public DoctorView get(Long id) {
        return AdminViews.doctor(find(id));
    }

    @Transactional
    public DoctorView create(DoctorRequest request) {
        Doctor d = new Doctor();
        apply(d, request);
        doctors.saveAndFlush(d);
        audit.record("DOCTOR_CREATE", "DOCTOR", d.getId(), d.getName());
        return AdminViews.doctor(d);
    }

    @Transactional
    public DoctorView update(Long id, DoctorRequest request) {
        Doctor d = find(id);
        apply(d, request);
        audit.record("DOCTOR_UPDATE", "DOCTOR", id, d.getName());
        return AdminViews.doctor(d);
    }

    /** 停用：關閉此醫師今天起所有開放中的診次（掛號保留，回傳名單供通知）。
     * 重啟：重新排班，被系統關閉的自動診次會恢復開放。
     */
    @Transactional
    public DoctorActiveResult setActive(Long id, boolean active) {
        Doctor d = find(id);
        //如果已是啟用狀態，回傳:new物件(沿用) = 不做任何改變
        if (d.isActive() == active) {
            return new DoctorActiveResult(AdminViews.doctor(d), List.of(), null);
        }
        d.setActive(active);
        //立刻同步資料
        doctors.flush();
        List<ClosedScheduleView> closed = List.of();
        //關閉前上鎖
        if (!active) {
            closed = closing.closeAll(schedules.findOpenByDoctorFromForUpdate(id, clinic.today()), "醫師停診");
        }
        //重新核對排班
        SchedulePlan plan = generation.reconcile(true);
        audit.record(active ? "DOCTOR_ACTIVATE" : "DOCTOR_DEACTIVATE", "DOCTOR", id,
                d.getName() + (active ? "" : "，關閉診次 " + closed.size() + " 個"));
        return new DoctorActiveResult(AdminViews.doctor(d), closed, plan);
    }

    private Doctor find(Long id) {
        return doctors.findById(id).orElseThrow(() -> new BusinessException("DOCTOR_NOT_FOUND", "找不到醫師"));
    }

    private static void apply(Doctor d, DoctorRequest r) {
        d.setName(r.name().trim());
        d.setTitle(trim(r.title()));
        d.setDepartment(trim(r.department()));
        d.setSpecialty(trim(r.specialty()));
        d.setIntro(trim(r.intro()));
        d.setSortOrder(r.sortOrder() == null ? 0 : r.sortOrder());
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
