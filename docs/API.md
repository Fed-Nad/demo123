# API 指引

## 基本約定

- **基底網址**：Docker Compose 部署時為 `https://<SITE_ADDRESS>/api`（例如 `https://clinic.example.com/api/doctors`）；開發者以 `mvnw spring-boot:run` 本機執行時為 `http://localhost:8080`（無 `/api` 前綴）。
- **回應格式**：統一為 `{ "success": bool, "code": string|null, "message": string, "data": ... }`；失敗時 `code` 為下方錯誤代碼。
- 日期 `YYYY-MM-DD`、時間 `HH:mm[:ss]`，時區 Asia/Taipei；`timeSlot` 為 `MORNING`、`AFTERNOON`、`EVENING`。
- **流量限制**（每個來源 IP、每分鐘，可於 `.env` 調整）：公開查詢 120 次、`POST /appointments/**`（掛號、查詢、取消）共 10 次、管理者登入 10 次；登入後的其他管理 API 不受限。超過時回 HTTP 429 `TOO_MANY_REQUESTS`，並附 `Retry-After` 標頭（秒）。
- 含個人資料的請求（掛號、查詢、取消）請勿寫入前端分析工具、反向代理或應用程式日誌。

## 公開端點（病患，不需帳號）

| 方法 | 路徑 | 說明 |
| --- | --- | --- |
| `GET` | `/clinic/info` | 診所名稱、看診星期、各時段看診時間與掛號／取消截止時間 |
| `GET` | `/doctors` | 啟用中的醫師（姓名、職稱、科別、專長、簡介；不含內部編號） |
| `GET` | `/schedules/dates?month=YYYY-MM` | 該月份今天以後、尚未過截止時間且有開放診次的日期 |
| `GET` | `/schedules/doctors?date=YYYY-MM-DD&timeSlot=MORNING` | 某日某時段的開放診次、名額、掛號截止時間、`available` |
| `GET` | `/schedules/{scheduleId}/availability` | 單一診次狀態（停診時含停診原因） |
| `POST` | `/appointments` | 預約掛號 |
| `POST` | `/appointments/search` | 查詢自己有效的掛號 |
| `POST` | `/appointments/{appointmentId}/cancel` | 取消掛號 |

### 掛號與取消的截止時間

看診當天超過截止時間後，不可再掛號或取消（預設上午診 08:00、下午診 12:00、晚上診 17:30，管理者可在診所設定中調整）。看診日之前的日期不受影響。

### 預約掛號 `POST /appointments`

```json
{
  "doctorScheduleId": 12,
  "patient": {
    "name": "王小明",
    "nationalId": "A123456789",
    "birthDate": "1990-05-20",
    "contactMode": "UPDATE",
    "contact": "0912345678"
  }
}
```

| 欄位 | 說明 |
| --- | --- |
| `birthDate` | 必填。首次掛號時登記，之後查詢、取消、再次掛號都要相符。 |
| `contactMode` | `KEEP`（預設，沿用已登記的電話）或 `UPDATE`（以 `contact` 更新）。 |
| `contact` | 手機號碼 `09xxxxxxxx`（可含空白或 `-`）。首次掛號或 `UPDATE` 時必填，`KEEP` 時忽略。 |

### 查詢 `POST /appointments/search`、取消 `POST /appointments/{appointmentId}/cancel`

兩者 body 相同：

```json
{
  "name": "王小明",
  "nationalId": "A123456789",
  "birthDate": "1990-05-20"
}
```

查詢只回傳 `BOOKED` 的掛號；回傳內容**不含電話、身分證字號、出生日期**：

```json
{
  "appointmentId": "8c1f…",
  "patientName": "王小明",
  "doctorName": "陳醫師", "doctorTitle": "主治醫師", "department": "家醫科",
  "appointmentDate": "2027-03-10", "timeSlot": "MORNING",
  "slotStartTime": "09:00:00", "slotEndTime": "12:00:00",
  "queueNumber": 3, "status": "BOOKED",
  "scheduleStatus": "OPEN", "closureReason": null,
  "cancelDeadline": "2027-03-10T08:00:00", "cancellable": true
}
```

身分資料不符時，查詢回傳空陣列、取消回傳 404，皆不透露該掛號或病患是否存在。

## 管理端點

### 登入流程（session cookie + CSRF）

1. `GET /admin/auth/csrf`：取得 `XSRF-TOKEN` cookie（登入本身不檢查 CSRF）。
2. `POST /admin/auth/login`，body `{ "username": "...", "password": "..." }`：成功後取得 `CLINIC_SESSION` cookie（HttpOnly、SameSite=Strict）。
3. 之後所有 `POST`／`PUT`／`PATCH`／`DELETE` 須帶標頭 `X-XSRF-TOKEN: <XSRF-TOKEN cookie 的值>`。cookie 路徑為 `/`，前端 JavaScript 可直接讀取；請在每次送出前讀取 cookie。注意：`/admin/auth/csrf` 與 `/admin/auth/me` 回應中的 token 是加遮罩的版本，**不能**直接放在標頭。收到 403 `CSRF_INVALID` 時，重新呼叫 `GET /admin/auth/csrf` 後再試（`frontend/dist/assets/common.js` 已這樣處理）。
4. 連續輸入錯誤密碼 5 次，帳號鎖定 15 分鐘（HTTP 423 `ACCOUNT_LOCKED`）。閒置 10 分鐘（可在 `.env` 的 `SESSION_TIMEOUT` 更改）session 失效，之後回 401。
5. 新建立的帳號（含擁有者）第一次登入時 `mustChangePassword = true`，除 `/admin/auth/*` 外的管理 API 一律回 403 `PASSWORD_CHANGE_REQUIRED`，須先 `PUT /admin/auth/password`。
6. 新密碼規則：8～72 字元，需同時包含英文字母與數字，且不可與目前密碼相同。
7. 帳號刪除後，該帳號既有的 session 在下一次請求即失效（401）。

### 權限

| 身分 | 可以做的事 |
| --- | --- |
| 擁有者（`owner = true`，系統只有一位） | 所有管理 API，以及新增、刪除其他管理者 |
| 一般管理者 | 除新增、刪除管理者以外的所有管理 API |

- 密碼只能由本人以 `PUT /admin/auth/password` 變更，必須提供目前密碼；**沒有**重設他人密碼的 API。
- 擁有者無法被刪除（擁有者不能刪除自己，其他人沒有刪除權限）。
- 系統沒有擁有者時（第一次啟動，或技術人員救援時刪除了擁有者），app 啟動時會以 `.env` 的 `APP_SECURITY_ADMIN_USERNAME`／`APP_SECURITY_ADMIN_PASSWORD` 建立擁有者（該帳號名稱必須尚未使用）。

| 方法 | 路徑 | 說明 |
| --- | --- | --- |
| `GET` | `/admin/auth/csrf` | 取得 CSRF token |
| `POST` | `/admin/auth/login` | 登入 |
| `POST` | `/admin/auth/logout` | 登出 |
| `GET` | `/admin/auth/me` | 目前帳號、是否為擁有者（`owner`）、是否須改密碼、是否完成首次設定、診所名稱、CSRF token |
| `PUT` | `/admin/auth/password` | 變更密碼 `{ "currentPassword", "newPassword" }` |

### 診所設定與帳號

| 方法 | 路徑 | 說明 |
| --- | --- | --- |
| `GET` | `/admin/settings` | 取得診所設定 |
| `PUT` | `/admin/settings[?dryRun=true]` | 更新設定（首次設定精靈也使用此 API，完成後 `setupCompleted = true`）；`dryRun` 只預覽排班變化 |
| `GET` | `/admin/users` | 管理者清單：`id`、`username`、`owner`、`mustChangePassword`、`lastLoginAt`、`locked`、`createdAt` |
| `POST` | `/admin/users` | 新增管理者 `{ "username", "password" }`（**限擁有者**，否則 403 `OWNER_ONLY`）；帳號只能用英文字母、數字與 `. _ -`；新帳號首次登入須改密碼 |
| `DELETE` | `/admin/users/{id}` | 刪除管理者（**限擁有者**；不可刪除自己） |
| `GET` | `/admin/audit-logs?page=0&size=50` | 操作紀錄（新到舊） |

`PUT /admin/settings` body：

```json
{
  "clinicName": "幸福診所",
  "openWeekdays": [1, 2, 3, 4, 5, 6],
  "weeksAhead": 8,
  "defaultCapacity": 20,
  "maxCapacity": 50,
  "timeSlots": [
    { "timeSlot": "MORNING",   "startTime": "09:00", "endTime": "12:00", "bookingCutoff": "08:00" },
    { "timeSlot": "AFTERNOON", "startTime": "14:00", "endTime": "17:00", "bookingCutoff": "12:00" },
    { "timeSlot": "EVENING",   "startTime": "18:30", "endTime": "21:30", "bookingCutoff": "17:30" }
  ]
}
```

### 醫師與週班表

| 方法 | 路徑 | 說明 |
| --- | --- | --- |
| `GET` / `POST` | `/admin/doctors` | 醫師清單（含停用）／新增 |
| `GET` / `PUT` | `/admin/doctors/{id}` | 取得／修改醫師資料 |
| `PATCH` | `/admin/doctors/{id}/active` | `{ "active": false }` 停用：關閉其未來診次，回傳受影響病患名單；`true` 重新啟用並自動排班 |
| `GET` / `POST` | `/admin/weekly-schedules[?dryRun=true]` | 週班表清單／新增 |
| `PUT` | `/admin/weekly-schedules/{id}[?dryRun=true]` | 修改週班表 |
| `PATCH` | `/admin/weekly-schedules/{id}/active[?dryRun=true]` | 啟用／停用週班表 |

醫師 body：`{ "name", "title", "department", "specialty", "intro", "sortOrder" }`（僅 `name` 必填）。

週班表 body：

```json
{ "doctorId": 1, "weekday": 1, "timeSlot": "MORNING", "capacity": 20,
  "effectiveFrom": "2027-01-01", "effectiveTo": null }
```

週班表的新增／修改／停用都會立即重新排班，回傳 `plan`：`created`、`removed`、`reopened`、`capacityChanged`、`conflicts`（已有病患掛號、系統不自動處理的診次）。加上 `?dryRun=true` 只預覽、不寫入。

### 假日

| 方法 | 路徑 | 說明 |
| --- | --- | --- |
| `GET` | `/admin/holidays[?year=2027]` | 假日清單 |
| `POST` | `/admin/holidays` | `{ "date", "name", "type" }`，`type` 為 `NATIONAL`／`CLINIC_CLOSED`／`OTHER`；休診類型會關閉當天診次並回傳受影響病患 |
| `DELETE` | `/admin/holidays/{id}` | 刪除假日，系統關閉的診次會自動重新開放 |

### 診次與掛號

| 方法 | 路徑 | 說明 |
| --- | --- | --- |
| `GET` | `/admin/schedules?from=&to=&doctorId=&status=` | 診次清單（含停診） |
| `GET` | `/admin/schedules/{id}` | 單一診次 |
| `POST` | `/admin/schedules` | 手動新增診次 `{ "doctorId", "scheduleDate", "timeSlot", "capacity" }`（不在班表上的加診） |
| `PATCH` | `/admin/schedules/{id}/close` | 停診 `{ "reason": "颱風停診" }`；回傳該診有效掛號名單（含電話），供櫃台通知 |
| `PATCH` | `/admin/schedules/{id}/reopen` | 恢復開診 |
| `PATCH` | `/admin/schedules/{id}/capacity` | 修改名額 `{ "capacity": 25 }`；不可低於已掛號人數 |
| `GET` | `/admin/schedules/{id}/appointments` | 該診次掛號名單（含電話、取消時間與取消者） |
| `GET` | `/admin/schedules/{id}/appointments/export` | 下載掛號名單 CSV（Excel 可直接開啟） |
| `POST` | `/admin/schedules/generation[?dryRun=true]` | 立即依目前設定排班／預覽 |
| `GET` | `/admin/appointments?from=&to=&patientName=&contact=&status=&doctorId=` | 搜尋掛號：`patientName`、`contact` 須**完整相符**（電話忽略空白與 `-`）；未給 `from` 時為今天，未給 `to` 時為 `from` 加上預約開放週數；最多 500 筆 |
| `POST` | `/admin/appointments/{appointmentId}/cancel` | 代病患取消（記錄為 `ADMIN`；看診日期為今天或以後才可取消，不受病患取消截止時間限制） |

診次不提供刪除；不需要的診次請停診。

## 錯誤代碼

| HTTP | code | 情況 |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | 欄位缺漏或格式錯誤 |
| 400 | `INVALID_NATIONAL_ID`／`INVALID_BIRTH_DATE`／`INVALID_CONTACT` | 身分證字號、出生日期或手機格式錯誤 |
| 400 | `CONTACT_REQUIRED` | 首次掛號或 `UPDATE` 未提供手機號碼 |
| 400 | `INVALID_CAPACITY`／`WEAK_PASSWORD`／`INVALID_PASSWORD` | 名額超出範圍／新密碼不符規則／目前密碼錯誤 |
| 401 | `UNAUTHORIZED`／`INVALID_CREDENTIALS` | 未登入／帳密錯誤 |
| 403 | `CSRF_INVALID` | 缺少或錯誤的 `X-XSRF-TOKEN` |
| 403 | `PASSWORD_CHANGE_REQUIRED` | 須先變更密碼 |
| 403 | `OWNER_ONLY` | 只有擁有者可以新增或刪除管理者 |
| 400 | `PATIENT_IDENTITY_MISMATCH` | 掛號時姓名或出生日期與已登記資料不符 |
| 404 | `NOT_FOUND`／`DOCTOR_NOT_FOUND` | 資料不存在（病患取消時，身分不符也回此代碼） |
| 409 | `APPOINTMENT_FULL`／`SCHEDULE_CLOSED`／`DOCTOR_INACTIVE` | 額滿／停診／醫師停用 |
| 409 | `BOOKING_CLOSED`／`CANCEL_CLOSED`／`SCHEDULE_EXPIRED` | 已過掛號截止／已過取消截止／看診日已過 |
| 409 | `DUPLICATE_APPOINTMENT` | 同一診次已有有效掛號 |
| 409 | `ALREADY_CANCELLED`／`SCHEDULE_NOT_CLOSED` | 已取消／診次未停診卻要求恢復 |
| 409 | `CAPACITY_BELOW_BOOKED` | 名額低於已掛號人數 |
| 409 | `DUPLICATE_SCHEDULE`／`DUPLICATE_WEEKLY_SCHEDULE`／`DUPLICATE_HOLIDAY`／`DUPLICATE_USERNAME` | 資料重複 |
| 409 | `CANNOT_DELETE_SELF`／`LAST_ADMIN` | 不可刪除自己／至少需保留一個管理者帳號 |
| 409 | `DATA_CONFLICT` | 同時操作造成資料衝突，請重新整理後再試 |
| 405／415 | `METHOD_NOT_ALLOWED`／`UNSUPPORTED_MEDIA_TYPE` | HTTP 方法或 Content-Type 錯誤 |
| 500 | `INTERNAL_SERVER_ERROR` | 系統錯誤（不回傳細節，請查看 app 日誌） |
| 423 | `ACCOUNT_LOCKED` | 登入失敗過多，暫時鎖定 |
| 429 | `TOO_MANY_REQUESTS` | 超過流量限制 |

## 呼叫範例（PowerShell）

```powershell
$base = "https://localhost/api"
$s = New-Object Microsoft.PowerShell.Commands.WebRequestSession
Invoke-RestMethod "$base/admin/auth/csrf" -WebSession $s -SkipCertificateCheck | Out-Null
$t = ($s.Cookies.GetCookies($base) | Where-Object Name -eq 'XSRF-TOKEN').Value
Invoke-RestMethod "$base/admin/auth/login" -Method Post -WebSession $s -SkipCertificateCheck `
  -Headers @{ 'X-XSRF-TOKEN' = $t } -ContentType 'application/json' `
  -Body '{"username":"admin","password":"<password>"}'
```

（`-SkipCertificateCheck` 需 PowerShell 7，僅用於 localhost 自簽憑證。）
