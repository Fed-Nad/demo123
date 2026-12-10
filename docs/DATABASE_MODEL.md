# 資料表模型

本系統以 MySQL 儲存所有資料（已移除 Elasticsearch），資料表結構由 Flyway migrations 管理（`src/main/resources/db/migration`，V1～V6）。主鍵除 `clinic_settings`（單列，`id` 固定為 1）與 `time_slot_settings`（以時段為主鍵）外皆為 `BIGINT AUTO_INCREMENT`；除掛號編號（UUID）與診次編號外，公開 API 不揭露內部流水號（例如醫師編號）。

## ER diagram

```mermaid
erDiagram
    DOCTORS ||--o{ DOCTORS_WEEKLY_SCHEDULES : "設定每週班表"
    DOCTORS ||--o{ DOCTOR_SCHEDULES : "產生診次"
    DOCTORS ||--o{ APPOINTMENTS : "看診醫師"
    PATIENTS ||--o{ APPOINTMENTS : "建立掛號"
    DOCTOR_SCHEDULES ||--o{ APPOINTMENTS : "包含掛號"

    DOCTORS {
        BIGINT id PK
        VARCHAR name
        VARCHAR title
        VARCHAR department
        VARCHAR specialty
        TEXT intro
        INT sort_order
        BOOLEAN is_active
    }
    PATIENTS {
        BIGINT id PK
        VARCHAR name
        VARCHAR national_id_encrypted
        CHAR national_id_hash UK
        CHAR birth_date_hash
        VARCHAR contact
    }
    DOCTORS_WEEKLY_SCHEDULES {
        BIGINT id PK
        BIGINT doctor_id FK
        INT weekday
        ENUM time_slot
        INT capacity
        DATE effective_from
        DATE effective_to
        BOOLEAN is_active
    }
    DOCTOR_SCHEDULES {
        BIGINT id PK
        BIGINT doctor_id FK
        DATE schedule_date
        ENUM time_slot
        ENUM source
        INT capacity
        INT booked_count
        INT next_queue_number
        ENUM status
        VARCHAR closure_reason
        ENUM close_source
    }
    APPOINTMENTS {
        BIGINT id PK
        CHAR appointment_id UK
        BIGINT patient_id FK
        BIGINT doctor_id FK
        BIGINT doctor_schedule_id FK
        INT queue_number
        ENUM status
        ENUM cancelled_by
    }
    HOLIDAYS {
        BIGINT id PK
        DATE holiday_date UK
        VARCHAR holiday_name
        ENUM holiday_type
    }
```

另有四張獨立資料表（無外鍵）：

```mermaid
erDiagram
    CLINIC_SETTINGS {
        TINYINT id PK "固定為 1"
        VARCHAR clinic_name
        VARCHAR open_weekdays
        INT weeks_ahead
        INT default_capacity
        INT max_capacity
        BOOLEAN setup_completed
    }
    TIME_SLOT_SETTINGS {
        ENUM time_slot PK
        TIME start_time
        TIME end_time
        TIME booking_cutoff
    }
    ADMIN_USERS {
        BIGINT id PK
        VARCHAR username UK
        VARCHAR password_hash
        BOOLEAN is_owner
        BOOLEAN must_change_password
        INT failed_attempts
        DATETIME locked_until
    }
    AUDIT_LOGS {
        BIGINT id PK
        VARCHAR username
        VARCHAR action
        VARCHAR target_type
        VARCHAR target_id
        VARCHAR detail
        DATETIME created_at
    }
```

`audit_logs.username` 只記錄帳號名稱（非外鍵），管理者帳號被刪除後，其操作紀錄仍保留。

## 資料表職責

| 資料表 | 用途 |
| --- | --- |
| `doctors` | 醫師資料（姓名、職稱、科別、專長、簡介、排序）與啟用狀態。不提供刪除，只能停用。 |
| `doctors_weekly_schedules` | 每週固定班表：星期、時段、名額、生效期間。 |
| `doctor_schedules` | 實際日期／時段的診次、名額、掛號數與停診狀態。 |
| `patients` | 病患資料；身分證字號存加密值與雜湊，出生日期只存雜湊。 |
| `appointments` | 掛號、候診號、狀態與取消紀錄。 |
| `holidays` | 假日：`NATIONAL`（國定）、`CLINIC_CLOSED`（診所自訂休診）會讓當天不排班；`OTHER` 僅供記錄。 |
| `clinic_settings` | 單列設定：診所名稱、看診星期、預約開放週數、預設名額、名額上限、是否完成首次設定。 |
| `time_slot_settings` | 各時段看診時間與**掛號／取消截止時間**（預設上午 08:00、下午 12:00、晚上 17:30）。 |
| `admin_users` | 管理者帳號：BCrypt 密碼雜湊（無法還原，沒有任何 API 回傳）、須變更密碼旗標、登入失敗次數與鎖定時間、最後登入時間；`is_owner` 標示唯一可新增、刪除管理者的擁有者（V6）。 |
| `audit_logs` | 管理者操作紀錄（誰、何時、做了什麼）。 |

## 診次欄位：`source` 與 `close_source`

| 欄位 | 值 | 意義 |
| --- | --- | --- |
| `source` | `AUTO` | 依週班表自動產生；班表或設定變更時，系統會自動新增、移除、調整名額。 |
| | `MANUAL` | 管理者手動建立，或手動改過名額；自動排班不再更動它。 |
| `close_source` | `ADMIN` | 管理者停診；系統不會自動恢復。 |
| | `SYSTEM` | 因假日、醫師停用或班表異動由系統關閉；條件恢復時（刪除假日、重新啟用醫師）自動重新開放。 |

## 自動排班規則（`ScheduleGenerationService`）

依「啟用中的週班表 × 看診星期 × 非休診假日 × 今天起 N 週」計算應有的診次，再與資料庫比對：

1. 應有但不存在 → 新增（`AUTO`）。
2. `AUTO` 診次被系統關閉、條件已恢復 → 重新開放。
3. `AUTO` 診次名額與班表不同 → 調整；新名額低於已掛號人數時不調整，列為「需處理」。
4. `AUTO` 開放中的診次已不在班表上：
   - 無人掛號 → 刪除（若曾有已取消的掛號紀錄，改為系統關閉以保留紀錄）。
   - 有人掛號 → **不自動處理**，列為「需處理」，由管理者決定是否停診並電話通知。
5. `MANUAL` 診次與管理者停診的診次一律不動。

執行時機：App 啟動時、每天 01:00（Asia/Taipei）、管理者修改週班表／醫師狀態／假日／診所設定時、管理者按「立即排班」時。修改前可加 `?dryRun=true` 取得預覽（不寫入任何資料）。

## 關連與完整性規則

| 規則 | 約束／實作 |
| --- | --- |
| 實際診次唯一 | `UNIQUE (doctor_id, schedule_date, time_slot)` |
| 週班表不重疊 | `UNIQUE (doctor_id, weekday, time_slot, effective_from)`；另由程式檢查同醫師、同星期、同時段的**啟用**班表生效期間不可重疊（已停用的不檢查） |
| 病患識別唯一 | `patients.national_id_hash UNIQUE` |
| 同一病患同一診次只能有一筆有效掛號 | `UNIQUE (patient_id, doctor_schedule_id, booked_flag)`（V2；`booked_flag` 只在 BOOKED 時為 1） |
| 候診號唯一 | `UNIQUE (doctor_schedule_id, queue_number)` |
| 名額合法 | `capacity > 0`、`0 <= booked_count <= capacity`；名額上限由 `clinic_settings.max_capacity` 控制 |
| 假日日期唯一 | `holidays.holiday_date UNIQUE` |
| 管理者帳號唯一 | `admin_users.username UNIQUE` |
| 擁有者只有一位 | 程式控制：只在系統沒有擁有者時由 `AdminBootstrap` 建立；擁有者無法被刪除 |

掛號與取消都會先以悲觀鎖鎖定診次，再更新 `booked_count`、`next_queue_number`；排班套用變更時也會鎖定今天起的所有診次，避免與掛號同時修改。

## 查詢索引（取代 Elasticsearch）

| 索引 | 用途 |
| --- | --- |
| `appointments.idx_appointment_patient_status (patient_id, status)` | 病患查詢自己的有效掛號 |
| `doctor_schedules.idx_schedule_date_status (schedule_date, status)` | 可掛號日期、某日某時段的診次、管理端診次清單 |
| `patients.idx_patient_name`、`patients.idx_patient_contact` | 管理端以姓名或電話搜尋掛號（完整相符，等值查詢可直接使用索引） |
| `audit_logs.idx_audit_created (created_at)` | 操作紀錄依時間由新到舊列出 |

## Migration 版本

| 版本 | 內容 |
| --- | --- |
| V1 | 初始資料表：醫師、週班表、診次、病患、掛號、假日 |
| V2 | 同一病患同一診次只限一筆有效掛號（`booked_flag`），允許多筆取消紀錄 |
| V3 | 掛號取消時間與取消者（`cancelled_at`、`cancelled_by`） |
| V4 | 管理端改版：醫師對外資料、每筆班表名額、診次來源與停診來源、診所休診類型、出生日期雜湊、查詢索引、診所設定、時段設定、管理者帳號、操作紀錄 |
| V5 | 預設假日（2026-12～2027 年底） |
| V6 | 管理者擁有者（`is_owner`）；既有資料庫以最早建立的管理者為擁有者 |

## 個資與資料維護

- `national_id_encrypted`：AES-256-GCM，每次加密使用新的 12-byte 隨機 IV，格式 `Base64(IV):Base64(ciphertext_and_tag)`。
- `national_id_hash`：HMAC-SHA-256，用於精確查詢與唯一性判斷。
- `birth_date_hash`：HMAC-SHA-256（`birth:身分證字號:yyyy-MM-dd`），只用於驗證，不保存出生日期明文；與身分證字號綁定，不同病患生日相同時雜湊也不同。改版前建立的病患沒有此值，會在下一次掛號時補登。
- `NATIONAL_ID_AES_KEY` 必須是 Base64 編碼、恰好 32 bytes（長度不符時程式拒絕啟動），同時作為 AES 與 HMAC 金鑰。**資料寫入後不可更換**，請與 `.env` 一併異地保存。
- 對外 API 回傳的掛號資料不含電話、身分證字號、出生日期；電話只出現在管理端（已登入）的回應中。
- 假日由管理者在管理網頁維護；`V5__default_holidays.sql` 只提供 2026-12～2027 年的初始資料。
- 已部署環境不可修改已執行的 migration；結構變更請新增 V7 以後的檔案。
- 資料存在 Docker 資料卷 `clinic-system-mysql-data`；`docker compose down` 不會刪除，`docker compose down -v` 會刪除。
- `MYSQL_USER`／`MYSQL_PASSWORD` 只在資料卷第一次初始化時套用；之後更換 `.env` 中的資料庫密碼會讓 app 連不上資料庫。
- `db/demo/*.sql` 是開發用範例醫師與週班表，僅在 `SPRING_SQL_INIT_MODE=always` 時匯入，正式環境不使用。
