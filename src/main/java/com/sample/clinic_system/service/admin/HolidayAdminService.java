package com.sample.clinic_system.service.admin;

import com.sample.clinic_system.DTO.SchedulePlan;
import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.Entity.Holiday;
import com.sample.clinic_system.exception.BusinessException;
import com.sample.clinic_system.repository.DoctorScheduleRepository;
import com.sample.clinic_system.repository.HolidayRepository;
import com.sample.clinic_system.service.AuditService;
import com.sample.clinic_system.service.ClinicSettingsService;
import com.sample.clinic_system.service.ScheduleGenerationService;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 新增休診假日（NATIONAL／CLINIC_CLOSED）時，當天已的診次會一併關閉，並回傳受影響的掛號名單；
 * 刪除假日後重新排班，被系統關閉的自動診次會恢復開放。
 */
@Service
public class HolidayAdminService {
    private final HolidayRepository holidays;
    private final DoctorScheduleRepository schedules;
    private final ScheduleClosingService closing;
    private final ScheduleGenerationService generation;
    private final ClinicSettingsService clinic;
    private final AuditService audit;

    public HolidayAdminService(HolidayRepository holidays, DoctorScheduleRepository schedules,
                               ScheduleClosingService closing, ScheduleGenerationService generation,
                               ClinicSettingsService clinic, AuditService audit) {
        this.holidays = holidays;
        this.schedules = schedules;
        this.closing = closing;
        this.generation = generation;
        this.clinic = clinic;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<HolidayView> list(Integer year) {
        int y = year == null ? clinic.today().getYear() : year;
        return holidays.findByHolidayDateBetweenOrderByHolidayDate(LocalDate.of(y, 1, 1), LocalDate.of(y, 12, 31))
                .stream().map(AdminViews::holiday).toList();
    }

    @Transactional
    public HolidayResult create(HolidayRequest request) {
        if (request.date().isBefore(LocalDate.of(2026, 1, 1))) {
            throw BusinessException.badRequest("INVALID_REQUEST", "假日日期不可早於 2026-01-01");
        }
        if (holidays.findByHolidayDate(request.date()).isPresent()) {
            throw BusinessException.conflict("DUPLICATE_HOLIDAY", "這一天已設定為假日");
        }
        Holiday h = new Holiday();
        h.setHolidayDate(request.date());
        h.setHolidayName(request.name().trim());
        h.setHolidayType(request.type());
        holidays.saveAndFlush(h);

        List<ClosedScheduleView> closed = List.of();
        if (h.getHolidayType().closesClinic() && !h.getHolidayDate().isBefore(clinic.today())) {
            closed = closing.closeAll(schedules.findOpenOnDateForUpdate(h.getHolidayDate()),
                    "休診：" + h.getHolidayName());
        }
        SchedulePlan plan = generation.reconcile(true);
        audit.record("HOLIDAY_CREATE", "HOLIDAY", h.getId(),
                h.getHolidayDate() + " " + h.getHolidayName() + " " + h.getHolidayType() + "，關閉診次 " + closed.size() + " 個");
        return new HolidayResult(AdminViews.holiday(h), closed, plan);
    }

    @Transactional
    public HolidayResult delete(Long id) {
        Holiday h = holidays.findById(id).orElseThrow(() -> BusinessException.notFound("找不到假日"));
        HolidayView view = AdminViews.holiday(h);
        holidays.delete(h);
        holidays.flush();
        SchedulePlan plan = generation.reconcile(true);
        audit.record("HOLIDAY_DELETE", "HOLIDAY", id, h.getHolidayDate() + " " + h.getHolidayName());
        return new HolidayResult(view, List.of(), plan);
    }
}
