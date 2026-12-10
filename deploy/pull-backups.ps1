# 在診間 Windows 電腦上執行：每天從雲端主機「拉」新的資料庫備份到本機，作為異地備份。
# 雲端主機不需要能連進診間；雲端主機被入侵時，也刪不到這裡的備份。
#
# 第一次設定（以下指令都在 PowerShell 執行）：
#   1. 產生專用金鑰：  ssh-keygen -t ed25519 -f "$env:USERPROFILE\.ssh\clinic_backup" -N '""'
#   2. 把 $env:USERPROFILE\.ssh\clinic_backup.pub 的內容加到雲端主機該帳號的 ~/.ssh/authorized_keys
#   3. 試跑一次：      powershell -ExecutionPolicy Bypass -File pull-backups.ps1 -Server backup@clinic.example.com
#   4. 安裝每日排程：  powershell -ExecutionPolicy Bypass -File pull-backups.ps1 -Server backup@clinic.example.com -Install
#
# 需要 Windows 10/11 內建的 OpenSSH 用戶端（ssh、scp）。
param(
    [Parameter(Mandatory = $true)]
    [string]$Server,                                              # 例如 backup@clinic.example.com
    [string]$RemoteDir = "/opt/clinic_system/backups",            # 雲端主機上 clinic_system/backups 的完整路徑
    [string]$LocalDir = "$env:USERPROFILE\ClinicBackups",         # 本機存放位置（建議放在 BitLocker 加密的磁碟）
    [string]$KeyFile = "$env:USERPROFILE\.ssh\clinic_backup",
    [int]$Port = 22,
    [int]$KeepDays = 1095,                                        # 本機保留天數（預設 3 年，與雲端相同）
    [int]$MaxAgeHours = 30,                                       # 最新備份超過這個時數就視為異常
    [string]$HcPingUrl = "",                                      # 選用：Healthchecks.io 之類的回報網址
    [switch]$Install,                                             # 安裝 Windows 工作排程
    [string]$At = "09:30"                                         # 排程時間（診間電腦開著的時候）
)

$ErrorActionPreference = "Stop"

if ($Install) {
    $script = $MyInvocation.MyCommand.Path
    $taskArgs = "-NoProfile -ExecutionPolicy Bypass -File `"$script`" -Server `"$Server`" -RemoteDir `"$RemoteDir`" -LocalDir `"$LocalDir`" -KeyFile `"$KeyFile`" -Port $Port -KeepDays $KeepDays"
    if ($HcPingUrl) { $taskArgs += " -HcPingUrl `"$HcPingUrl`"" }
    $action = New-ScheduledTaskAction -Execute "powershell.exe" -Argument $taskArgs
    $trigger = New-ScheduledTaskTrigger -Daily -At $At
    # 電腦在排程時間關機時，開機後補跑一次。
    $settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -ExecutionTimeLimit (New-TimeSpan -Hours 1)
    Register-ScheduledTask -TaskName "ClinicBackupPull" -Action $action -Trigger $trigger -Settings $settings `
        -Description "每日從雲端主機下載診所掛號系統資料庫備份" -Force | Out-Null
    Write-Host "已安裝工作排程 ClinicBackupPull，每天 $At 執行（目前登入的使用者身分）。" -ForegroundColor Green
    exit 0
}

New-Item -ItemType Directory -Force -Path $LocalDir | Out-Null
$logFile = Join-Path $LocalDir "pull-backups.log"
function Log([string]$msg) {
    $line = "[{0}] {1}" -f (Get-Date -Format "yyyy-MM-dd HH:mm:ss"), $msg
    Write-Host $line
    Add-Content -Path $logFile -Value $line -Encoding UTF8
}
function Ping-Hc([string]$suffix, [string]$body) {
    if (-not $HcPingUrl) { return }
    try {
        Invoke-WebRequest -Uri ($HcPingUrl + $suffix) -Method Post -Body $body -UseBasicParsing -TimeoutSec 10 | Out-Null
    } catch {
        Log "無法回報健康狀態：$($_.Exception.Message)"
    }
}

$sshOpts = @("-i", $KeyFile, "-p", "$Port", "-o", "BatchMode=yes", "-o", "ConnectTimeout=20")
$scpOpts = @("-i", $KeyFile, "-P", "$Port", "-o", "BatchMode=yes", "-o", "ConnectTimeout=20")
$problems = @()
$downloaded = 0

try {
    # 1. 列出雲端主機上的備份檔
    $remote = & ssh @sshOpts $Server "ls -1 '$RemoteDir' 2>/dev/null | grep -E '^clinic_system-[0-9]{8}-[0-9]{6}\.sql\.gz$'"
    if ($LASTEXITCODE -ne 0 -or -not $remote) {
        throw "無法列出雲端主機上的備份檔（ssh 結束碼 $LASTEXITCODE）"
    }

    # 2. 下載本機還沒有的檔案（先存成 .part，完整後才改名）
    foreach ($name in @($remote)) {
        $name = $name.Trim()
        $dest = Join-Path $LocalDir $name
        if (Test-Path $dest) { continue }
        $part = "$dest.part"
        & scp @scpOpts "${Server}:$RemoteDir/$name" $part
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path $part) -or (Get-Item $part).Length -lt 100) {
            Remove-Item -Force -ErrorAction SilentlyContinue $part
            $problems += "下載失敗：$name"
            continue
        }
        # gzip 檔頭檢查（1F 8B），避免存到不完整或錯誤的檔案
        $fs = [IO.File]::OpenRead($part)
        try { $b1 = $fs.ReadByte(); $b2 = $fs.ReadByte() } finally { $fs.Close() }
        if ($b1 -ne 0x1F -or $b2 -ne 0x8B) {
            Remove-Item -Force $part
            $problems += "檔案格式不對（不是 gzip）：$name"
            continue
        }
        Move-Item -Force $part $dest
        $downloaded++
        Log "已下載 $name（$((Get-Item $dest).Length) bytes）"
    }
} catch {
    $problems += $_.Exception.Message
}

# 3. 刪除超過保留天數的本機備份（依檔名中的日期，不依檔案修改時間）
$cutoff = (Get-Date).AddDays(-$KeepDays)
Get-ChildItem -Path $LocalDir -Filter "clinic_system-*.sql.gz" | ForEach-Object {
    if ($_.Name -match '^clinic_system-(\d{8})-\d{6}\.sql\.gz$') {
        $d = [datetime]::ParseExact($Matches[1], "yyyyMMdd", $null)
        if ($d -lt $cutoff) { Remove-Item -Force $_.FullName; Log "已刪除過期備份 $($_.Name)" }
    }
}

# 4. 檢查本機最新的一份是否夠新
$newest = Get-ChildItem -Path $LocalDir -Filter "clinic_system-*.sql.gz" | Sort-Object Name | Select-Object -Last 1
if (-not $newest) {
    $problems += "本機沒有任何備份檔"
} elseif ($newest.Name -match '^clinic_system-(\d{8}-\d{6})\.sql\.gz$') {
    $taken = [datetime]::ParseExact($Matches[1], "yyyyMMdd-HHmmss", $null)
    $ageH = [int]((Get-Date) - $taken).TotalHours
    if ($ageH -gt $MaxAgeHours) { $problems += "最新備份已經 $ageH 小時：$($newest.Name)" }
}

# 5. 磁碟空間
$drive = (Get-Item $LocalDir).PSDrive
$freeGB = [math]::Round($drive.Free / 1GB, 1)
if ($freeGB -lt 2) { $problems += "$($drive.Name): 剩餘空間只有 $freeGB GB" }

if ($problems.Count -eq 0) {
    Log "OK：本次下載 $downloaded 份，最新 $($newest.Name)，剩餘空間 $freeGB GB"
    Ping-Hc "" "ok downloaded=$downloaded newest=$($newest.Name)"
    exit 0
} else {
    Log ("FAILED：" + ($problems -join "；"))
    Ping-Hc "/fail" ($problems -join "`n")
    exit 1
}
