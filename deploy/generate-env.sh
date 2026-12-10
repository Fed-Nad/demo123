#!/bin/bash
# 產生 .env：填入隨機的資料庫密碼、AES 金鑰與初始管理者密碼。
# 用法（在 clinic_system 資料夾）： bash deploy/generate-env.sh clinic.example.com
set -euo pipefail
cd "$(dirname "$0")/.."
SITE_ADDRESS="${1:-localhost}"

if [ -f .env ] && [ "${FORCE:-}" != "1" ]; then
    echo ".env 已存在，未做任何變更。若確定要重新產生，請以 FORCE=1 執行。" >&2
    exit 1
fi

secret() { openssl rand -base64 48 | tr -dc 'A-HJ-NP-Za-km-z2-9' | head -c "$1"; }
DB_PASSWORD="$(secret 24)"
ADMIN_PASSWORD="$(secret 10)a7"
AES_KEY="$(openssl rand -base64 32)"
ROOT_PASSWORD="$(secret 24)"

sed -e "s|^SITE_ADDRESS=.*|SITE_ADDRESS=${SITE_ADDRESS}|" \
    -e "s|^MYSQL_PASSWORD=.*|MYSQL_PASSWORD=${DB_PASSWORD}|" \
    -e "s|^DB_PASSWORD=.*|DB_PASSWORD=${DB_PASSWORD}|" \
    -e "s|^MYSQL_ROOT_PASSWORD=.*|MYSQL_ROOT_PASSWORD=${ROOT_PASSWORD}|" \
    -e "s|^NATIONAL_ID_AES_KEY=.*|NATIONAL_ID_AES_KEY=${AES_KEY}|" \
    -e "s|^APP_SECURITY_ADMIN_PASSWORD=.*|APP_SECURITY_ADMIN_PASSWORD=${ADMIN_PASSWORD}|" \
    .env.example > .env
chmod 600 .env

echo "已產生 .env"
echo "初始管理者帳號：admin"
echo "初始管理者密碼：${ADMIN_PASSWORD}（第一次登入後必須變更）"
echo "請把 .env 另外備份到安全的地方：遺失 NATIONAL_ID_AES_KEY 將無法再比對既有病患資料。"
