package com.sample.clinic_system.flow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sample.clinic_system.support.IntegrationTestBase;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;

class AdminFlowTest extends IntegrationTestBase {
    private static final String BIRTH = "1985-02-03";

    // ===== 登入、權限 =====

    @Test
    void adminEndpointsRequireLoginAndCsrf() throws Exception {
        mvc.perform(get("/admin/doctors"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mvc.perform(get("/admin/auth/csrf"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").isNotEmpty());

        MockHttpSession session = admin();
        mvc.perform(post("/admin/doctors").session(session).contentType(MediaType.APPLICATION_JSON)
                        .content(toJson(Map.of("name", "沒有CSRF"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        mvc.perform(adminJson(post("/admin/doctors"), session, Map.of("name", uniqueName("有CSRF"))))
                .andExpect(status().isOk());

        mvc.perform(adminJson(post("/admin/auth/logout"), session, null)).andExpect(status().isOk());
        mvc.perform(get("/admin/doctors").session(session)).andExpect(status().isUnauthorized());
    }

    @Test
    void newAdminMustChangePasswordAndFailedLoginsLockAccount() throws Exception {
        MockHttpSession session = admin();
        String username = uniqueName("staff");
        mvc.perform(adminJson(post("/admin/users"), session, Map.of("username", username, "password", "short")))
                .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        mvc.perform(adminJson(post("/admin/users"), session, Map.of("username", username, "password", "Temp12345")))
                .andExpect(status().isOk());

        MockHttpSession staff = login(username, "Temp12345");
        mvc.perform(get("/admin/auth/me").session(staff))
                .andExpect(jsonPath("$.data.mustChangePassword").value(true));
        mvc.perform(get("/admin/doctors").session(staff))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
        mvc.perform(adminJson(put("/admin/auth/password"), staff,
                        Map.of("currentPassword", "Temp12345", "newPassword", "Staff2026ok")))
                .andExpect(status().isOk());
        mvc.perform(get("/admin/doctors").session(staff)).andExpect(status().isOk());

        // 擁有者：只有擁有者能新增、刪除管理者；沒有人能重設別人的密碼。
        mvc.perform(get("/admin/auth/me").session(session)).andExpect(jsonPath("$.data.owner").value(true));
        mvc.perform(get("/admin/auth/me").session(staff)).andExpect(jsonPath("$.data.owner").value(false));
        mvc.perform(adminJson(post("/admin/users"), staff, Map.of("username", uniqueName("x"), "password", "Temp12345")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("OWNER_ONLY"));
        List<Number> ownerIds = read(mvc.perform(get("/admin/users").session(staff)).andReturn(),
                "$.data[?(@.owner == true)].id");
        assertThat(ownerIds).hasSize(1);
        long ownerId = ownerIds.get(0).longValue();
        mvc.perform(adminJson(delete("/admin/users/" + ownerId), staff, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("OWNER_ONLY"));
        mvc.perform(adminJson(post("/admin/users/" + ownerId + "/reset-password"), staff,
                        Map.of("newPassword", "Hijack2026ok")))
                .andExpect(status().is4xxClientError());
        mvc.perform(postJson("/admin/auth/login", Map.of("username", "admin", "password", "Hijack2026ok")))
                .andExpect(status().isUnauthorized());

        String temp = uniqueName("temp");
        mvc.perform(adminJson(post("/admin/users"), session, Map.of("username", temp, "password", "Temp12345")))
                .andExpect(status().isOk());
        List<Number> tempIds = read(mvc.perform(get("/admin/users").session(session)).andReturn(),
                "$.data[?(@.username == '" + temp + "')].id");
        long tempId = tempIds.get(0).longValue();
        mvc.perform(adminJson(delete("/admin/users/" + tempId), session, null)).andExpect(status().isOk());

        for (int i = 0; i < 5; i++) {
            mvc.perform(postJson("/admin/auth/login", Map.of("username", username, "password", "wrong-pass1")))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
        mvc.perform(postJson("/admin/auth/login", Map.of("username", username, "password", "Staff2026ok")))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
        mvc.perform(postJson("/admin/auth/login", Map.of("username", "nobody", "password", "whatever1")))
                .andExpect(status().isUnauthorized());
    }

    // ===== 醫師、週班表、自動排班 =====

    @Test
    void weeklySchedulePreviewDoesNotPersistAndApplyGeneratesSchedules() throws Exception {
        MockHttpSession session = admin();
        long doctorId = createDoctor(session, uniqueName("週三醫師"));
        Map<String, Object> template = Map.of("doctorId", doctorId, "weekday", 3, "timeSlot", "MORNING",
                "capacity", 10, "effectiveFrom", "2027-03-01");

        MvcResult preview = mvc.perform(adminJson(post("/admin/weekly-schedules?dryRun=true"), session, template))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dryRun").value(true))
                .andReturn();
        List<Object> previewCreated = read(preview, "$.data.plan.created[?(@.doctorName == '"
                + doctorName(session, doctorId) + "')]");
        assertThat(previewCreated).hasSize(8); // 2027-03-10 ~ 2027-04-28 的每個週三
        mvc.perform(get("/admin/weekly-schedules?doctorId=" + doctorId).session(session))
                .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/admin/schedules?doctorId=" + doctorId).session(session))
                .andExpect(jsonPath("$.data.length()").value(0));

        MvcResult applied = mvc.perform(adminJson(post("/admin/weekly-schedules"), session, template))
                .andExpect(status().isOk()).andReturn();
        long weeklyId = ((Number) read(applied, "$.data.weeklySchedule.id")).longValue();
        mvc.perform(get("/admin/schedules?doctorId=" + doctorId).session(session))
                .andExpect(jsonPath("$.data.length()").value(8))
                .andExpect(jsonPath("$.data[0].capacity").value(10))
                .andExpect(jsonPath("$.data[0].source").value("AUTO"));

        // 重疊的班表會被拒絕
        mvc.perform(adminJson(post("/admin/weekly-schedules"), session, template))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_WEEKLY_SCHEDULE"));

        // 3/17 有人掛號後停用班表：有掛號的診次保留並列為需處理，其餘移除
        long booked = scheduleIdOn(session, doctorId, "2027-03-17");
        book(booked, uniqueName("病患"), nationalId(), "0911555666");
        MvcResult deactivated = mvc.perform(adminJson(patch("/admin/weekly-schedules/" + weeklyId + "/active"), session,
                        Map.of("active", false)))
                .andExpect(status().isOk()).andReturn();
        List<Object> conflicts = read(deactivated, "$.data.plan.conflicts[?(@.scheduleId == " + booked + ")]");
        assertThat(conflicts).hasSize(1);
        mvc.perform(get("/admin/schedules?doctorId=" + doctorId).session(session))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(booked))
                .andExpect(jsonPath("$.data[0].status").value("OPEN"));
    }

    @Test
    void templateCapacityChangesRespectBookingsAndManualOverrides() throws Exception {
        MockHttpSession session = admin();
        long doctorId = createDoctor(session, uniqueName("週四醫師"));
        Map<String, Object> template = new java.util.HashMap<>(Map.of("doctorId", doctorId, "weekday", 4,
                "timeSlot", "AFTERNOON", "capacity", 10, "effectiveFrom", "2027-03-01"));
        MvcResult created = mvc.perform(adminJson(post("/admin/weekly-schedules"), session, template)).andReturn();
        long weeklyId = ((Number) read(created, "$.data.weeklySchedule.id")).longValue();

        long withBookings = scheduleIdOn(session, doctorId, "2027-03-11");
        book(withBookings, uniqueName("甲"), nationalId(), "0911000001");
        book(withBookings, uniqueName("乙"), nationalId(), "0911000002");
        long manual = scheduleIdOn(session, doctorId, "2027-03-18");
        mvc.perform(adminJson(patch("/admin/schedules/" + manual + "/capacity"), session, Map.of("capacity", 7)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("MANUAL"));
        mvc.perform(adminJson(patch("/admin/schedules/" + withBookings + "/capacity"), session, Map.of("capacity", 1)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAPACITY_BELOW_BOOKED"));

        template.put("capacity", 1);
        MvcResult updated = mvc.perform(adminJson(put("/admin/weekly-schedules/" + weeklyId), session, template))
                .andExpect(status().isOk()).andReturn();
        List<Object> conflict = read(updated, "$.data.plan.conflicts[?(@.scheduleId == " + withBookings + ")]");
        assertThat(conflict).hasSize(1);
        mvc.perform(get("/admin/schedules/" + withBookings).session(session))
                .andExpect(jsonPath("$.data.capacity").value(10));
        mvc.perform(get("/admin/schedules/" + manual).session(session))
                .andExpect(jsonPath("$.data.capacity").value(7));
        long other = scheduleIdOn(session, doctorId, "2027-03-25");
        mvc.perform(get("/admin/schedules/" + other).session(session))
                .andExpect(jsonPath("$.data.capacity").value(1));
    }

    // ===== 假日、醫師停用 =====

    @Test
    void addingHolidayClosesSchedulesAndListsPatients_deletingReopens() throws Exception {
        MockHttpSession session = admin();
        long doctorId = createDoctor(session, uniqueName("週五醫師"));
        mvc.perform(adminJson(post("/admin/weekly-schedules"), session, Map.of("doctorId", doctorId, "weekday", 5,
                "timeSlot", "MORNING", "capacity", 10, "effectiveFrom", "2027-03-01"))).andExpect(status().isOk());
        long scheduleId = scheduleIdOn(session, doctorId, "2027-03-19");
        String patientName = uniqueName("假日病患");
        book(scheduleId, patientName, nationalId(), "0955123456");

        MvcResult created = mvc.perform(adminJson(post("/admin/holidays"), session,
                        Map.of("date", "2027-03-19", "name", "院內消毒", "type", "CLINIC_CLOSED")))
                .andExpect(status().isOk()).andReturn();
        List<String> contacts = read(created, "$.data.closedSchedules[?(@.schedule.id == " + scheduleId
                + ")].appointments[*].patientContact");
        assertThat(contacts).containsExactly("0955123456");
        mvc.perform(get("/schedules/{id}/availability", scheduleId))
                .andExpect(jsonPath("$.data.status").value("CLOSED"))
                .andExpect(jsonPath("$.data.closureReason").value("休診：院內消毒"));

        long holidayId = ((Number) read(created, "$.data.holiday.id")).longValue();
        MvcResult deleted = mvc.perform(adminJson(delete("/admin/holidays/" + holidayId), session, null))
                .andExpect(status().isOk()).andReturn();
        List<Object> reopened = read(deleted, "$.data.plan.reopened[?(@.scheduleId == " + scheduleId + ")]");
        assertThat(reopened).hasSize(1);
        mvc.perform(get("/schedules/{id}/availability", scheduleId))
                .andExpect(jsonPath("$.data.status").value("OPEN"));
    }

    @Test
    void deactivatingDoctorClosesFutureSchedules_reactivatingReopens() throws Exception {
        MockHttpSession session = admin();
        String name = uniqueName("週二醫師");
        long doctorId = createDoctor(session, name);
        mvc.perform(adminJson(post("/admin/weekly-schedules"), session, Map.of("doctorId", doctorId, "weekday", 2,
                "timeSlot", "EVENING", "capacity", 10, "effectiveFrom", "2027-03-01"))).andExpect(status().isOk());
        long scheduleId = scheduleIdOn(session, doctorId, "2027-03-16");
        book(scheduleId, uniqueName("病患"), nationalId(), "0966000111");

        MvcResult off = mvc.perform(adminJson(patch("/admin/doctors/" + doctorId + "/active"), session,
                        Map.of("active", false)))
                .andExpect(status().isOk()).andReturn();
        List<Object> closed = read(off, "$.data.closedSchedules");
        assertThat(closed).hasSize(7); // 3/9 ~ 4/27 的週二，扣除 4/6 清明節補假
        List<Object> affected = read(off, "$.data.closedSchedules[?(@.schedule.id == " + scheduleId + ")].appointments[*]");
        assertThat(affected).hasSize(1);
        assertThat(mvc.perform(get("/doctors")).andReturn().getResponse().getContentAsString()).doesNotContain(name);

        MvcResult on = mvc.perform(adminJson(patch("/admin/doctors/" + doctorId + "/active"), session,
                        Map.of("active", true)))
                .andExpect(status().isOk()).andReturn();
        List<Object> reopened = read(on, "$.data.plan.reopened[?(@.doctorName == '" + name + "')]");
        assertThat(reopened).hasSize(7);
    }

    // ===== 診次管理、名單、匯出、搜尋、操作紀錄 =====

    @Test
    void manualScheduleCloseReopenExportAndSearch() throws Exception {
        MockHttpSession session = admin();
        long doctorId = createDoctor(session, uniqueName("手動醫師"));
        MvcResult created = mvc.perform(adminJson(post("/admin/schedules"), session,
                        Map.of("doctorId", doctorId, "scheduleDate", "2027-03-14", "timeSlot", "MORNING", "capacity", 3)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("MANUAL"))
                .andReturn();
        long scheduleId = ((Number) read(created, "$.data.id")).longValue();
        mvc.perform(adminJson(post("/admin/schedules"), session,
                        Map.of("doctorId", doctorId, "scheduleDate", "2027-03-14", "timeSlot", "MORNING")))
                .andExpect(jsonPath("$.code").value("DUPLICATE_SCHEDULE"));
        mvc.perform(adminJson(post("/admin/schedules"), session,
                        Map.of("doctorId", doctorId, "scheduleDate", "2027-03-14", "timeSlot", "EVENING", "capacity", 999)))
                .andExpect(jsonPath("$.code").value("INVALID_CAPACITY"));

        String patientName = uniqueName("名單病患");
        book(scheduleId, patientName, nationalId(), "0977888999");

        MvcResult closed = mvc.perform(adminJson(patch("/admin/schedules/" + scheduleId + "/close"), session,
                        Map.of("reason", "醫師開會")))
                .andExpect(status().isOk()).andReturn();
        assertThat((List<String>) read(closed, "$.data.appointments[*].patientContact")).containsExactly("0977888999");
        mvc.perform(postJson("/appointments", booking(scheduleId, patient(uniqueName("x"), nationalId(), BIRTH, null, "0911111111"))))
                .andExpect(jsonPath("$.code").value("SCHEDULE_CLOSED"));
        mvc.perform(adminJson(patch("/admin/schedules/" + scheduleId + "/reopen"), session, null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("OPEN"));

        MvcResult csv = mvc.perform(get("/admin/schedules/" + scheduleId + "/appointments/export").session(session))
                .andExpect(status().isOk()).andReturn();
        String text = csv.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(text).startsWith("﻿看診日期").contains(patientName, "0977888999");

        // 姓名、電話須完整相符；只輸入部分不會查到。
        mvc.perform(get("/admin/appointments?contact=0977-888-999").session(session))
                .andExpect(jsonPath("$.data[?(@.patientName == '" + patientName + "')]").exists());
        mvc.perform(get("/admin/appointments").param("patientName", patientName).session(session))
                .andExpect(jsonPath("$.data[?(@.patientName == '" + patientName + "')]").exists());
        mvc.perform(get("/admin/appointments?contact=888999").session(session))
                .andExpect(jsonPath("$.data[?(@.patientName == '" + patientName + "')]").doesNotExist());
        mvc.perform(get("/admin/appointments").param("patientName", patientName.substring(0, 2)).session(session))
                .andExpect(jsonPath("$.data[?(@.patientName == '" + patientName + "')]").doesNotExist());
        mvc.perform(get("/admin/audit-logs").session(session))
                .andExpect(jsonPath("$.data.items[?(@.action == 'SCHEDULE_CLOSE')]").exists());
    }

    // ===== 診所設定 =====

    @Test
    void settingsPreviewAndApplyChangeGeneratedSchedules() throws Exception {
        MockHttpSession session = admin();
        String name = uniqueName("週六醫師");
        long doctorId = createDoctor(session, name);
        mvc.perform(adminJson(post("/admin/weekly-schedules"), session, Map.of("doctorId", doctorId, "weekday", 6,
                "timeSlot", "MORNING", "capacity", 10, "effectiveFrom", "2027-03-01"))).andExpect(status().isOk());
        mvc.perform(get("/admin/schedules?doctorId=" + doctorId).session(session))
                .andExpect(jsonPath("$.data.length()").value(7)); // 3/13 ~ 4/24 的週六，5/1 勞動節除外

        List<Map<String, Object>> slots = List.of(
                Map.of("timeSlot", "MORNING", "startTime", "09:00", "endTime", "12:00", "bookingCutoff", "08:00"),
                Map.of("timeSlot", "AFTERNOON", "startTime", "14:00", "endTime", "17:00", "bookingCutoff", "12:00"),
                Map.of("timeSlot", "EVENING", "startTime", "18:00", "endTime", "21:00", "bookingCutoff", "17:00"));
        Map<String, Object> weekdaysOnly = Map.of("clinicName", "測試診所", "openWeekdays", List.of(1, 2, 3, 4, 5),
                "weeksAhead", 8, "defaultCapacity", 20, "maxCapacity", 50, "timeSlots", slots);

        MvcResult preview = mvc.perform(adminJson(put("/admin/settings?dryRun=true"), session, weekdaysOnly))
                .andExpect(status().isOk()).andReturn();
        assertThat((List<Object>) read(preview, "$.data.plan.removed[?(@.doctorName == '" + name + "')]")).hasSize(7);
        mvc.perform(get("/admin/settings").session(session))
                .andExpect(jsonPath("$.data.openWeekdays.length()").value(6));

        mvc.perform(adminJson(put("/admin/settings"), session, weekdaysOnly)).andExpect(status().isOk());
        mvc.perform(get("/admin/schedules?doctorId=" + doctorId).session(session))
                .andExpect(jsonPath("$.data.length()").value(0));
        mvc.perform(get("/clinic/info")).andExpect(jsonPath("$.data.clinicName").value("測試診所"));
        mvc.perform(get("/admin/auth/me").session(session)).andExpect(jsonPath("$.data.setupCompleted").value(true));

        Map<String, Object> restore = new java.util.HashMap<>(weekdaysOnly);
        restore.put("openWeekdays", List.of(1, 2, 3, 4, 5, 6));
        mvc.perform(adminJson(put("/admin/settings"), session, restore)).andExpect(status().isOk());
        mvc.perform(get("/admin/schedules?doctorId=" + doctorId).session(session))
                .andExpect(jsonPath("$.data.length()").value(7));
    }

    // ===== helpers =====

    private long createDoctor(MockHttpSession session, String name) throws Exception {
        MvcResult r = mvc.perform(adminJson(post("/admin/doctors"), session,
                        Map.of("name", name, "title", "醫師", "department", "內科", "specialty", "高血壓", "sortOrder", 1)))
                .andExpect(status().isOk()).andReturn();
        return ((Number) read(r, "$.data.id")).longValue();
    }

    private String doctorName(MockHttpSession session, long doctorId) throws Exception {
        return read(mvc.perform(get("/admin/doctors/" + doctorId).session(session)).andReturn(), "$.data.name");
    }

    private long scheduleIdOn(MockHttpSession session, long doctorId, String date) throws Exception {
        MvcResult r = mvc.perform(get("/admin/schedules?doctorId=" + doctorId + "&from=" + date + "&to=" + date)
                .session(session)).andReturn();
        List<Number> ids = read(r, "$.data[*].id");
        assertThat(ids).hasSize(1);
        return ids.get(0).longValue();
    }

    private void book(long scheduleId, String name, String nationalId, String phone) throws Exception {
        mvc.perform(postJson("/appointments", booking(scheduleId, patient(name, nationalId, BIRTH, null, phone))))
                .andExpect(status().isOk());
    }
}
