# 워프럭 - 원신 / 붕괴: 스타레일 / 젠레스 존 제로 뽑기 기록 URL 추출 스크립트
#
# 사용법 (PowerShell):
#   powershell -ExecutionPolicy Bypass -File "$HOME\Downloads\get-gacha-url.ps1" genshin
#   (게임: genshin = 원신, starrail = 붕괴: 스타레일, zzz = 젠레스 존 제로)
#
# 하는 일 (읽기만 합니다)
#   1. 게임 로그에서 게임 설치 경로를 찾습니다.
#   2. 게임의 웹 캐시 파일(webCaches/.../data_2)에서 가장 최근 뽑기 기록 URL을 찾습니다.
#   3. URL이 아직 유효한지 한 번 확인하고 클립보드에 복사합니다.
#
# 이 URL은 약 24시간 동안 뽑기 기록을 "조회"만 할 수 있는 링크입니다.
# 계정 비밀번호나 HoYoLAB 쿠키는 다루지 않습니다.
# 이 파일은 UTF-8(BOM)로 저장해야 Windows PowerShell 5.1에서 한글과 중국어 경로가 깨지지 않습니다.

param(
    [ValidateSet('genshin', 'starrail', 'zzz')]
    [string]$Game = 'starrail'
)

$ErrorActionPreference = 'Stop'
# Windows PowerShell 5.1은 기본 TLS 버전이 낮을 수 있다
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$local = Join-Path $env:USERPROFILE 'AppData\LocalLow'
$games = @{
    genshin  = @{
        Name    = '원신'
        History = '기원 화면의 기록'
        Logs    = @('miHoYo\Genshin Impact\output_log.txt', 'miHoYo\原神\output_log.txt',
                    'miHoYo\Genshin Impact\Player.log', 'HoYoverse\Genshin Impact\Player.log',
                    'Cognosphere\Genshin Impact\Player.log')
        DataDir = '(GenshinImpact_Data|YuanShen_Data)'
        Keyword = 'hk4e'
    }
    starrail = @{
        Name    = '붕괴: 스타레일'
        History = '워프 화면의 기록'
        Logs    = @('Cognosphere\Star Rail\Player.log', 'Cognosphere\Star Rail\Player-prev.log',
                    'miHoYo\崩坏：星穹铁道\Player.log', 'miHoYo\崩坏：星穹铁道\Player-prev.log')
        DataDir = 'StarRail_Data'
        Keyword = 'hkrpg'
    }
    zzz      = @{
        Name    = '젠레스 존 제로'
        History = '변조 화면의 변조 기록'
        Logs    = @('miHoYo\ZenlessZoneZero\Player.log', 'miHoYo\ZenlessZoneZero\Player-prev.log',
                    'Cognosphere\ZenlessZoneZero\Player.log', 'miHoYo\绝区零\Player.log')
        DataDir = 'ZenlessZoneZero_Data'
        Keyword = 'nap'
    }
}
$config = $games[$Game]

function Fail([string]$message) {
    Write-Host $message -ForegroundColor Red
    exit 1
}

Write-Host "$($config.Name) 기록 URL을 찾는 중이에요..."

# 1. 로그에서 설치 경로 찾기
$dataPath = $null
foreach ($relative in $config.Logs) {
    $logPath = Join-Path $local $relative
    if (-not (Test-Path $logPath)) { continue }
    $logText = Get-Content -Path $logPath -Raw -Encoding UTF8
    $match = [regex]::Match($logText, "[A-Za-z]:[\\/][^\r\n]*?$($config.DataDir)")
    if ($match.Success) {
        $dataPath = $match.Value
        break
    }
}
if (-not $dataPath) {
    Fail "$($config.Name) 설치 경로를 찾지 못했어요. PC에서 게임을 켜고 $($config.History)을 한 번 연 뒤 다시 실행해 주세요."
}

# 2. 버전마다 폴더가 생기므로 가장 최근에 쓰인 캐시 파일을 고른다
$cacheRoot = Join-Path $dataPath 'webCaches'
if (-not (Test-Path $cacheRoot)) {
    Fail "웹 캐시 폴더가 없어요: $cacheRoot`n게임에서 $($config.History)을 한 번 열어 주세요."
}
$cacheFile = Get-ChildItem -Path $cacheRoot -Recurse -Filter 'data_2' -File |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1
if (-not $cacheFile) {
    Fail "기록 캐시를 찾지 못했어요. 게임에서 $($config.History)을 한 번 열어 주세요."
}

# 게임이 켜져 있으면 파일이 잠겨 있을 수 있어서 복사본을 읽는다
$tempFile = Join-Path $env:TEMP "warpluck_data_2_$PID"
Copy-Item -Path $cacheFile.FullName -Destination $tempFile -Force
try {
    $cacheText = [System.IO.File]::ReadAllText($tempFile, [System.Text.Encoding]::UTF8)
} finally {
    Remove-Item -Path $tempFile -Force -ErrorAction SilentlyContinue
}

# 3. authkey가 든 URL 중 이 게임 것만 고른다. 기록 API URL(…GachaLog?)을 우선하고,
#    없으면 기록 웹페이지 URL을 쓴다 (워프럭 서버가 같은 authkey로 API 주소를 만든다)
$all = @([regex]::Matches($cacheText, 'https://[^\s\x00"''<>]+') |
    ForEach-Object { $_.Value } |
    Where-Object { $_ -match 'authkey=' -and $_ -match $config.Keyword })
$apiUrls = @($all | Where-Object { $_ -match 'GachaLog\?' })
if ($all.Count -eq 0) {
    Fail "기록 URL을 찾지 못했어요. 게임에서 $($config.History)을 열고 몇 페이지 넘긴 뒤 다시 실행해 주세요."
}

$found = $null
if ($apiUrls.Count -gt 0) {
    # 캐시 뒤쪽이 최신이므로 뒤에서부터 최대 5개까지 유효한지 확인한다
    for ($i = $apiUrls.Count - 1; $i -ge [Math]::Max(0, $apiUrls.Count - 5); $i--) {
        $url = $apiUrls[$i]
        try {
            $response = Invoke-RestMethod -Uri $url -TimeoutSec 10
            if ($response.retcode -eq 0) {
                $found = $url
                break
            }
        } catch {
            # 네트워크 오류면 다음 후보로
        }
        Start-Sleep -Milliseconds 500
    }
    if (-not $found) {
        Fail "찾은 URL이 모두 만료됐어요(약 24시간). 게임에서 $($config.History)을 다시 열고 스크립트를 다시 실행해 주세요."
    }
} else {
    $found = $all[$all.Count - 1]
    Write-Host '기록 API URL 대신 기록 웹페이지 URL을 찾았어요. 그대로 붙여넣어도 돼요.' -ForegroundColor Yellow
}

Set-Clipboard -Value $found
Write-Host ''
Write-Host "$($config.Name) 기록 URL을 클립보드에 복사했어요. 워프럭에 붙여넣어 주세요." -ForegroundColor Green
Write-Host ''
