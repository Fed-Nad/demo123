package com.sample.clinic_system.enums;

/** ADMIN：管理者停診；SYSTEM：因假日、醫師停用或班表異動由系統關閉，條件恢復時可自動重新開放。 */
public enum CloseSource {
    ADMIN,
    SYSTEM
}
