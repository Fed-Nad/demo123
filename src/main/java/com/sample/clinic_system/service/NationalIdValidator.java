package com.sample.clinic_system.service;

import com.sample.clinic_system.exception.BusinessException;
import java.time.LocalDate;
import java.util.regex.Pattern;

/**  Pattern.compile()
 * 格式-病患身分驗證:身分證字號、出生日期、手機號碼）。
 */

public final class NationalIdValidator {
    private static final Pattern NATIONAL_ID = Pattern.compile("^[A-Z][12][0-9]{8}$");
    private static final Pattern MOBILE = Pattern.compile("^09[0-9]{8}$");
    private static final String LETTERS = "ABCDEFGHJKLMNPQRSTUVXYWZIO";

    private NationalIdValidator() { }


    public static String normalize(String raw) {
        String id = raw == null ? "" : raw.trim().toUpperCase();
        if (!isValid(id)) {
            throw BusinessException.badRequest("INVALID_NATIONAL_ID", "身分證字號格式或檢查碼錯誤");
        }
        return id;
    }
    public static boolean isValid(String id) {
        if (id == null || !NATIONAL_ID.matcher(id).matches()) {
            return false;
        }
        int n = LETTERS.indexOf(id.charAt(0)) + 10;
        int sum = n / 10 + (n % 10) * 9;
        for (int i = 1; i < 9; i++) {
            sum += (id.charAt(i) - '0') * (9 - i);
        }
        sum += id.charAt(9) - '0';
        return sum % 10 == 0;
    }

    public static void checkBirthDate(LocalDate birthDate, LocalDate today) {
        if (birthDate == null || birthDate.isAfter(today) || birthDate.isBefore(LocalDate.of(1900, 1, 1))) {
            throw BusinessException.badRequest("INVALID_BIRTH_DATE", "出生日期不正確");
        }
    }

    /** 電話格式可接受"空白"及"-" */
    public static String normalizeMobile(String raw) {
        String phone = raw == null ? "" : raw.replaceAll("[\\s-]", "");
        if (!MOBILE.matcher(phone).matches()) {
            throw BusinessException.badRequest("INVALID_CONTACT", "手機號碼格式錯誤，請輸入 09 開頭的 10 碼號碼");
        }
        return phone;
    }
}
