package com.sample.clinic_system.service.admin;

import com.sample.clinic_system.DTO.SchedulePlan;
import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.Entity.ClinicSettings;
import com.sample.clinic_system.Entity.TimeSlotSetting;
import com.sample.clinic_system.enums.TimeSlot;
import com.sample.clinic_system.exception.BusinessException;
import com.sample.clinic_system.repository.ClinicSettingsRepository;
import com.sample.clinic_system.repository.TimeSlotSettingRepository;
import com.sample.clinic_system.service.AuditService;
import com.sample.clinic_system.service.ClinicSettingsService;
import com.sample.clinic_system.service.ScheduleGenerationService;
import java.time.DayOfWeek;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** 診所設定（名稱、看診日、預約開放週數、名額、時段與截止時間）。儲存即完成首次設定。 */
@Service
public class SettingsAdminService {
    private final ClinicSettingsRepository settingsRepository;
    private final TimeSlotSettingRepository timeSlotRepository;
    private final ClinicSettingsService clinic;
    private final ScheduleGenerationService generation;
    private final AuditService audit;
    private final TransactionTemplate tx;

    public SettingsAdminService(ClinicSettingsRepository settingsRepository,
                                TimeSlotSettingRepository timeSlotRepository, ClinicSettingsService clinic,
                                ScheduleGenerationService generation, AuditService audit,
                                PlatformTransactionManager transactionManager) {
        this.settingsRepository = settingsRepository;
        this.timeSlotRepository = timeSlotRepository;
        this.clinic = clinic;
        this.generation = generation;
        this.audit = audit;
        //手寫交易
        this.tx = new TransactionTemplate(transactionManager);
    }

    @Transactional(readOnly = true)
    public SettingsView get() {
        return view(clinic.settings(), clinic.timeSlots());
    }

    public SettingsResult update(SettingsRequest r, boolean dryRun) {
        if (r.defaultCapacity() > r.maxCapacity()) {
            throw BusinessException.badRequest("INVALID_REQUEST", "預設名額不可大於名額上限");
        }
        Set<TimeSlot> seen = EnumSet.noneOf(TimeSlot.class);
        for (TimeSlotRequest slot : r.timeSlots()) {
            if (!seen.add(slot.timeSlot())) {
                throw BusinessException.badRequest("INVALID_REQUEST", "時段設定重複：" + slot.timeSlot());
            }
            if (!slot.startTime().isBefore(slot.endTime())) {
                throw BusinessException.badRequest("INVALID_REQUEST", slot.timeSlot() + " 的開始時間需早於結束時間");
            }
            if (slot.bookingCutoff().isAfter(slot.endTime())) {
                throw BusinessException.badRequest("INVALID_REQUEST", slot.timeSlot() + " 的截止時間不可晚於看診結束時間");
            }
        }

        // 開交易 > 要馬跑完ok全部提交，要馬失敗全部rollback
        return tx.execute(status -> {
            ClinicSettings s = clinic.settings();
            s.setClinicName(r.clinicName().trim());
            s.setOpenDays(r.openWeekdays());
            s.setWeeksAhead(r.weeksAhead());
            s.setDefaultCapacity(r.defaultCapacity());
            s.setMaxCapacity(r.maxCapacity());
            if (!dryRun) {
                s.setSetupCompleted(true);
            }
            //.saveAndFlush( ):立刻儲存設定
            settingsRepository.saveAndFlush(s);
            Map<TimeSlot, TimeSlotSetting> slots = clinic.timeSlots();
            for (TimeSlotRequest req : r.timeSlots()) {
                TimeSlotSetting t = slots.get(req.timeSlot());
                t.setStartTime(req.startTime());
                t.setEndTime(req.endTime());
                t.setBookingCutoff(req.bookingCutoff());
            }
            timeSlotRepository.flush();
            SchedulePlan plan = generation.reconcile(!dryRun);
            SettingsView view = view(s, slots);
            if (dryRun) {
                status.setRollbackOnly();
            } else {
                audit.record("SETTINGS_UPDATE", "SETTINGS", 1, plan.summary());
            }
            return new SettingsResult(dryRun, view, plan);
        });
    }

    private static SettingsView view(ClinicSettings s, Map<TimeSlot, TimeSlotSetting> slots) {
        List<TimeSlotRequest> slotViews = slots.values().stream()
                .map(t -> new TimeSlotRequest(t.getTimeSlot(), t.getStartTime(), t.getEndTime(), t.getBookingCutoff()))
                .toList();
        return new SettingsView(s.getClinicName(), s.openDays().stream().map(DayOfWeek::getValue).sorted().toList(),
                s.getWeeksAhead(), s.getDefaultCapacity(), s.getMaxCapacity(), s.isSetupCompleted(), slotViews);
    }
}
