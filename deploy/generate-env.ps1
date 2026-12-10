# 產生 .env：填入隨機的資料庫密碼、AES 金鑰與初始管理者密碼。
# 用法（在 clinic_system 資料夾）： powershell -ExecutionPolicy Bypass -File deploy\generate-env.ps1 -SiteAddress clinic.example.com
param(
    [string]$SiteAddress = "localhost",
    [switch]$Force
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $root ".env"
$example = Join-Path $root ".env.example"

if ((Test-Path $envFile) -and -not $Force) {
    Write-Host ".env 已存在，未做任何變更。若確定要重新產生（會讓既有資料庫與加密資料無法使用），請加上 -Force。" -ForegroundColor Yellow
    exit 1
}

$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
function New-Secret([int]$length) {
    $chars = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnpqrstuvwxyz23456789".ToCharArray()
    $bytes = New-Object byte[] $length
    $rng.GetBytes($bytes)
    -join ($bytes | ForEach-Object { $chars[$_ % $chars.Length] })
}
$aes = New-Object byte[] 32
$rng.GetBytes($aes)

$dbPassword = New-Secret 24
$values = @{
    "SITE_ADDRESS"                = $SiteAddress
    "MYSQL_PASSWORD"              = $dbPassword
    "DB_PASSWORD"                 = $dbPassword
    "MYSQL_ROOT_PASSWORD"         = New-Secret 24
    "NATIONAL_ID_AES_KEY"         = [Convert]::ToBase64String($aes)
    "APP_SECURITY_ADMIN_PASSWORD" = (New-Secret 10) + "a7"
}

$lines = Get-Content $example -Encoding UTF8 | ForEach-Object {
    $line = $_
    foreach ($key in $values.Keys) {
        if ($line -match "^$key=") { $line = "$key=$($values[$key])" }
    }
    $line
}
[IO.File]::WriteAllLines($envFile, $lines, (New-Object Text.UTF8Encoding($false)))

Write-Host "已產生 $envFile" -ForegroundColor Green
Write-Host ""
Write-Host "初始管理者帳號：admin"
Write-Host "初始管理者密碼：$($values['APP_SECURITY_ADMIN_PASSWORD'])  （第一次登入後必須變更）"
Write-Host ""
Write-Host "請把 .env 另外備份到安全的地方：遺失 NATIONAL_ID_AES_KEY 將無法再比對既有病患資料。" -ForegroundColor Yellow
