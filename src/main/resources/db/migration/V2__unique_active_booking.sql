-- booked_flag :在 BOOKED 時為 1，其餘為 NULL -> 限制:同病人、同診次、只能有一筆 BOOKED
   -- 目的:避免同診次被重複掛號
ALTER TABLE appointments
    ADD COLUMN booked_flag TINYINT
        GENERATED ALWAYS AS (CASE WHEN status = 'BOOKED' THEN 1 ELSE NULL END) STORED,
    ADD CONSTRAINT uk_patient_schedule_booked
        UNIQUE (patient_id, doctor_schedule_id, booked_flag),
    DROP INDEX uk_patient_schedule;
