# 워프럭 - 원신 / 붕괴: 스타레일 / 젠레스 존 제로 기록 URL을 한 번에 찾는 스크립트 (베타)
#
# 사용법 (PowerShell): 사이트 주소 뒤에 ?beta를 붙이면 보이는 "원신·스타레일·젠레스를 한 번에 불러오기"를 체크하고
# "명령 복사"를 붙여넣으면 이 파일의 최신판을 받아서 바로 실행합니다 (저장하지 않음).
#
# 하는 일 (읽기만 합니다)
#   세 게임마다 get-gacha-url.ps1과 같은 방법으로 기록 URL을 찾습니다 (게임 로그 → 웹 캐시 → 유효한지 확인).
#   설치하지 않았거나 기록을 연 적 없는 게임, URL이 만료된 게임, 읽다가 오류가 난 게임은 건너뛰고
#   찾은 URL만 한 줄에 하나씩 클립보드에 복사합니다. 워프럭이 게임마다 나눠서 불러옵니다.
#
# 한 게임만 찾는 get-gacha-url.ps1은 그대로 두고 따로 만든 파일입니다: 이 파일에 문제가 있어도 기존 명령은 영향을 받지 않습니다.
# 이 파일은 UTF-8(BOM)로 저장해야 Windows PowerShell 5.1에서 한글과 중국어 경로가 깨지지 않습니다.

$ErrorActionPreference = 'Stop'
# Windows PowerShell 5.1은 기본 TLS 버전이 낮을 수 있다 (사용자 창에서 돌기도 하니 있던 설정은 그대로 두고 1.2만 더한다)
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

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

# 사이트의 명령은 이 스크립트를 사용자의 PowerShell 창 안에서 돌린다. exit를 쓰면 그 창이 닫히므로,
# 안내를 보여 준 뒤 아래 맨 끝의 catch까지 빠져나간다
$stopSignal = 'warpluck-stop'

function Fail([string]$message) {
    Write-Host $message -ForegroundColor Red
    throw $stopSignal
}

# ─── 호요버스 (원신·스타레일·젠레스) ───────────────────────────────────
# 찾으면 @{ Url; Note }, 못 찾으면 @{ Error = 안내 }를 돌려준다 (세 게임을 한 번에 찾을 때 한 게임이 없어도 멈추지 않게)
function Find-HoyoUrl($config) {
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
        return @{ Error = "$($config.Name) 설치 경로를 찾지 못했어요. PC에서 게임을 켜고 $($config.History)을 한 번 연 뒤 다시 실행해 주세요." }
    }

    # 2. 버전마다 폴더가 생기므로 가장 최근에 쓰인 캐시 파일을 고른다
    $cacheRoot = Join-Path $dataPath 'webCaches'
    if (-not (Test-Path $cacheRoot)) {
        return @{ Error = "웹 캐시 폴더가 없어요: $cacheRoot`n게임에서 $($config.History)을 한 번 열어 주세요." }
    }
    $cacheFile = Get-ChildItem -Path $cacheRoot -Recurse -Filter 'data_2' -File |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
    if (-not $cacheFile) {
        return @{ Error = "기록 캐시를 찾지 못했어요. 게임에서 $($config.History)을 한 번 열어 주세요." }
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
        return @{ Error = "기록 URL을 찾지 못했어요. 게임에서 $($config.History)을 열고 몇 페이지 넘긴 뒤 다시 실행해 주세요." }
    }

    if ($apiUrls.Count -eq 0) {
        return @{ Url = $all[$all.Count - 1]; Note = '기록 API URL 대신 기록 웹페이지 URL을 찾았어요. 그대로 붙여넣어도 돼요.' }
    }
    # 캐시 뒤쪽이 최신이므로 뒤에서부터 최대 5개까지 유효한지 확인한다
    for ($i = $apiUrls.Count - 1; $i -ge [Math]::Max(0, $apiUrls.Count - 5); $i--) {
        $url = $apiUrls[$i]
        try {
            $response = Invoke-RestMethod -Uri $url -TimeoutSec 10
            if ($response.retcode -eq 0) { return @{ Url = $url } }
        } catch {
            # 네트워크 오류면 다음 후보로
        }
        Start-Sleep -Milliseconds 500
    }
    return @{ Error = "찾은 URL이 모두 만료됐어요(약 24시간). 게임에서 $($config.History)을 다시 열고 스크립트를 다시 실행해 주세요." }
}

try {
    # 호요버스 세 게임 한 번에: 찾은 URL을 한 줄에 하나씩 복사한다. 워프럭이 게임마다 나눠서 불러온다.
    # 한 게임을 못 찾아도(설치하지 않았거나 기록을 연 적이 없음) 나머지 게임은 계속 찾는다
    $urls = New-Object System.Collections.Generic.List[string]
    $names = New-Object System.Collections.Generic.List[string]
    foreach ($key in @('genshin', 'starrail', 'zzz')) {
        $config = $games[$key]
        Write-Host "$($config.Name) 기록 URL을 찾는 중이에요..."
        try {
            $result = Find-HoyoUrl $config
        } catch {
            $result = @{ Error = "예상하지 못한 오류가 났어요: $($_.Exception.Message)" }
        }
        if ($result.Error) {
            Write-Host "  건너뛰어요. $($result.Error)" -ForegroundColor Yellow
            continue
        }
        if ($result.Note) { Write-Host "  $($result.Note)" -ForegroundColor Yellow }
        Write-Host '  찾았어요.' -ForegroundColor Green
        $urls.Add($result.Url)
        $names.Add($config.Name)
    }
    if ($urls.Count -eq 0) {
        Fail '세 게임 모두 기록 URL을 찾지 못했어요. 불러올 게임을 켜고 기록 화면을 한 번 연 뒤 다시 실행해 주세요.'
    }
    Set-Clipboard -Value ($urls -join "`r`n")
    Write-Host ''
    Write-Host "$($names -join ', ') 기록 URL $($urls.Count)개를 클립보드에 복사했어요. 워프럭에 한 번에 붙여넣어 주세요." -ForegroundColor Green
    Write-Host ''
} catch {
    # Fail은 안내를 이미 보여 줬다. 그 밖의 오류만 짧게 보여 준다
    if ("$_" -ne $stopSignal) {
        Write-Host "예상하지 못한 오류가 났어요: $($_.Exception.Message)" -ForegroundColor Red
    }
}
