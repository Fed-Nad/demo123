#!/bin/bash
# 每日自動備份 MySQL，保留 BACKUP_RETENTION_DAYS 天（預設 1095 天 = 3 年）。
# 備份檔：/backups/clinic_system-YYYYMMDD-HHMMSS.sql.gz（對應主機的 ./backups 資料夾）
set -uo pipefail

RETENTION_DAYS="${BACKUP_RETENTION_DAYS:-1095}"
BACKUP_TIME="${BACKUP_TIME:-03:00}"
export MYSQL_PWD="${MYSQL_ROOT_PASSWORD:?MYSQL_ROOT_PASSWORD is required}"
DISK_ALERT_PERCENT="${DISK_ALERT_PERCENT:-85}"

# 選用告警：HC_PING_URL 有設定時，成功 GET $HC_PING_URL，失敗 GET $HC_PING_URL/fail（附原因）。
# 服務端設「每天至少一次」，沒收到或收到 fail 就通知。
ping_hc() {
    [ -n "${HC_PING_URL:-}" ] || return 0
    curl -fsS -m 10 --retry 3 --data-raw "$2" "${HC_PING_URL}$1" >/dev/null 2>&1 \
        || echo "[backup] $(date '+%F %T') 無法回報健康狀態" >&2
}

run_backup() {
    local used
    used="$(df -P /backups | awk 'NR==2 {gsub("%","",$5); print $5}')"
    if ! backup; then
        ping_hc "/fail" "mysqldump 失敗；磁碟 ${used}%"
        return 1
    fi
    if [ "${used}" -ge "${DISK_ALERT_PERCENT}" ]; then
        ping_hc "/fail" "備份成功，但磁碟使用率 ${used}%（門檻 ${DISK_ALERT_PERCENT}%）"
    else
        ping_hc "" "ok disk=${used}%"
    fi
}

backup() {
    local ts file
    ts="$(date +%Y%m%d-%H%M%S)"
    file="/backups/clinic_system-${ts}.sql.gz"
    echo "[backup] $(date '+%F %T') start -> ${file}"
    if mysqldump -h db -u root --single-transaction --routines --triggers --set-gtid-purged=OFF \
            --default-character-set=utf8mb4 clinic_system | gzip > "${file}.tmp"; then
        mv "${file}.tmp" "${file}"
        echo "[backup] $(date '+%F %T') done ($(stat -c %s "${file}") bytes)"
    else
        rm -f "${file}.tmp"
        echo "[backup] $(date '+%F %T') FAILED" >&2
        return 1
    fi
    find /backups -maxdepth 1 -name 'clinic_system-*.sql.gz' -mtime +"${RETENTION_DAYS}" -print -delete
}

if [ "${BACKUP_ON_START:-true}" = "true" ]; then
    run_backup || true
fi

while true; do
    now="$(date +%s)"
    target="$(date -d "today ${BACKUP_TIME}" +%s)"
    if [ "${target}" -le "${now}" ]; then
        target="$(date -d "tomorrow ${BACKUP_TIME}" +%s)"
    fi
    sleep $((target - now))
    run_backup || true
done
