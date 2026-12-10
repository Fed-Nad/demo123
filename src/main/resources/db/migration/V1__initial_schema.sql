CREATE TABLE IF NOT EXISTS doctors (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50) NOT NULL,
    department VARCHAR(100),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME NOT NULL
    DEFAULT CURRENT_TIMESTAMP
    )
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;


CREATE TABLE IF NOT EXISTS patients (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(50) NOT NULL,
    national_id_encrypted VARCHAR(512) NOT NULL,
    national_id_hash CHAR(64) NOT NULL UNIQUE,
    contact VARCHAR(30) NOT NULL,
    created_at DATETIME NOT NULL
    DEFAULT CURRENT_TIMESTAMP
    )
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;


CREATE TABLE IF NOT EXISTS doctors_weekly_schedules (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    doctor_id BIGINT NOT NULL,
    weekday INT NOT NULL
    COMMENT '1=Monday, 7=Sunday',
    time_slot ENUM(
        'MORNING',
        'AFTERNOON',
        'EVENING') NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE DEFAULT NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,

    created_at DATETIME NOT NULL
    DEFAULT CURRENT_TIMESTAMP,

    FOREIGN KEY (doctor_id)
    REFERENCES doctors(id),

    UNIQUE KEY uk_weekly_schedule (
         doctor_id, weekday, time_slot, effective_from),

    CHECK (weekday BETWEEN 1 AND 7),
    CHECK (effective_to IS NULL
         OR effective_to >= effective_from)
    )
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;


CREATE TABLE IF NOT EXISTS doctor_schedules (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    doctor_id BIGINT NOT NULL,
    schedule_date DATE NOT NULL,
    time_slot ENUM('MORNING', 'AFTERNOON', 'EVENING') NOT NULL,
    capacity INT NOT NULL DEFAULT 20,
    booked_count INT NOT NULL DEFAULT 0,
    next_queue_number INT NOT NULL DEFAULT 1,
    status ENUM('OPEN', 'CLOSED') NOT NULL DEFAULT 'OPEN',

    closure_reason VARCHAR(255) DEFAULT NULL,
    closed_at DATETIME DEFAULT NULL,
    created_at DATETIME NOT NULL
    DEFAULT CURRENT_TIMESTAMP,

    FOREIGN KEY (doctor_id)
        REFERENCES doctors(id),

    CONSTRAINT uk_doctor_date_timeslot
        UNIQUE (doctor_id, schedule_date, time_slot),

    CHECK (capacity > 0),
    CHECK (booked_count >= 0 AND booked_count <= capacity)
    )
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;


CREATE TABLE IF NOT EXISTS appointments (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    appointment_id CHAR(36) NOT NULL UNIQUE,
    patient_id BIGINT NOT NULL,
    doctor_id BIGINT NOT NULL,
    doctor_schedule_id BIGINT NOT NULL,
    queue_number INT NOT NULL,
    status ENUM('BOOKED', 'CANCELLED') NOT NULL
    DEFAULT 'BOOKED',
    created_at DATETIME NOT NULL
    DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_appointment_patient
    FOREIGN KEY (patient_id)
    REFERENCES patients(id),
    CONSTRAINT fk_appointment_doctor
    FOREIGN KEY (doctor_id)
    REFERENCES doctors(id),
    CONSTRAINT fk_appointment_schedule
    FOREIGN KEY (doctor_schedule_id)
    REFERENCES doctor_schedules(id),

    CONSTRAINT uk_patient_schedule
    UNIQUE (patient_id, doctor_schedule_id,status),
    CONSTRAINT uk_schedule_queue
    UNIQUE (doctor_schedule_id, queue_number),

    INDEX idx_appointment_patient (patient_id),
    INDEX idx_appointment_doctor (doctor_id)
    )
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;


CREATE TABLE IF NOT EXISTS holidays (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    holiday_date DATE NOT NULL UNIQUE,
    holiday_name VARCHAR(100) NOT NULL,
    holiday_type ENUM('NATIONAL', 'OTHER') NOT NULL
    DEFAULT 'NATIONAL',
    created_at DATETIME NOT NULL
    DEFAULT CURRENT_TIMESTAMP,

    CHECK (holiday_date >= '2026-01-01')
    )
    CHARACTER SET utf8mb4
    COLLATE utf8mb4_unicode_ci;