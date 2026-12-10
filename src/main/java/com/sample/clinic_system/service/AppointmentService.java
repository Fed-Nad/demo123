package com.sample.clinic_system.service;

import com.sample.clinic_system.DTO.AppointmentRequest;
import com.sample.clinic_system.DTO.AppointmentView;
import com.sample.clinic_system.DTO.PatientIdentityRequest;
import com.sample.clinic_system.Entity.Appointment;
import com.sample.clinic_system.Entity.DoctorSchedule;
import com.sample.clinic_system.Entity.Patient;
import com.sample.clinic_system.Entity.TimeSlotSetting;
import com.sample.clinic_system.enums.AppointmentStatus;
import com.sample.clinic_system.enums.CancelledBy;
import com.sample.clinic_system.enums.ContactMode;
import com.sample.clinic_system.enums.ScheduleStatus;
import com.sample.clinic_system.enums.TimeSlot;
import com.sample.clinic_system.exception.BusinessException;
import com.sample.clinic_system.repository.AppointmentRepository;
import com.sample.clinic_system.repository.DoctorScheduleRepository;
import com.sample.clinic_system.repository.PatientRepository;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 病患掛號、查詢、取消，以及管理者代為取消。 */
@Service
public class AppointmentService {
    private static final DateTimeFormatter CUTOFF_FORMAT = DateTimeFormatter.ofPattern("M/d HH:mm");
    private static final String IDENTITY_MISMATCH = "姓名、身分證字號或出生日期不符，請確認後再試";

    private final DoctorScheduleRepository schedules;
    private final PatientRepository patients;
    private final AppointmentRepository appointments;
    private final CryptoService crypto;
    private final ClinicSettingsService clinic;
    private final AuditService audit;

    public AppointmentService(DoctorScheduleRepository schedules, PatientRepository patients,
                              AppointmentRepository appointments, CryptoService crypto,
                              ClinicSettingsService clinic, AuditService audit) {
        this.schedules = schedules;
        this.patients = patients;
        this.appointments = appointments;
        this.crypto = crypto;
        this.clinic = clinic;
        this.audit = audit;
    }

    /** 先 檢查病人資料格式 及 預約異常狀態宣告，再將 身分證、生日 hash後存入patient資料庫，再產生 看診號碼。  */
    @Transactional
    public AppointmentView create(AppointmentRequest request) {
        var input = request.patient();
        String nationalId = NationalIdValidator.normalize(input.nationalId());
        NationalIdValidator.checkBirthDate(input.birthDate(), clinic.today());
        String name = input.name().trim();
        ContactMode contactMode = input.contactMode() == null ? ContactMode.KEEP : input.contactMode();

        /** 先 鎖schedule ID。 */
        DoctorSchedule schedule = schedules.findByIdForUpdate(request.doctorScheduleId())
                .orElseThrow(() -> BusinessException.notFound("找不到該診次"));
        if (schedule.getStatus() != ScheduleStatus.OPEN) {
            throw new BusinessException("SCHEDULE_CLOSED", "此診次已停診");
        }
        LocalDateTime cutoff = clinic.cutoffOf(schedule.getScheduleDate(), schedule.getTimeSlot());
        if (!clinic.isBeforeCutoff(cutoff)) {
            throw new BusinessException("BOOKING_CLOSED",
                    "已超過掛號截止時間（" + cutoff.format(CUTOFF_FORMAT) + "）");
        }
        if (schedule.getBookedCount() >= schedule.getCapacity()) {
            throw new BusinessException("APPOINTMENT_FULL", "預約人數已達上限");
        }


        String idHash = crypto.hash(nationalId);
        String birthHash = crypto.hashBirthDate(nationalId, input.birthDate());
        Optional<Patient> existing = patients.findByNationalIdHash(idHash);
        Patient patient;
        if (existing.isEmpty()) {
            if (input.contact() == null || input.contact().isBlank()) {
                throw BusinessException.badRequest("CONTACT_REQUIRED", "首次掛號請填寫手機號碼");
            }
            patient = new Patient();
            patient.setName(name);
            patient.setContact(NationalIdValidator.normalizeMobile(input.contact()));
            patient.setNationalIdHash(idHash);
            patient.setNationalIdEncrypted(crypto.encrypt(nationalId));
            patient.setBirthDateHash(birthHash);
            patient = patients.save(patient);
        } else {
            patient = existing.get();
            // 病患資料必須「姓名＋出生日期」都相符，避免他人只憑身分證字號冒名掛號。
            verifyIdentity(patient, name, birthHash, true);
            if (contactMode == ContactMode.UPDATE) {
                if (input.contact() == null || input.contact().isBlank()) {
                    throw BusinessException.badRequest("CONTACT_REQUIRED", "選擇更新電話時，請填寫新的手機號碼");
                }
                patient.setContact(NationalIdValidator.normalizeMobile(input.contact()));
            }
        }

        if (appointments.existsByPatientIdAndDoctorScheduleIdAndStatus(
                patient.getId(), schedule.getId(), AppointmentStatus.BOOKED)) {
            throw new BusinessException("DUPLICATE_APPOINTMENT", "不可重複預約");
        }

        //產生看診序號
        int queue = schedule.getNextQueueNumber();
        Appointment ap = new Appointment();
        ap.setAppointmentId(UUID.randomUUID().toString());
        ap.setPatient(patient);
        ap.setDoctor(schedule.getDoctor());
        ap.setDoctorSchedule(schedule);
        ap.setQueueNumber(queue);
        try {
            appointments.saveAndFlush(ap);
        } catch (DataIntegrityViolationException e) {
            throw new BusinessException("DUPLICATE_APPOINTMENT", "不可重複預約");
        }
        schedule.setBookedCount(schedule.getBookedCount() + 1);
        schedule.setNextQueueNumber(queue + 1);
        return view(ap, clinic.timeSlots());
    }

    /** 病患查詢自己今天起的有效掛號；身分證字號、身分證+生日、姓名 不符時回傳空清單(不透露病患是否存在)。 */
    @Transactional(readOnly = true)
    public List<AppointmentView> search(PatientIdentityRequest request) {
        String nationalId = NationalIdValidator.normalize(request.nationalId());
        NationalIdValidator.checkBirthDate(request.birthDate(), clinic.today());
        Optional<Patient> patient = patients.findByNationalIdHash(crypto.hash(nationalId))
                .filter(p -> matches(p, request.name().trim(),
                        crypto.hashBirthDate(nationalId, request.birthDate())));
        if (patient.isEmpty()) {
            return List.of();
        }
        var slots = clinic.timeSlots();
        return appointments.findActiveByPatient(patient.get().getId(), clinic.today()).stream()
                .map(a -> view(a, slots))
                .toList();
    }

    /** 病患本人取消：姓名、身分證字號、出生日期都必須相符；不符時與「查無掛號」回應相同。 */
    @Transactional
    public void cancelByPatient(String appointmentId, PatientIdentityRequest request) {
        String nationalId = NationalIdValidator.normalize(request.nationalId());
        NationalIdValidator.checkBirthDate(request.birthDate(), clinic.today());
        String idHash = crypto.hash(nationalId);
        String birthHash = crypto.hashBirthDate(nationalId, request.birthDate());
        String name = request.name().trim();

        cancel(appointmentId, CancelledBy.PATIENT, (appointment, schedule) -> {
            Patient patient = appointment.getPatient();
            if (!patient.getNationalIdHash().equals(idHash) || !matches(patient, name, birthHash)) {
                throw BusinessException.notFound("找不到掛號紀錄");
            }
            LocalDateTime cutoff = clinic.cutoffOf(schedule.getScheduleDate(), schedule.getTimeSlot());
            if (!clinic.isBeforeCutoff(cutoff)) {
                throw new BusinessException("CANCEL_CLOSED",
                        "已超過取消截止時間（" + cutoff.format(CUTOFF_FORMAT) + "），請直接聯絡診所");
            }
        });
    }

    /** 管理員代為取消（例如病患來電）；看診日當天結束前都可取消。 */
    @Transactional
    public void cancelByAdmin(String appointmentId) {
        cancel(appointmentId, CancelledBy.ADMIN, (appointment, schedule) -> {
            if (schedule.getScheduleDate().isBefore(clinic.today())) {
                throw new BusinessException("SCHEDULE_EXPIRED", "看診日期已過，無法取消");
            }
        });
        audit.record("APPOINTMENT_CANCEL", "APPOINTMENT", appointmentId, null);
    }

    private interface CancelCheck {
        void verify(Appointment appointment, DoctorSchedule schedule);
    }

    /**
     * 鎖定順序與掛號相同：先鎖診次、再鎖掛號，避免死結；
     * 鎖定後才讀取並檢查掛號狀態，同一筆掛號被同時取消時只有一個請求會成功。
     */
    private void cancel(String appointmentId, CancelledBy cancelledBy, CancelCheck check) {
        Long scheduleId = appointments.findScheduleIdByAppointmentId(appointmentId)
                .orElseThrow(() -> BusinessException.notFound("找不到掛號紀錄"));
        DoctorSchedule schedule = schedules.findByIdForUpdate(scheduleId)
                .orElseThrow(() -> BusinessException.notFound("找不到掛號紀錄"));
        Appointment appointment = appointments.findByAppointmentIdForUpdate(appointmentId)
                .orElseThrow(() -> BusinessException.notFound("找不到掛號紀錄"));

        check.verify(appointment, schedule);
        if (appointment.getStatus() == AppointmentStatus.CANCELLED) {
            throw new BusinessException("ALREADY_CANCELLED", "此掛號已取消");
        }
        appointment.setStatus(AppointmentStatus.CANCELLED);
        appointment.setCancelledAt(clinic.now());
        appointment.setCancelledBy(cancelledBy);
        if (schedule.getBookedCount() > 0) {
            schedule.setBookedCount(schedule.getBookedCount() - 1);
        }
    }

    private void verifyIdentity(Patient patient, String name, String birthHash, boolean adoptMissingBirthDate) {
        if (!patient.getName().trim().equals(name)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "PATIENT_IDENTITY_MISMATCH", IDENTITY_MISMATCH);
        }
        if (patient.getBirthDateHash() == null && adoptMissingBirthDate) {
            // 改版前建立的病患沒有出生日期，第一次掛號時補登。
            patient.setBirthDateHash(birthHash);
        } else if (!birthHash.equals(patient.getBirthDateHash())) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "PATIENT_IDENTITY_MISMATCH", IDENTITY_MISMATCH);
        }
    }

    private static boolean matches(Patient patient, String name, String birthHash) {
        return patient.getName().trim().equals(name) && birthHash.equals(patient.getBirthDateHash());
    }

    private AppointmentView view(Appointment a, Map<TimeSlot, TimeSlotSetting> slots) {
        DoctorSchedule s = a.getDoctorSchedule();
        TimeSlotSetting slot = slots.get(s.getTimeSlot());
        LocalDateTime cutoff = s.getScheduleDate().atTime(slot.getBookingCutoff());
        boolean cancellable = a.getStatus() == AppointmentStatus.BOOKED && clinic.isBeforeCutoff(cutoff);
        return new AppointmentView(
                a.getAppointmentId(),
                a.getPatient().getName(),
                a.getDoctor().getName(),
                a.getDoctor().getTitle(),
                a.getDoctor().getDepartment(),
                s.getScheduleDate(),
                s.getTimeSlot(),
                slot.getStartTime(),
                slot.getEndTime(),
                a.getQueueNumber(),
                a.getStatus(),
                s.getStatus(),
                s.getStatus() == ScheduleStatus.CLOSED ? s.getClosureReason() : null,
                cutoff,
                cancellable);
    }

}
