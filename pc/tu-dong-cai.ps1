# Cài bản APK mới nhất trong thư mục releases vào điện thoại đang cắm cáp USB.
# Chạy bằng tu-dong-cai.cmd và để cửa sổ mở. Đóng cửa sổ là dừng.
param(
    [string]$Releases = (Join-Path $PSScriptRoot '..\releases'),
    [string]$Adb = (Join-Path $PSScriptRoot 'platform-tools\adb.exe'),
    [switch]$Once
)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.Encoding]::UTF8

function Say($text) { Write-Host "$(Get-Date -Format 'HH:mm:ss')  $text" }

# Windows PowerShell 5 coi mọi dòng adb ghi ra stderr là lỗi, nên tạm nới trong lúc gọi.
function Invoke-Adb {
    $ErrorActionPreference = 'Continue'
    (& $Adb @args 2>&1 | ForEach-Object { "$_" }) -join "`n"
}

function Install-Adb {
    Say 'Chưa có adb. Đang tải từ Google (khoảng 8 MB)...'
    $zip = Join-Path $PSScriptRoot 'platform-tools.zip'
    [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
    $ProgressPreference = 'SilentlyContinue'
    Invoke-WebRequest 'https://dl.google.com/android/repository/platform-tools-latest-windows.zip' -OutFile $zip -UseBasicParsing
    Expand-Archive $zip $PSScriptRoot -Force
    Remove-Item $zip
}

function Get-NewestApk {
    Get-ChildItem $Releases -Filter *.apk | Sort-Object LastWriteTime -Descending | Select-Object -First 1
}

# File còn đang được chép vào thì chưa mở riêng được.
function Test-Ready($file) {
    try { [IO.File]::Open($file.FullName, 'Open', 'Read', 'None').Close(); $true } catch { $false }
}

# Cài đè lúc đang đồng bộ sẽ làm lần đồng bộ đó dừng. Thông báo 1 là đang tải, 3 là đang chờ mạng.
function Test-Syncing { (Invoke-Adb -d shell dumpsys notification) -match 'pkg=vn\.foursync .*\bid=[13] ' }

if (-not (Test-Path $Adb)) { Install-Adb }
$handled = ''
$failed = $false
$waiting = $false
$lastState = ''
do {
    $state = Invoke-Adb -d get-state
    $connected = $state -match '(?m)^device$'
    if ($state -ne $lastState) {
        if ($connected) { Say 'Đã thấy điện thoại. Có bản mới sẽ tự cài.' }
        elseif ($state -match 'unauthorized') { Say 'Hãy mở khóa điện thoại và bấm Cho phép gỡ lỗi USB.' }
        else { Say 'Chưa thấy điện thoại. Hãy cắm cáp và bật Gỡ lỗi USB.' }
        $lastState = $state
        if ($failed) { $handled = '' } # cắm lại thì thử lại
    }
    $apk = Get-NewestApk
    if ($connected -and $apk) {
        $version = "$($apk.Name) $($apk.LastWriteTimeUtc.Ticks)"
        if ($version -ne $handled -and (Test-Ready $apk)) {
            if (Test-Syncing) {
                if (-not $waiting) { Say "Có $($apk.Name). Điện thoại đang đồng bộ, xong sẽ tự cài." }
                $waiting = $true
                if (-not $Once) { Start-Sleep -Seconds 15 }
                continue
            }
            $waiting = $false
            Say "Đang cài $($apk.Name)..."
            $result = Invoke-Adb -d install -r $apk.FullName
            $failed = $result -notmatch '(?m)^Success'
            if (-not $failed) { Say 'Đã cài xong. Mở ứng dụng để thử.' }
            else { Say "Không cài được: $result" }
            $handled = $version
        }
    }
    if (-not $Once) { Start-Sleep -Seconds 2 }
} until ($Once)
