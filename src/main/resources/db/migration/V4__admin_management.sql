-- 管理端改版：醫師／週班表／診次欄位擴充、診所設定、時段設定、管理者帳號、操作紀錄。
-- 已部署環境請勿修改本檔；後續結構變更請新增 V5 以後的 migration。

-- ===== 醫師：對外顯示資料 =====
ALTER TABLE doctors
    ADD COLUMN title VARCHAR(50) DEFAULT NULL AFTER name,
    ADD COLUMN specialty VARCHAR(255) DEFAULT NULL AFTER department,
    ADD COLUMN intro TEXT DEFAULT NULL AFTER specialty,
    ADD COLUMN sort_order INT NOT NULL DEFAULT 0 AFTER intro,
    ADD COLUMN updated_at DATETIME DEFAULT NULL;

-- ===== 週班表：每筆班表各自設定名額 =====
ALTER TABLE doctors_weekly_schedules
    ADD COLUMN capacity INT NOT NULL DEFAULT 20 AFTER time_slot,
    ADD COLUMN updated_at DATETIME DEFAULT NULL,
    ADD CONSTRAINT chk_weekly_capacity CHECK (capacity > 0);

-- ===== 診次：來源（自動產生／管理者手動）與停診來源（管理者／系統） =====
-- source = MANUAL：管理者手動建立或手動改過名額，自動排班不會再調整它。
-- close_source = SYSTEM：因假日、醫師停用或班表異動由系統關閉；條件恢復時可由系統重新開放。
ALTER TABLE doctor_schedules
    ADD COLUMN source ENUM('AUTO', 'MANUAL') NOT NULL DEFAULT 'AUTO' AFTER time_slot,
    ADD COLUMN close_source ENUM('ADMIN', 'SYSTEM') DEFAULT NULL AFTER closure_reason,
    ADD COLUMN updated_at DATETIME DEFAULT NULL,
    ADD INDEX idx_schedule_date_status (schedule_date, status);

UPDATE doctor_schedules SET close_source = 'ADMIN' WHERE status = 'CLOSED';

-- ===== 假日：新增「診所自訂休診」 =====
ALTER TABLE holidays
    MODIFY holiday_type ENUM('NATIONAL', 'CLINIC_CLOSED', 'OTHER') NOT NULL DEFAULT 'NATIONAL';

-- ===== 病患：出生日期驗證（只存 HMAC，不存明文）與查詢索引 =====
ALTER TABLE patients
    ADD COLUMN birth_date_hash CHAR(64) DEFAULT NULL AFTER national_id_hash,
    ADD COLUMN updated_at DATETIME DEFAULT NULL,
    ADD INDEX idx_patient_name (name),
    ADD INDEX idx_patient_contact (contact);

-- ===== 掛號：取代 Elasticsearch 的病患查詢索引 =====
ALTER TABLE appointments
    ADD INDEX idx_appointment_patient_status (patient_id, status);

-- ===== 診所設定（單列） =====
CREATE TABLE clinic_settings (
    id TINYINT PRIMARY KEY,
    clinic_name VARCHAR(100) NOT NULL,
    open_weekdays VARCHAR(20) NOT NULL COMMENT '逗號分隔，1=週一 … 7=週日',
    weeks_ahead INT NOT NULL,
    default_capacity INT NOT NULL,
    max_capacity INT NOT NULL,
    setup_completed BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at DATETIME DEFAULT NULL,
    CONSTRAINT chk_settings_single_row CHECK (id = 1),
    CONSTRAINT chk_settings_weeks CHECK (weeks_ahead BETWEEN 1 AND 26),
    CONSTRAINT chk_settings_capacity CHECK (default_capacity > 0 AND default_capacity <= max_capacity)
)
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

INSERT INTO clinic_settings (id, clinic_name, open_weekdays, weeks_ahead, default_capacity, max_capacity, setup_completed)
VALUES (1, '診所', '1,2,3,4,5,6', 8, 20, 50, FALSE);

-- ===== 時段設定：看診時間與掛號／取消截止時間 =====
CREATE TABLE time_slot_settings (
    time_slot ENUM('MORNING', 'AFTERNOON', 'EVENING') PRIMARY KEY,
    start_time TIME NOT NULL,
    end_time TIME NOT NULL,
    booking_cutoff TIME NOT NULL COMMENT '看診當天此時間後不可再掛號或取消',
    updated_at DATETIME DEFAULT NULL,
    CONSTRAINT chk_slot_time CHECK (start_time < end_time)
)
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

INSERT INTO time_slot_settings (time_slot, start_time, end_time, booking_cutoff) VALUES
    ('MORNING',   '09:00:00', '12:00:00', '08:00:00'),
    ('AFTERNOON', '14:00:00', '17:00:00', '12:00:00'),
    ('EVENING',   '18:30:00', '21:30:00', '17:30:00');

-- ===== 管理者帳號 =====
CREATE TABLE admin_users (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(50) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    must_change_password BOOLEAN NOT NULL DEFAULT TRUE,
    failed_attempts INT NOT NULL DEFAULT 0,
    locked_until DATETIME DEFAULT NULL,
    last_login_at DATETIME DEFAULT NULL,
    password_changed_at DATETIME DEFAULT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
)
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;

-- ===== 管理者操作紀錄 =====
CREATE TABLE audit_logs (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(50) NOT NULL,
    action VARCHAR(50) NOT NULL,
    target_type VARCHAR(30) DEFAULT NULL,
    target_id VARCHAR(50) DEFAULT NULL,
    detail VARCHAR(1000) DEFAULT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_audit_created (created_at)
)
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;
