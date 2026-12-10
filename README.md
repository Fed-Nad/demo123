# 診所線上掛號系統

給小型診所使用的線上掛號系統：Spring Boot REST API、病患掛號網頁、管理後台，以 Docker Compose 一次部署（含 HTTPS 與每日備份）。

- **病患**不需註冊：查看醫師與門診時間、在月曆上選日期掛號、查詢與取消自己的掛號（以姓名＋身分證字號＋出生日期驗證）。
- **管理者**（不需軟體知識，透過管理網頁操作）：維護醫師與週班表、系統自動產生未來診次、停診／恢復開診、修改名額、查看與匯出掛號名單、設定休診日與掛號截止時間。

## 系統架構

![系統架構圖：瀏覽器經 80／443 進入 Caddy，Caddy 提供網頁並把 /api 轉給 Spring Boot，app 連 MySQL，backup 容器每日備份](docs/architecture.svg)

實線是每次都會走的路，虛線是偶爾發生或選用的路。

- **現在（localhost測試版）**：在診所 Windows 電腦用 Docker Desktop 跑四個容器，網址是 `https://localhost`。沒有網域、不經過 DNS，也不會用到 Let's Encrypt，瀏覽器會看到 Caddy 自己簽的憑證。
- **以後（可能上雲端）**：把 `SITE_ADDRESS` 改成網域，再把網域的 A 紀錄指到主機 IP，Caddy 會自動申請憑證。診間電腦可以用 `deploy/pull-backups.ps1` 每天把備份拉回來，當作異地備份。
- **對外只開 80 和 443**：app 的 8080 和 MySQL 的 3307 都綁在 `127.0.0.1`，只有主機自己連得到，網路上的人連不進去。

## 網頁

網頁放在 `frontend/dist`，是純 HTML／CSS／JavaScript，不需 Node.js 或建置步驟，由 Caddy 直接提供。

| 網址 | 對象 | 內容 |
| --- | --- | --- |
| `https://<網域>/` | 病患 | 線上掛號（月曆選日期 → 選醫師時段 → 填資料 → 取得看診號碼）、查詢／取消掛號、醫師介紹、門診時間 |
| `https://<網域>/admin/` | 管理者 | 登入、首次設定精靈、診次管理、掛號查詢、醫師、週班表、休診日、診所設定、帳號、操作紀錄 |

> 尚未註冊網域，試用版網址: `https://localhost`。

## 功能

**病患端**
- 月曆顯示今天以後所有有開診的日期（停診或已過截止時間的不顯示）；首次掛號登記手機，之後可選擇電話「沿用」或「更新」。
- 看診當天超過截止時間（預設上午診 08:00、下午診 12:00、晚上診 17:30，可調整）就不能掛號或取消。
- 查詢結果不含電話、身分證字號、出生日期；身分不符時不透露掛號是否存在。

**管理端**
- 醫師資料（姓名、職稱、科別、專長、簡介、排序）只能停用不可刪除；公開 API 不揭露醫師內部編號。
- 週班表以行事曆呈現（橫：週一～週日；豎：上午診、下午診、晚上診）。
- 修改週班表、醫師狀態、休診日。修改前，會將已有掛號的診次列為「需要您處理」，不會被自動移除。
- 自動排班：依看診星期、休診日、預約開放週數，每天 01:00 及啟動時補齊未來診次。
- 停診時列出該診次的掛號名單與電話，供櫃台電話通知（系統不發簡訊）；掛號名單可匯出 CSV。
- 掛號查詢需輸入完整病患姓名或完整電話號碼（電話可含空白或 `-`）。
- 管理者帳號：一位**擁有者**負責新增、刪除其他管理者；密碼只有各管理者本人能變更。初次登入須改密碼，登入失敗 5 次鎖定 15 分鐘，閒置 10 分鐘自動登出（可在 `.env` 的 `SESSION_TIMEOUT` 調整）；所有管理操作寫入操作紀錄。

**安全與維運**
- 身分證字號 AES-256-GCM 加密、出生日期只存 HMAC 雜湊、管理者密碼 BCrypt。
- Session cookie + CSRF、API 流量限制（每 IP 每分鐘）。
- 悲觀鎖與資料庫唯一約束，防止同時掛號造成超額或重複候診號。
- Caddy 自動 HTTPS、每日自動備份（保留 3 年）。

## 技術堆疊

| 類別 | 技術 |
| --- | --- |
| 後端 | Java 25、Spring Boot 4.1.2、Spring MVC、Spring Security |
| 資料 | Spring Data JPA、MySQL 8.4、Flyway |
| 前端 | 原生 HTML／CSS／JavaScript（無框架、無建置步驟） |
| 安全性 | Session cookie + CSRF、BCrypt、AES-256-GCM、HMAC-SHA-256、流量限制 |
| 部署 | Docker Compose、Caddy 2.10（HTTPS 反向代理與靜態網頁）、mysqldump 自動備份 |
| 測試 | JUnit 5、Spring Boot Test、MockMvc、Testcontainers（MySQL） |

## 專案結構

```text
clinic_system/
   ├── src/main/java/com/sample/clinic_system/
   │   ├── controller/                     # 公開 API；admin/ 為管理端 API
   │   ├── service/                        # 商業邏輯、排班、加密；admin/ 為管理端服務
   │   ├── security/                       # 管理者登入、擁有者初始化、流量限制
   │   ├── repository/                     # JPA 資料存取
   │   ├── scheduler/                      # 每日自動排班
   │   └── config/                         # 安全性、時鐘、排班設定
   ├── src/main/resources/
   │   ├── application.yaml
   │   └── db/
   │       ├── migration/                  # Flyway V1～V6（V5 預設假日、V6 擁有者）
   │       └── demo/                       # 開發用範例醫師與週班表（正式環境不使用）
   ├── src/test/                           # 整合測試（需 Docker）
   ├── deploy/
   │   ├── Caddyfile                       # HTTPS、反向代理、安全標頭（CSP）
   │   ├── backup/backup.sh                # 每日備份
   │   └── generate-env.ps1 / .sh          # 產生 .env（隨機密碼與金鑰）
   ├── frontend/dist/                      # 網頁（由 Caddy 直接提供，不需建置）
   │   ├── index.html                      # 病患掛號頁
   │   ├── admin/index.html                # 管理後台
   │   └── assets/                         # style.css、common.js、app.js、admin.js
   ├── backups/                            # 備份檔
   ├── docs/                               # API、管理者手冊、資料表文件
   ├── docker-compose.yml
   └── Dockerfile
```

## 部署（Docker Compose）

需求：一台一直開著、可連網的主機（Windows 或 Linux），安裝 Docker（含 Compose），對外開放 80、443 連接埠；正式網域需先將 DNS 指向此主機。給診所管理者的逐步說明見 [管理者操作手冊](docs/ADMIN_GUIDE.md)。

> 專案不附 `.env`（內含密碼與金鑰，每次部署都應自行產生），請從步驟 1 開始。初始管理者帳號為 `admin`，密碼會在執行腳本後顯示於畫面，也可在 `.env` 查看。

1. **產生設定檔**（建立 `.env`，填入隨機的資料庫密碼、AES 金鑰、初始管理者密碼）：

   Windows：

   ```powershell
   powershell -ExecutionPolicy Bypass -File deploy\generate-env.ps1 -SiteAddress clinic.example.com
   ```

   Linux：

   ```bash
   bash deploy/generate-env.sh clinic.example.com
   ```

   - 兩個平台共通：本機試用時省略網域（或填 `localhost`）即可。
   - `.env` 已存在時腳本不會覆蓋。
   
   **系統開始使用後不要強制重新產生**（Windows 加 `-Force`、Linux 加 `FORCE=1`），否則會連不上既有資料庫，舊的身分證資料也無法解密。

2. **立刻備份 `.env`**（內含資料庫密碼與身分證加密金鑰 `NATIONAL_ID_AES_KEY`，只有這一份，遺失就無法復原）到主機以外的安全位置。

3. **啟動**：

   ```powershell
   docker compose up --build -d
   ```

   ```powershell
   docker compose ps
   ```

4. **首次登入與設定**：以 `.env` 的 `APP_SECURITY_ADMIN_USERNAME`／`APP_SECURITY_ADMIN_PASSWORD` 登入，這個帳號就是**擁有者** → 變更密碼 → 填寫診所設定 → 新增醫師與週班表，系統即自動產生診次。初始密碼只在系統沒有擁有者時使用，完成後可從 `.env` 刪除。

| 服務 | 說明 |
| --- | --- |
| `caddy` | 對外 80／443，自動申請與更新 HTTPS 憑證；`/api/*` 轉給 app，其餘提供 `frontend/dist` 網頁 |
| `app` | Spring Boot API（不直接對外，僅綁定主機 `127.0.0.1:8080`） |
| `db` | MySQL 8.4，資料存在 Docker 資料卷 `clinic-system-mysql-data`，只綁定主機 `127.0.0.1:3307` |
| `backup` | 啟動時與每日 `BACKUP_TIME` 備份，保留 `BACKUP_RETENTION_DAYS` 天 |

所有服務設定為 `restart: unless-stopped`，Docker 啟動後會自動恢復。

停止服務（資料保留）：

```powershell
docker compose down
```

### 備份與還原

備份檔存於 `./backups/clinic_system-YYYYMMDD-HHMMSS.sql.gz`，預設保留 1095 天（3 年）。**備份與資料庫在同一顆硬碟上，請定期複製到異地**（外接硬碟或雲端），並連同 `.env` 一起保存；沒有原本的 `NATIONAL_ID_AES_KEY`，備份中的身分證資料無法使用。

還原（會覆蓋目前資料，請先停止 app）：

```powershell
docker compose stop app
```

```bash
gunzip -c backups/clinic_system-20270101-030000.sql.gz | docker compose exec -T db sh -c 'mysql -u root -p"$MYSQL_ROOT_PASSWORD" clinic_system'
```

```powershell
docker compose start app
```

（還原指令使用 bash 語法；Windows 請在 Git Bash 或 WSL 執行。）


## 環境變數

完整說明見 `.env.example`。主要項目：

| 變數 | 用途 |
| --- | --- |
| `SITE_ADDRESS` | 診所網域；Caddy 依此申請 HTTPS 憑證 |
| `MYSQL_USER`、`MYSQL_PASSWORD`、`MYSQL_ROOT_PASSWORD` | 資料庫帳密（只在資料庫第一次建立時套用，之後不可只改 `.env`） |
| `NATIONAL_ID_AES_KEY` | Base64、恰好 32 bytes；寫入資料後不可更換 |
| `APP_SECURITY_ADMIN_USERNAME`、`APP_SECURITY_ADMIN_PASSWORD` | 擁有者帳號（僅在系統沒有擁有者時使用） |
| `BACKUP_TIME`、`BACKUP_RETENTION_DAYS` | 備份時間（預設 03:00）與保留天數（預設 1095） |
| `APP_RATE_LIMIT_PUBLIC_READ`／`_PUBLIC_WRITE`／`_LOGIN` | 每 IP 每分鐘請求上限（預設 120／10／10） |
| `SESSION_TIMEOUT` | 管理者閒置登出時間（範本設為 10m；未設定時為 30m） |
| `APP_CORS_ALLOWED_ORIGINS` | 前後端不同網域時才需設定 |
| `SPRING_SQL_INIT_MODE` | 匯入 `db/demo` 範例醫師與週班表：`always`（僅用於開發環境 `mvnw spring-boot:run`，正式環境使用 Docker 不啟用） |

## 個資保護

- 身分證字號以 AES-256-GCM 加密（每次隨機 IV），另以 HMAC-SHA-256 計算雜湊供查詢；出生日期只存與身分證綁定的 HMAC 雜湊，不存明文。
- 病患查詢／取消的回應不含電話、身分證字號、出生日期；身分不符時不透露掛號是否存在。
- 電話只在管理端（已登入）回傳，用於停診通知；管理端以姓名或電話查詢掛號須完整相符。
- 不得將 `.env`、AES 金鑰、管理者密碼、身分證字號或病患請求內容寫入 Git、日誌、前端分析工具。


## 日誌

各服務的執行紀錄可用 `docker compose logs <服務名稱>` 查看（服務名稱為 `app`、`db`、`caddy`、`backup`）。

- 容器日誌自動輪替：每個服務最多保留 10MB × 5 份，超過時刪除最舊的一份，不會塞滿硬碟。
- 個資不得寫入日誌，規則見上方「個資保護」。
- API 回傳 500（`INTERNAL_SERVER_ERROR`）時不會顯示錯誤細節，請查看 app 日誌：`docker compose logs app`。
- 系統有問題需要技術人員協助時，請提供 `docker compose logs --tail 200 app` 的輸出。內容可能含有部分系統資訊，請勿公開張貼。

## 測試

整合測試以 Testcontainers 啟動 MySQL，需先開啟 Docker Desktop：

```powershell
.\mvnw.cmd test
```

## 維護注意事項

- 已部署環境不可修改已執行的 Flyway migration；結構變更請新增 V7 以後的檔案，並先備份。
- 國定假日只內建到 2027 年底，之後請管理者每年在管理網頁新增。
- 網頁受 Caddy 的 CSP 限制（`script-src 'self'`、`style-src 'self'`），不能使用 inline script 或 inline style。
- `Patients-test.sql` 僅供開發測試，請勿匯入正式環境。
- 專案尚未指定授權條款；若需公開散布，請新增 `LICENSE`。

## 文件

- [API 指引](docs/API.md)：端點、請求格式、登入與 CSRF 流程、權限、錯誤代碼。
- [管理者操作手冊](docs/ADMIN_GUIDE.md)：安裝、首次設定、後台功能、帳號與密碼、備份還原與注意事項（給診所管理者）。
- [資料表模型](docs/DATABASE_MODEL.md)：ER 圖、自動排班規則、完整性規則、索引、個資欄位。
