package com.sample.clinic_system.service.admin;

import com.sample.clinic_system.DTO.ScheduleAppointmentView;
import com.sample.clinic_system.DTO.admin.AdminDtos.*;
import com.sample.clinic_system.Entity.*;
import java.util.List;

/** DTO轉換器(一堆方法)
 * Entity → 管理端回應格式。
 */
public final class AdminViews {
    private AdminViews() {
    }

    public static DoctorView doctor(Doctor d) {
        return new DoctorView(d.getId(), d.getName(), d.getTitle(), d.getDepartment(), d.getSpecialty(),
                d.getIntro(), d.getSortOrder(), d.isActive());
    }

    public static WeeklyScheduleView weekly(DoctorsWeeklySchedule w) {
        return new WeeklyScheduleView(w.getId(), w.getDoctor().getId(), w.getDoctor().getName(), w.getWeekday(),
                w.getTimeSlot(), w.getCapacity(), w.getEffectiveFrom(), w.getEffectiveTo(), w.isActive());
    }

    public static HolidayView holiday(Holiday h) {
        return new HolidayView(h.getId(), h.getHolidayDate(), h.getHolidayName(), h.getHolidayType());
    }

    public static AdminScheduleView schedule(DoctorSchedule s) {
        return new AdminScheduleView(s.getId(), s.getDoctor().getId(), s.getDoctor().getName(), s.getScheduleDate(),
                s.getTimeSlot(), s.getSource(), s.getCapacity(), s.getBookedCount(), s.getRemainingCount(),
                s.getStatus(), s.getClosureReason(), s.getCloseSource(), s.getClosedAt());
    }

    public static ScheduleAppointmentView appointment(Appointment a) {
        return new ScheduleAppointmentView(a.getAppointmentId(), a.getPatient().getName(),
                a.getPatient().getContact(), a.getQueueNumber(), a.getStatus(), a.getCancelledAt(),
                a.getCancelledBy());
    }

    public static ClosedScheduleView closed(DoctorSchedule s, List<Appointment> booked) {
        return new ClosedScheduleView(schedule(s), booked.stream().map(AdminViews::appointment).toList());
    }

    public static AdminAppointmentView adminAppointment(Appointment a) {
        DoctorSchedule s = a.getDoctorSchedule();
        return new AdminAppointmentView(a.getAppointmentId(), s.getScheduleDate(), s.getTimeSlot(), s.getId(),
                a.getDoctor().getName(), a.getQueueNumber(), a.getPatient().getName(), a.getPatient().getContact(),
                a.getStatus(), a.getCreatedAt(), a.getCancelledAt(), a.getCancelledBy());
    }
}
