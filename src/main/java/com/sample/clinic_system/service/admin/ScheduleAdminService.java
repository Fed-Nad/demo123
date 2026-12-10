package com.sample.clinic_system.service.admin;

import com.sample.clinic_system.DTO.ScheduleAppointmentView;
import com.sample.clinic_system.DTO.SchedulePlan;
import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.Entity.ClinicSettings;
import com.sample.clinic_system.Entity.Doctor;
import com.sample.clinic_system.Entity.DoctorSchedule;
import com.sample.clinic_system.enums.AppointmentStatus;
import com.sample.clinic_system.enums.CloseSource;
import com.sample.clinic_system.enums.ScheduleSource;
import com.sample.clinic_system.enums.ScheduleStatus;
import com.sample.clinic_system.exception.BusinessException;
import com.sample.clinic_system.repository.AppointmentRepository;
import com.sample.clinic_system.repository.DoctorRepository;
import com.sample.clinic_system.repository.DoctorScheduleRepository;
import com.sample.clinic_system.service.AuditService;
import com.sample.clinic_system.service.ClinicSettingsService;
import com.sample.clinic_system.service.ScheduleGenerationService;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 管理端診次：查詢、手動建立、停診／恢復、調整名額、掛號名單、立即排班。 */
@Service
public class ScheduleAdminService {
    private static final int MAX_RANGE_DAYS = 366;

    private final DoctorScheduleRepository schedules;
    private final DoctorRepository doctors;
    private final AppointmentRepository appointments;
    private final ClinicSettingsService clinic;
    private final ScheduleGenerationService generation;
    private final AuditService audit;

    public ScheduleAdminService(DoctorScheduleRepository schedules, DoctorRepository doctors,
                                AppointmentRepository appointments, ClinicSettingsService clinic,
                                ScheduleGenerationService generation, AuditService audit) {
        this.schedules = schedules;
        this.doctors = doctors;
        this.appointments = appointments;
        this.clinic = clinic;
        this.generation = generation;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<AdminScheduleView> list(LocalDate from, LocalDate to, Long doctorId, ScheduleStatus status) {
        LocalDate start = from == null ? clinic.today() : from;
        LocalDate end = to == null ? start.plusWeeks(clinic.settings().getWeeksAhead()) : to;
        checkRange(start, end);
        return schedules.searchForAdmin(start, end, doctorId, status).stream().map(AdminViews::schedule).toList();
    }

    @Transactional
    public AdminScheduleView create(CreateScheduleRequest input) {
        if (input.scheduleDate().isBefore(clinic.today())) {
            throw BusinessException.badRequest("INVALID_REQUEST", "不可建立過去日期的診次");
        }
        ClinicSettings settings = clinic.settings();
        int capacity = input.capacity() == null ? settings.getDefaultCapacity() : input.capacity();
        checkCapacity(capacity, settings);
        Doctor doctor = doctors.findById(input.doctorId())
                .filter(Doctor::isActive)
                .orElseThrow(() -> new BusinessException("DOCTOR_NOT_FOUND", "找不到啟用中的醫師"));

        DoctorSchedule schedule = new DoctorSchedule();
        schedule.setDoctor(doctor);
        schedule.setScheduleDate(input.scheduleDate());
        schedule.setTimeSlot(input.timeSlot());
        schedule.setCapacity(capacity);
        schedule.setSource(ScheduleSource.MANUAL);
        try {
            schedules.saveAndFlush(schedule);
        } catch (DataIntegrityViolationException e) {
            throw BusinessException.conflict("DUPLICATE_SCHEDULE", "該醫師在此日期與時段已有診次");
        }
        audit.record("SCHEDULE_CREATE", "SCHEDULE", schedule.getId(),
                doctor.getName() + " " + schedule.getScheduleDate() + " " + schedule.getTimeSlot() + " 名額 " + capacity);
        return AdminViews.schedule(schedule);
    }

    /** 停診：保留既有掛號（狀態不變），回傳該診掛號名單與聯絡電話，由櫃台通知病患。 */
    @Transactional
    public ClosedScheduleView close(Long id, String reason) {
        DoctorSchedule s = lock(id);
        if (s.getStatus() == ScheduleStatus.CLOSED) {
            throw BusinessException.conflict("SCHEDULE_CLOSED", "此診次已是停診狀態");
        }
        String text = reason == null || reason.isBlank() ? "停診" : reason.trim();
        s.close(text, CloseSource.ADMIN, clinic.now());
        audit.record("SCHEDULE_CLOSE", "SCHEDULE", id, describe(s) + " 原因：" + text);
        return AdminViews.closed(s, appointments.findBookedByScheduleId(id));
    }

    @Transactional
    public AdminScheduleView reopen(Long id) {
        DoctorSchedule s = lock(id);
        if (s.getStatus() != ScheduleStatus.CLOSED) {
            throw BusinessException.conflict("SCHEDULE_NOT_CLOSED", "此診次目前不是停診狀態");
        }
        if (s.getScheduleDate().isBefore(clinic.today())) {
            throw BusinessException.conflict("SCHEDULE_EXPIRED", "看診日期已過，無法恢復開診");
        }
        if (!s.getDoctor().isActive()) {
            throw BusinessException.conflict("DOCTOR_INACTIVE", "醫師已停用，請先啟用醫師");
        }
        s.reopen();
        audit.record("SCHEDULE_REOPEN", "SCHEDULE", id, describe(s));
        return AdminViews.schedule(s);
    }

    /** 調整名額；之後自動排班不再依週班表調整此診次（source 改為 MANUAL）。 */
    @Transactional
    public AdminScheduleView updateCapacity(Long id, int capacity) {
        DoctorSchedule s = lock(id);
        checkCapacity(capacity, clinic.settings());
        if (capacity < s.getBookedCount()) {
            throw BusinessException.conflict("CAPACITY_BELOW_BOOKED",
                    "名額不可少於目前已掛號人數（" + s.getBookedCount() + " 人）");
        }
        int old = s.getCapacity();
        s.setCapacity(capacity);
        s.setSource(ScheduleSource.MANUAL);
        audit.record("SCHEDULE_CAPACITY", "SCHEDULE", id, describe(s) + " 名額 " + old + " → " + capacity);
        return AdminViews.schedule(s);
    }

    @Transactional(readOnly = true)
    public List<ScheduleAppointmentView> appointmentsOf(Long scheduleId) {
        if (!schedules.existsById(scheduleId)) {
            throw BusinessException.notFound("找不到該診次");
        }
        return appointments.findByDoctorScheduleIdWithPatientOrderByQueueNumberAsc(scheduleId).stream()
                .map(AdminViews::appointment).toList();
    }

    @Transactional(readOnly = true)
    public AdminScheduleView get(Long id) {
        return AdminViews.schedule(schedules.findWithDoctor(id)
                .orElseThrow(() -> BusinessException.notFound("找不到該診次")));
    }

    /** 診次掛號名單 CSV（含 BOM，Excel 可直接開啟中文）。 */
    @Transactional(readOnly = true)
    public String exportCsv(Long scheduleId) {
        AdminScheduleView s = get(scheduleId);
        StringBuilder csv = new StringBuilder("﻿");
        csv.append("看診日期,時段,醫師,候診號,姓名,聯絡電話,狀態\r\n");
        for (ScheduleAppointmentView a : appointmentsOf(scheduleId)) {
            csv.append(s.date()).append(',').append(s.timeSlot()).append(',').append(csvCell(s.doctorName()))
                    .append(',').append(a.queueNumber()).append(',').append(csvCell(a.patientName()))
                    .append(',').append(csvCell(a.patientContact())).append(',')
                    .append(a.status() == AppointmentStatus.BOOKED ? "已掛號" : "已取消").append("\r\n");
        }
        return csv.toString();
    }

    @Transactional(readOnly = true)
    public List<AdminAppointmentView> searchAppointments(LocalDate from, LocalDate to, String patientName,
                                                         String contact, AppointmentStatus status, Long doctorId) {
        LocalDate start = from == null ? clinic.today() : from;
        LocalDate end = to == null ? start.plusWeeks(clinic.settings().getWeeksAhead()) : to;
        checkRange(start, end);
        // 姓名、電話須完整相符（電話忽略空白與連字號）。
        String phone = contact == null ? null : contact.replaceAll("[\\s-]", "");
        return appointments.searchForAdmin(start, end, blankToNull(patientName == null ? null : patientName.trim()),
                blankToNull(phone), status,
                doctorId, Limit.of(500)).stream().map(AdminViews::adminAppointment).toList();
    }

    @Transactional
    public SchedulePlan runGeneration(boolean apply) {
        SchedulePlan plan = generation.reconcile(apply);
        if (apply && plan.hasChanges()) {
            audit.record("SCHEDULE_GENERATE", "SCHEDULE", null, plan.summary());
        }
        return plan;
    }

    private DoctorSchedule lock(Long id) {
        return schedules.findByIdForUpdate(id).orElseThrow(() -> BusinessException.notFound("找不到該診次"));
    }

    static void checkCapacity(int capacity, ClinicSettings settings) {
        if (capacity < 1 || capacity > settings.getMaxCapacity()) {
            throw BusinessException.badRequest("INVALID_CAPACITY",
                    "名額需介於 1 到 " + settings.getMaxCapacity() + " 之間");
        }
    }

    private static void checkRange(LocalDate start, LocalDate end) {
        if (end.isBefore(start) || ChronoUnit.DAYS.between(start, end) > MAX_RANGE_DAYS) {
            throw BusinessException.badRequest("INVALID_REQUEST", "日期區間錯誤（最多 366 天）");
        }
    }

    private static String describe(DoctorSchedule s) {
        return s.getDoctor().getName() + " " + s.getScheduleDate() + " " + s.getTimeSlot();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static String csvCell(String value) {
        if (value == null) {
            return "";
        }
        String v = value;
        if (!v.isEmpty() && "=+-@".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v; // 防止 CSV 公式注入
        }
        return v.contains(",") || v.contains("\"") || v.contains("\n") ? "\"" + v.replace("\"", "\"\"") + "\"" : v;
    }
}
