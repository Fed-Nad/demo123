package com.sample.clinic_system.DTO;

import com.sample.clinic_system.enums.TimeSlot;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * 排班對帳結果（預覽或已套用）。
 * conflicts：已有人掛號、系統不會自動處理的診次，需管理者自行決定（例如停診並電話通知）。
 */
public record SchedulePlan(
        boolean applied,
        LocalDate fromDate,
        LocalDate toDate,
        List<Item> created,
        List<Item> removed,
        List<Item> reopened,
        List<Item> capacityChanged,
        List<Item> conflicts) {

    public record Item(Long scheduleId, String doctorName, LocalDate date, TimeSlot timeSlot,
                       Integer capacity, Integer bookedCount, String note) {
    }

    public static SchedulePlan empty(boolean applied, LocalDate from, LocalDate to) {
        return new SchedulePlan(applied, from, to, new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                new ArrayList<>(), new ArrayList<>());
    }

    public boolean hasChanges() {
        return !created.isEmpty() || !removed.isEmpty() || !reopened.isEmpty() || !capacityChanged.isEmpty();
    }

    public String summary() {
        return "新增 " + created.size() + "、移除／關閉 " + removed.size() + "、重新開放 " + reopened.size()
                + "、調整名額 " + capacityChanged.size() + "、需處理 " + conflicts.size();
    }
}
