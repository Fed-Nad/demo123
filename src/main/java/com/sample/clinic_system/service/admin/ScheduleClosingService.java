package com.sample.clinic_system.service.admin;

import com.sample.clinic_system.DTO.admin.AdminDtos.ClosedScheduleView;
import com.sample.clinic_system.Entity.DoctorSchedule;
import com.sample.clinic_system.enums.CloseSource;
import com.sample.clinic_system.repository.AppointmentRepository;
import com.sample.clinic_system.service.ClinicSettingsService;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 系統性關閉多個診次（新增假日、停用醫師），並收集受影響的掛號名單。 */
@Service
public class ScheduleClosingService {
    private final AppointmentRepository appointments;
    private final ClinicSettingsService clinic;

    public ScheduleClosingService(AppointmentRepository appointments, ClinicSettingsService clinic) {
        this.appointments = appointments;
        this.clinic = clinic;
    }


    //MANDATORY > 引用的地方 最外層 也要有 @Transactional的註記，否則直接丟例外(但this.或super.可以直接用)
    @Transactional(propagation = Propagation.MANDATORY)
    public List<ClosedScheduleView> closeAll(List<DoctorSchedule> schedules, String reason) {
        return schedules.stream()
                .sorted((a, b) ->
                        a.getScheduleDate().equals(b.getScheduleDate()) ?
                                a.getTimeSlot().compareTo(b.getTimeSlot()) : a.getScheduleDate().compareTo(b.getScheduleDate()))
                .map(s -> {
                    s.close(reason, CloseSource.SYSTEM, clinic.now());
                    return AdminViews.closed(s, appointments.findBookedByScheduleId(s.getId()));
                })
                .toList();
    }
}
