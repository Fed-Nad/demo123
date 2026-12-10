package com.sample.clinic_system.service;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HexFormat;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;


@Service
public class CryptoService {
    //建立rando生產表、以及宣告一個"key"的byte陣列變數
    private static final SecureRandom RANDOM = new SecureRandom();
    private final byte[] key;

    /** 確認 身分證金鑰 正確 > 作為後續加密及雜湊時使用 */
    public CryptoService(@Value("${NATIONAL_ID_AES_KEY}") String encoded) {
        byte[] decoded;
        try { decoded = Base64.getDecoder().decode(encoded == null ? "" : encoded.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("NATIONAL_ID_AES_KEY 不是有效的 Base64 字串", e);
        }
        if (decoded.length != 32) {
            throw new IllegalStateException("NATIONAL_ID_AES_KEY 必須是 32 bytes（Base64 編碼），目前為 "
                    + decoded.length + " bytes");
        }
        this.key = decoded;
    }


    /** 身分證字號以 AES-256-GCM 加密 >> 用於註記成patient資料表的資料 */
    public String encrypt(String value) {
        try {
            //生成一個12byte的亂數陣列
            byte[] iv = new byte[12];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            return Base64.getEncoder().encodeToString(iv) + ":"
                    + Base64.getEncoder().encodeToString(c.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("無法加密個資", e);
        }
    }

    public String hash(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }


    /** 身分證字號+生日的 HMAC-SHA-256 雜湊 >> 用於之後病患查詢資料時的身分驗證(避免只拿片面資料即可獲取他人個資)。 */
    public String hashBirthDate(String nationalId, LocalDate birthDate) {
        return hash("birth:" + nationalId + ":" + birthDate);
    }
}
