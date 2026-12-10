package com.sample.clinic_system.service;

import com.sample.clinic_system.DTO.SchedulePlan;
import com.sample.clinic_system.DTO.SchedulePlan.Item;
import com.sample.clinic_system.Entity.ClinicSettings;
import com.sample.clinic_system.Entity.DoctorSchedule;
import com.sample.clinic_system.Entity.DoctorsWeeklySchedule;
import com.sample.clinic_system.Entity.Holiday;
import com.sample.clinic_system.enums.CloseSource;
import com.sample.clinic_system.enums.ScheduleSource;
import com.sample.clinic_system.enums.ScheduleStatus;
import com.sample.clinic_system.enums.TimeSlot;
import com.sample.clinic_system.repository.AppointmentRepository;
import com.sample.clinic_system.repository.DoctorScheduleRepository;
import com.sample.clinic_system.repository.DoctorsWeeklyScheduleRepository;
import com.sample.clinic_system.repository.HolidayRepository;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 依「週班表＋看診日＋假日＋預約開放週數」計算未來應有的診次，並與資料庫現況對帳。
 * apply = false 時只計算不寫入，作為管理端「預覽」。
 */
@Service
public class ScheduleGenerationService {
    private static final Set<Holiday.Type> CLOSING_TYPES = EnumSet.of(Holiday.Type.NATIONAL, Holiday.Type.CLINIC_CLOSED);

    private final DoctorScheduleRepository schedules;
    private final DoctorsWeeklyScheduleRepository weeklySchedules;
    private final HolidayRepository holidays;
    private final AppointmentRepository appointments;
    private final ClinicSettingsService clinic;

    public ScheduleGenerationService(DoctorScheduleRepository schedules,
                                     DoctorsWeeklyScheduleRepository weeklySchedules,
                                     HolidayRepository holidays,
                                     AppointmentRepository appointments,
                                     ClinicSettingsService clinic) {
        this.schedules = schedules;
        this.weeklySchedules = weeklySchedules;
        this.holidays = holidays;
        this.appointments = appointments;
        this.clinic = clinic;
    }

    //識別:該時段該醫師的唯一診次
    record Key(Long doctorId, LocalDate date, TimeSlot slot) {
    }

    @Transactional
    public SchedulePlan reconcile(boolean apply) {
        ClinicSettings settings = clinic.settings();
        LocalDate today = clinic.today();
        LocalDate endDate = today.plusWeeks(settings.getWeeksAhead());
        SchedulePlan plan = SchedulePlan.empty(apply, today, endDate);

        //算出 應有的診次
        Map<Key, DoctorsWeeklySchedule> desired = desiredSchedules(settings, today, endDate);
        //讀取 目前有的診次
        List<DoctorSchedule> existingList = apply ? schedules.findFromForUpdate(today) : schedules.findFrom(today);
        Map<Key, DoctorSchedule> existing = new HashMap<>();
        for (DoctorSchedule s : existingList) {
            existing.put(new Key(s.getDoctor().getId(), s.getScheduleDate(), s.getTimeSlot()), s);
        }

        //新增 尚未被建立但應該要有的診次
          // 空>建立(已在申請中的>跳過)
          // 手動建立的診次>跳過
          // 被診間關閉的診次>待重新開啟)
          // 修改診間限額(但不可低於已掛人數)
        for (var entry : desired.entrySet()) {
            Key key = entry.getKey();
            DoctorsWeeklySchedule template = entry.getValue();
            DoctorSchedule s = existing.get(key);
            if (s == null) {
                plan.created().add(new Item(null, template.getDoctor().getName(), key.date(), key.slot(),
                        template.getCapacity(), 0, null));
                if (apply) {
                    schedules.insertIfAbsent(key.doctorId(), key.date(), key.slot().name(), template.getCapacity());
                }
                continue;
            }
            if (s.getSource() != ScheduleSource.AUTO) {
                continue;
            }
            if (s.getStatus() == ScheduleStatus.CLOSED && s.getCloseSource() == CloseSource.SYSTEM) {
                plan.reopened().add(item(s, null));
                if (apply) {
                    s.reopen();
                }
            }
            if (s.getCapacity() != template.getCapacity()) {
                if (template.getCapacity() >= s.getBookedCount()) {
                    plan.capacityChanged().add(item(s, s.getCapacity() + " → " + template.getCapacity()));
                    if (apply) {
                        s.setCapacity(template.getCapacity());
                    }
                } else {
                    plan.conflicts().add(item(s, "班表名額 " + template.getCapacity() + " 低於已掛號人數，維持原名額"));
                }
            }
        }

        //上述的檢查
        for (DoctorSchedule s : existingList) {
            Key key = new Key(s.getDoctor().getId(), s.getScheduleDate(), s.getTimeSlot());
            if (desired.containsKey(key) || s.getSource() != ScheduleSource.AUTO
                    || s.getStatus() != ScheduleStatus.OPEN) {
                continue;
            }
            if (s.getBookedCount() > 0) {
                plan.conflicts().add(item(s, "已不在班表上但仍有掛號，請確認是否停診"));
                continue;
            }
            boolean hasHistory = appointments.existsByDoctorScheduleId(s.getId());
            plan.removed().add(item(s, hasHistory ? "有取消紀錄，改為關閉" : "刪除"));
            if (apply) {
                if (hasHistory) {
                    s.close("班表異動", CloseSource.SYSTEM, clinic.now());
                } else {
                    schedules.delete(s);
                }
            }
        }
        if (apply) {
            schedules.flush();
        }
        return plan;
    }

    /** 未來每個 (醫師, 日期, 時段) 應採用的週班表；同一格有多筆時取生效日最晚者。 */
    private Map<Key, DoctorsWeeklySchedule> desiredSchedules(ClinicSettings settings, LocalDate start, LocalDate end) {
        Set<DayOfWeek> openDays = settings.openDays();
        Set<LocalDate> closedDates = holidays.findByHolidayTypeInAndHolidayDateBetween(CLOSING_TYPES, start, end)
                .stream().map(Holiday::getHolidayDate).collect(Collectors.toSet());
        List<DoctorsWeeklySchedule> templates = weeklySchedules.findActiveOverlapping(start, end);
        Map<Key, DoctorsWeeklySchedule> desired = new LinkedHashMap<>();
        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            if (!openDays.contains(date.getDayOfWeek()) || closedDates.contains(date)) {
                continue;
            }
            int weekday = date.getDayOfWeek().getValue();
            for (DoctorsWeeklySchedule t : templates) {
                if (t.getWeekday() != weekday || date.isBefore(t.getEffectiveFrom())
                        || (t.getEffectiveTo() != null && date.isAfter(t.getEffectiveTo()))) {
                    continue;
                }
                Key key = new Key(t.getDoctor().getId(), date, t.getTimeSlot());
                //以新班表的設定為主
                DoctorsWeeklySchedule current = desired.get(key);
                if (current == null || t.getEffectiveFrom().isAfter(current.getEffectiveFrom())) {
                    desired.put(key, t);
                }
            }
        }
        return desired;
    }

    private static Item item(DoctorSchedule s, String note) {
        return new Item(s.getId(), s.getDoctor().getName(), s.getScheduleDate(), s.getTimeSlot(),
                s.getCapacity(), s.getBookedCount(), note);
    }
}
