package com.sample.clinic_system.service.admin;

import com.sample.clinic_system.DTO.SchedulePlan;
import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.Entity.ClinicSettings;
import com.sample.clinic_system.Entity.Doctor;
import com.sample.clinic_system.Entity.DoctorsWeeklySchedule;
import com.sample.clinic_system.exception.BusinessException;
import com.sample.clinic_system.repository.DoctorRepository;
import com.sample.clinic_system.repository.DoctorsWeeklyScheduleRepository;
import com.sample.clinic_system.service.AuditService;
import com.sample.clinic_system.service.ClinicSettingsService;
import com.sample.clinic_system.service.ScheduleGenerationService;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 管理端週班表。每次新增／修改／停用都會重新排班
 *  dryRun = true 時只回傳預覽，不寫入任何資料（在交易中套用後計算結果，再整筆回滾）。
 */
@Service
public class WeeklyScheduleAdminService {
    private final DoctorsWeeklyScheduleRepository weekly;
    private final DoctorRepository doctors;
    private final ScheduleGenerationService generation;
    private final ClinicSettingsService clinic;
    private final AuditService audit;
    private final TransactionTemplate tx;

    public WeeklyScheduleAdminService(DoctorsWeeklyScheduleRepository weekly, DoctorRepository doctors,
                                      ScheduleGenerationService generation, ClinicSettingsService clinic,
                                      AuditService audit, PlatformTransactionManager transactionManager) {
        this.weekly = weekly;
        this.doctors = doctors;
        this.generation = generation;
        this.clinic = clinic;
        this.audit = audit;
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Transactional(readOnly = true)
    public List<WeeklyScheduleView> list(Long doctorId) {
        return weekly.findForAdmin(doctorId).stream().map(AdminViews::weekly).toList();
    }

    public WeeklyScheduleResult create(WeeklyScheduleRequest request, boolean dryRun) {
        return execute(dryRun, () -> {
            DoctorsWeeklySchedule w = new DoctorsWeeklySchedule();
            apply(w, request);
            weekly.saveAndFlush(w);
            return w;
        }, "WEEKLY_CREATE");
    }

    public WeeklyScheduleResult update(Long id, WeeklyScheduleRequest request, boolean dryRun) {
        return execute(dryRun, () -> {
            DoctorsWeeklySchedule w = find(id);
            apply(w, request);
            weekly.flush();
            return w;
        }, "WEEKLY_UPDATE");
    }

    public WeeklyScheduleResult setActive(Long id, boolean active, boolean dryRun) {
        return execute(dryRun, () -> {
            DoctorsWeeklySchedule w = find(id);
            if (active) {
                checkOverlap(w.getDoctor().getId(), w, w.getId());
            }
            w.setActive(active);
            weekly.flush();
            return w;
        }, active ? "WEEKLY_ACTIVATE" : "WEEKLY_DEACTIVATE");
    }

    private WeeklyScheduleResult execute(boolean dryRun, Supplier<DoctorsWeeklySchedule> change, String action) {
        return tx.execute(status -> {
            DoctorsWeeklySchedule w = change.get();
            WeeklyScheduleView view = AdminViews.weekly(w);
            SchedulePlan plan = generation.reconcile(!dryRun);
            if (dryRun) {
                status.setRollbackOnly();
            } else {
                audit.record(action, "WEEKLY_SCHEDULE", w.getId(), describe(w) + "；" + plan.summary());
            }
            return new WeeklyScheduleResult(dryRun, view, plan);
        });
    }

    private void apply(DoctorsWeeklySchedule w, WeeklyScheduleRequest r) {
        Doctor doctor = doctors.findById(r.doctorId())
                .orElseThrow(() -> new BusinessException("DOCTOR_NOT_FOUND", "找不到醫師"));
        if (r.effectiveTo() != null && r.effectiveTo().isBefore(r.effectiveFrom())) {
            throw BusinessException.badRequest("INVALID_REQUEST", "結束日期不可早於生效日期");
        }
        ClinicSettings settings = clinic.settings();
        int capacity = r.capacity() == null ? settings.getDefaultCapacity() : r.capacity();
        ScheduleAdminService.checkCapacity(capacity, settings);
        w.setDoctor(doctor);
        w.setWeekday(r.weekday());
        w.setTimeSlot(r.timeSlot());
        w.setCapacity(capacity);
        w.setEffectiveFrom(r.effectiveFrom());
        w.setEffectiveTo(r.effectiveTo());
        if (w.isActive()) {
            checkOverlap(doctor.getId(), w, w.getId());
        }
    }

    /** 同一醫師、同一星期、同一時段的啟用班表，生效期間不可重疊。 */
    private void checkOverlap(Long doctorId, DoctorsWeeklySchedule w, Long excludeId) {
        for (DoctorsWeeklySchedule other : weekly.findActiveSameSlot(doctorId, w.getWeekday(), w.getTimeSlot(), excludeId)) {
            boolean overlap = (w.getEffectiveTo() == null || !other.getEffectiveFrom().isAfter(w.getEffectiveTo()))
                    && (other.getEffectiveTo() == null || !w.getEffectiveFrom().isAfter(other.getEffectiveTo()));
            if (overlap) {
                throw BusinessException.conflict("DUPLICATE_WEEKLY_SCHEDULE",
                        "此醫師在同一星期與時段已有生效期間重疊的班表（班表編號 " + other.getId() + "）");
            }
        }
    }

    private DoctorsWeeklySchedule find(Long id) {
        return weekly.findById(id).orElseThrow(() -> BusinessException.notFound("找不到週班表"));
    }

    private static String describe(DoctorsWeeklySchedule w) {
        return w.getDoctor().getName() + " 週" + w.getWeekday() + " " + w.getTimeSlot() + " 名額 " + w.getCapacity()
                + " " + w.getEffectiveFrom() + "~" + (w.getEffectiveTo() == null ? "" : w.getEffectiveTo())
                + (w.isActive() ? "" : "（停用）");
    }
}
