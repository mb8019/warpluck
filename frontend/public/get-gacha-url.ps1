# 워프럭 - 원신 / 붕괴: 스타레일 / 젠레스 존 제로 / 명조 뽑기 기록 URL 추출 스크립트
#
# 사용법 (PowerShell):
#   powershell -ExecutionPolicy Bypass -File "$HOME\Downloads\get-gacha-url.ps1" genshin
#   (게임: genshin = 원신, starrail = 붕괴: 스타레일, zzz = 젠레스 존 제로, wuwa = 명조)
#
# 하는 일 (읽기만 합니다)
#   1. 게임 로그에서 게임 설치 경로를 찾습니다.
#   2. 게임의 웹 캐시 파일(webCaches/.../data_2)에서 가장 최근 뽑기 기록 URL을 찾습니다.
#      명조는 게임 로그(Client.log)에 남은 튜닝 기록 링크를 찾습니다.
#   3. URL이 아직 유효한지 한 번 확인하고 클립보드에 복사합니다.
#
# 이 URL은 뽑기 기록을 "조회"만 할 수 있는 링크입니다 (호요버스 약 24시간, 명조는 그보다 짧을 수 있음).
# 계정 비밀번호나 HoYoLAB 쿠키는 다루지 않습니다.
# 명조 설치 위치를 못 찾으면 로그 파일을 직접 알려 주세요:
#   ... get-gacha-url.ps1 wuwa -LogPath "D:\Wuthering Waves\Wuthering Waves Game\Client\Saved\Logs\Client.log"
# 이 파일은 UTF-8(BOM)로 저장해야 Windows PowerShell 5.1에서 한글과 중국어 경로가 깨지지 않습니다.

param(
    [ValidateSet('genshin', 'starrail', 'zzz', 'wuwa')]
    [string]$Game = 'starrail',
    # 명조: 자동으로 못 찾을 때 Client.log 위치
    [string]$LogPath = ''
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

# ─── 명조 (쿠로 게임즈) ───────────────────────────────────────────────
# 명조는 웹 캐시가 아니라 게임 로그(Client.log)에 튜닝 기록 링크가 남는다.
# 3.4부터는 로그가 바이트마다 뒤섞여(XOR) 있어서, 섞인 모양의 링크 머리를 찾은 뒤 그 근처만 풀어서 읽는다.
$wuwaPattern = '^https://aki-gm-resources(-oversea)?\.aki-game\.(com|net)/aki/gacha/index\.html#/record[^\s"''<>\\]*'

function Get-WuwaLogs {
    if ($LogPath) {
        if (-not (Test-Path -LiteralPath $LogPath)) { Fail "로그 파일이 없어요: $LogPath" }
        return @(Get-Item -LiteralPath $LogPath)
    }
    $roots = New-Object System.Collections.Generic.List[string]
    # 1. 켜져 있는 게임의 실행 파일 위치 (...\Wuthering Waves Game\Client\Binaries\Win64\Client-Win64-Shipping.exe)
    foreach ($name in @('Client-Win64-Shipping', 'Wuthering Waves', 'WutheringWaves')) {
        foreach ($process in @(Get-Process -Name $name -ErrorAction SilentlyContinue)) {
            $dir = if ($process.Path) { Split-Path $process.Path -Parent } else { $null }
            for ($i = 0; $i -lt 5 -and $dir; $i++) {
                $roots.Add($dir)
                $dir = Split-Path $dir -Parent
            }
        }
    }
    # 2. 설치 정보 (공식 런처·Epic·Steam)
    $uninstall = @('HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\*',
                   'HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\*',
                   'HKCU:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\*')
    foreach ($key in $uninstall) {
        Get-ItemProperty -Path $key -ErrorAction SilentlyContinue |
            Where-Object { $_.DisplayName -match 'Wuthering Waves|鸣潮|명조' -and $_.InstallLocation } |
            ForEach-Object { $roots.Add($_.InstallLocation) }
    }
    # 3. 자주 쓰는 설치 위치
    foreach ($drive in @(Get-PSDrive -PSProvider FileSystem -ErrorAction SilentlyContinue)) {
        foreach ($relative in @('Wuthering Waves', 'Program Files\Wuthering Waves', 'Program Files\Epic Games\WutheringWavesj3oFh',
                                'SteamLibrary\steamapps\common\Wuthering Waves', 'Program Files (x86)\Steam\steamapps\common\Wuthering Waves')) {
            $roots.Add((Join-Path $drive.Root $relative))
        }
    }
    $logs = @{}
    foreach ($root in $roots) {
        foreach ($sub in @('Client\Saved\Logs', 'Wuthering Waves Game\Client\Saved\Logs', 'Saved\Logs')) {
            $dir = Join-Path $root $sub
            if (Test-Path -LiteralPath $dir) {
                # Client.log와 지난 실행의 백업 로그
                Get-ChildItem -LiteralPath $dir -Filter '*.log' -File -ErrorAction SilentlyContinue |
                    ForEach-Object { $logs[$_.FullName] = $_ }
            }
        }
    }
    return @($logs.Values | Sort-Object LastWriteTime -Descending)
}

function Read-LogTail([string]$path) {
    # 게임이 쓰는 중이어도 읽을 수 있게 공유 모드로 연다. 링크는 최근에 남으므로 끝부분 16MB만 본다
    $stream = [System.IO.File]::Open($path, 'Open', 'Read', 'ReadWrite')
    try {
        $length = [int][Math]::Min($stream.Length, 16MB)
        [void]$stream.Seek(-$length, 'End')
        $buffer = New-Object byte[] $length
        $read = 0
        while ($read -lt $length) {
            $count = $stream.Read($buffer, $read, $length - $read)
            if ($count -le 0) { break }
            $read += $count
        }
        return ,$buffer
    } finally {
        $stream.Dispose()
    }
}

function Find-WuwaLinks([byte[]]$bytes) {
    $latin1 = [System.Text.Encoding]::GetEncoding(28591)
    $text = $latin1.GetString($bytes)
    $links = New-Object System.Collections.Generic.List[string]
    # 그대로 적힌 링크 (3.3 이전 로그)
    foreach ($match in [regex]::Matches($text, ($wuwaPattern -replace '^\^', ''))) { $links.Add($match.Value) }
    # 뒤섞인 링크: 홀수 바이트는 0xA5, 짝수 바이트는 0xEF와 XOR하면 원래 글자가 된다
    $decode = New-Object byte[] 256
    $encode = New-Object byte[] 256
    for ($v = 0; $v -lt 256; $v++) {
        $plain = if ($v % 2 -eq 1) { $v -bxor 0xA5 } else { $v -bxor 0xEF }
        $decode[$v] = $plain
        $encode[$plain] = $v
    }
    $needle = -join ([System.Text.Encoding]::ASCII.GetBytes('https://aki-gm-resources') | ForEach-Object { [char]$encode[$_] })
    $at = $text.IndexOf($needle, [StringComparison]::Ordinal)
    while ($at -ge 0) {
        $size = [Math]::Min(4096, $bytes.Length - $at)
        $window = New-Object byte[] $size
        for ($i = 0; $i -lt $size; $i++) { $window[$i] = $decode[$bytes[$at + $i]] }
        $match = [regex]::Match($latin1.GetString($window), $wuwaPattern)
        if ($match.Success) { $links.Add($match.Value) }
        $at = $text.IndexOf($needle, $at + 1, [StringComparison]::Ordinal)
    }
    return ,$links
}

function Test-WuwaLink([string]$link) {
    $params = @{}
    foreach ($pair in $link.Substring($link.IndexOf('?') + 1).Split('&')) {
        $kv = $pair.Split('=', 2)
        if ($kv.Count -eq 2) { $params[$kv[0]] = [Uri]::UnescapeDataString($kv[1]) }
    }
    $global = $link -match '-oversea' -or $params['svr_area'] -eq 'global'
    $api = if ($env:WARPLUCK_WUWA_API) { $env:WARPLUCK_WUWA_API }
           elseif ($global) { 'https://gmserver-api.aki-game2.net/gacha/record/query' }
           else { 'https://gmserver-api.aki-game2.com/gacha/record/query' }
    $lang = if ($params['lang']) { $params['lang'] } else { 'ko' }
    $body = @{ playerId = $params['player_id']; cardPoolId = $params['resources_id']; cardPoolType = 1
               serverId = $params['svr_id']; languageCode = $lang; recordId = $params['record_id'] } | ConvertTo-Json -Compress
    $response = Invoke-RestMethod -Uri $api -Method Post -ContentType 'application/json' -Body $body -TimeoutSec 10
    return ($response.code -eq 0)
}

if ($Game -eq 'wuwa') {
    Write-Host '명조 튜닝 기록 링크를 찾는 중이에요...'
    $logFiles = Get-WuwaLogs
    if ($logFiles.Count -eq 0) {
        Fail "명조 게임 로그(Client.log)를 찾지 못했어요. PC에서 명조를 켜고 튜닝 → 튜닝 기록을 연 뒤, 게임을 켠 채로 다시 실행해 주세요."
    }
    $candidates = New-Object System.Collections.Generic.List[string]
    foreach ($log in $logFiles) {
        $found = Find-WuwaLinks (Read-LogTail $log.FullName)
        # 로그 뒤쪽이 최신이다
        for ($i = $found.Count - 1; $i -ge 0; $i--) {
            if (-not $candidates.Contains($found[$i])) { $candidates.Add($found[$i]) }
        }
        if ($candidates.Count -gt 0) { break }
    }
    if ($candidates.Count -eq 0) {
        Fail "튜닝 기록 링크를 찾지 못했어요. 게임에서 튜닝 → 튜닝 기록을 연 뒤 바로 다시 실행해 주세요."
    }
    $link = $null
    $checked = $false
    foreach ($candidate in ($candidates | Select-Object -First 5)) {
        try {
            if (Test-WuwaLink $candidate) {
                $link = $candidate
                break
            }
            $checked = $true
        } catch {
            # 네트워크 오류면 다음 후보로
        }
        Start-Sleep -Milliseconds 300
    }
    if (-not $link) {
        if ($checked) {
            Fail "찾은 링크가 모두 만료됐어요. 게임에서 튜닝 기록을 다시 연 뒤 바로 다시 실행해 주세요."
        }
        $link = $candidates[0]
        Write-Host '링크가 아직 쓸 수 있는지 확인하지 못했어요(인터넷 연결 확인). 그대로 붙여넣어 보세요.' -ForegroundColor Yellow
    }
    Set-Clipboard -Value $link
    Write-Host ''
    Write-Host '명조 튜닝 기록 링크를 클립보드에 복사했어요. 워프럭에 붙여넣어 주세요. (링크는 금방 만료될 수 있어요)' -ForegroundColor Green
    Write-Host ''
    exit 0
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
