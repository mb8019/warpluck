# 워프럭 - 붕괴: 스타레일 워프 기록 URL 추출 스크립트
#
# 하는 일 (읽기만 합니다)
#   1. 게임 로그(Player.log)에서 게임 설치 경로를 찾습니다.
#   2. 게임의 웹 캐시 파일(webCaches/.../data_2)에서 가장 최근 워프 기록 API URL을 찾습니다.
#   3. URL이 아직 유효한지 한 번 확인하고 클립보드에 복사합니다.
#
# 이 URL은 약 24시간 동안 워프 기록을 "조회"만 할 수 있는 링크입니다.
# 계정 비밀번호나 HoYoLAB 쿠키는 다루지 않습니다.
# 이 파일은 UTF-8(BOM)로 저장해야 Windows PowerShell 5.1에서 한글이 깨지지 않습니다.

$ErrorActionPreference = 'Stop'
# Windows PowerShell 5.1은 기본 TLS 버전이 낮을 수 있다
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

function Fail([string]$message) {
    Write-Host $message -ForegroundColor Red
    exit 1
}

$logCandidates = @(
    (Join-Path $env:USERPROFILE 'AppData\LocalLow\Cognosphere\Star Rail\Player.log'),
    (Join-Path $env:USERPROFILE 'AppData\LocalLow\miHoYo\崩坏：星穹铁道\Player.log')
)
$logPath = $logCandidates | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $logPath) {
    Fail '게임 로그를 찾지 못했어요. PC에서 게임을 한 번 실행한 뒤 다시 시도해 주세요.'
}

$logText = Get-Content -Path $logPath -Raw -Encoding UTF8
$match = [regex]::Match($logText, '[A-Za-z]:[\\/][^\r\n]*?StarRail_Data')
if (-not $match.Success) {
    Fail '게임 설치 경로를 찾지 못했어요. 게임을 켜고 워프 기록을 한 번 연 뒤 다시 시도해 주세요.'
}
$cacheRoot = Join-Path $match.Value 'webCaches'
if (-not (Test-Path $cacheRoot)) {
    Fail "웹 캐시 폴더가 없어요: $cacheRoot`n게임에서 워프 기록을 한 번 열어 주세요."
}

# 버전마다 폴더가 생기므로 가장 최근에 쓰인 캐시 파일을 고른다
$cacheFile = Get-ChildItem -Path $cacheRoot -Recurse -Filter 'data_2' -File |
    Sort-Object LastWriteTime -Descending |
    Select-Object -First 1
if (-not $cacheFile) {
    Fail '워프 기록 캐시를 찾지 못했어요. 게임에서 워프 기록을 한 번 열어 주세요.'
}

# 게임이 켜져 있으면 파일이 잠겨 있을 수 있어서 복사본을 읽는다
$tempFile = Join-Path $env:TEMP "warpluck_data_2_$PID"
Copy-Item -Path $cacheFile.FullName -Destination $tempFile -Force
try {
    $cacheText = [System.IO.File]::ReadAllText($tempFile, [System.Text.Encoding]::UTF8)
} finally {
    Remove-Item -Path $tempFile -Force -ErrorAction SilentlyContinue
}

$urls = @([regex]::Matches($cacheText, 'https://[^\s\x00"''<>]*getGachaLog\?[^\s\x00"''<>]*') |
    ForEach-Object { $_.Value })
if ($urls.Count -eq 0) {
    Fail '워프 기록 URL을 찾지 못했어요. 게임에서 워프 기록을 열고 몇 페이지 넘긴 뒤 다시 시도해 주세요.'
}

# 캐시 뒤쪽이 최신이므로 뒤에서부터 최대 5개까지 유효한지 확인한다
$found = $null
for ($i = $urls.Count - 1; $i -ge [Math]::Max(0, $urls.Count - 5); $i--) {
    $url = $urls[$i]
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
    Fail '찾은 URL이 모두 만료됐어요(약 24시간). 게임에서 워프 기록을 다시 열고 스크립트를 다시 실행해 주세요.'
}

Set-Clipboard -Value $found
Write-Host ''
Write-Host '워프 기록 URL을 클립보드에 복사했어요. 워프럭에 붙여넣어 주세요.' -ForegroundColor Green
Write-Host ''
