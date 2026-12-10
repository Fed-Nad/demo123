-- 取消掛號稽核：記錄取消時間與取消者（病患本人或管理員）。
ALTER TABLE appointments
    ADD COLUMN cancelled_at DATETIME DEFAULT NULL,
    ADD COLUMN cancelled_by ENUM('PATIENT', 'ADMIN') DEFAULT NULL;
