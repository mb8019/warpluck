# 워프럭 - 원신 / 붕괴: 스타레일 / 젠레스 존 제로 / 명조 뽑기 기록 URL 추출 스크립트
#
# 사용법 (PowerShell): 사이트의 "명령 복사"를 붙여넣으면 이 파일의 최신판을 받아서 바로 실행합니다 (저장하지 않음).
#   내려받은 파일로 실행하려면:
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
# 명조 설치 위치를 못 찾으면 실행 중에 설치 경로를 물어봅니다. 미리 알려 주려면 설치 폴더나 로그 파일을 넣어 주세요:
#   ... get-gacha-url.ps1 wuwa -LogPath "D:\Wuthering Waves"
# 이 파일은 UTF-8(BOM)로 저장해야 Windows PowerShell 5.1에서 한글과 중국어 경로가 깨지지 않습니다.

param(
    [ValidateSet('genshin', 'starrail', 'zzz', 'wuwa')]
    [string]$Game = 'starrail',
    # 명조: 자동으로 못 찾을 때 설치 폴더나 Client.log 위치
    [string]$LogPath = ''
)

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
$config = $games[$Game]

# 사이트의 명령은 이 스크립트를 사용자의 PowerShell 창 안에서 돌린다. exit를 쓰면 그 창이 닫히므로,
# 안내를 보여 준 뒤 아래 맨 끝의 catch까지 빠져나간다
$stopSignal = 'warpluck-stop'

function Fail([string]$message) {
    Write-Host $message -ForegroundColor Red
    throw $stopSignal
}

# ─── 명조 (쿠로 게임즈) ───────────────────────────────────────────────
# 명조는 웹 캐시가 아니라 게임 로그(Client.log)에 튜닝 기록 링크가 남는다.
# 3.4부터는 로그가 바이트마다 뒤섞여(XOR) 있어서, 섞인 모양의 링크 머리를 찾은 뒤 그 근처만 풀어서 읽는다.
$wuwaPattern = '^https://aki-gm-resources(-oversea)?\.aki-game\.(com|net)/aki/gacha/index\.html#/record[^\s"''<>\\]*'

function Add-WuwaRoot([string]$path, [int]$up = 0) {
    # 설치 폴더나 실행 파일이 있는 폴더에서 위로 몇 단계까지 후보로 넣는다.
    # $roots·$seen은 부르는 쪽(Get-WuwaRoots)의 변수다 (중복 없이, 찾은 순서대로)
    if (-not $path) { return }
    $path = $path.Trim().Trim('"').TrimEnd('\', '/')
    for ($i = 0; $i -le $up -and $path; $i++) {
        if ($seen.Add($path)) { $roots.Add($path) }
        $path = Split-Path $path -Parent
    }
}

function Find-WuwaExePaths([object[]]$texts) {
    # 레지스트리 값에서 명조 실행 파일 경로(...\Client-Win64-Shipping.exe, ...\Wuthering Waves\launcher.exe)만 골라낸다
    $found = New-Object System.Collections.Generic.List[string]
    foreach ($text in $texts) {
        $value = [string]$text
        if ($value -notmatch '(?i)wuthering|鸣潮|명조|client-win64-shipping') { continue }
        foreach ($match in [regex]::Matches($value, '(?i)[a-z]:[\\/][^|"<>*?\r\n]*?\.exe')) {
            if ($match.Value -match '(?i)wuthering|鸣潮|명조|client-win64-shipping') { $found.Add($match.Value) }
        }
    }
    return ,$found
}

function Get-RegistryValues([string]$key, [switch]$Names) {
    $item = Get-ItemProperty -LiteralPath $key -ErrorAction SilentlyContinue
    if (-not $item) { return @() }
    $values = foreach ($property in $item.PSObject.Properties) {
        if ($property.Name -like 'PS*') { continue }
        if ($Names) { $property.Name } else { [string]$property.Value }
    }
    return @($values)
}

function Get-GamingRootLocations([string]$drive) {
    # Xbox 앱 설치 위치 목록(.GamingRoot): 'RGBX', 개수(UInt32), 드라이브 기준 경로들(UTF-16, 0으로 끝남)
    $file = Join-Path $drive '.GamingRoot'
    if (-not (Test-Path -LiteralPath $file -PathType Leaf)) { return @() }
    try {
        $bytes = [System.IO.File]::ReadAllBytes($file)
        if ($bytes.Length -lt 10 -or [System.Text.Encoding]::ASCII.GetString($bytes, 0, 4) -ne 'RGBX') { return @() }
        $count = [BitConverter]::ToUInt32($bytes, 4)
        $paths = [System.Text.Encoding]::Unicode.GetString($bytes, 8, $bytes.Length - 8).Split([char]0) | Where-Object { $_ }
        return @($paths | Select-Object -First $count | ForEach-Object { Join-Path $drive $_.TrimStart('\') })
    } catch {
        return @()
    }
}

function Get-WuwaRoots {
    $roots = New-Object System.Collections.Generic.List[string]
    $seen = New-Object 'System.Collections.Generic.HashSet[string]' ([StringComparer]::OrdinalIgnoreCase)
    # 1. 켜져 있는 게임의 실행 파일 위치. 런처가 게임을 관리자 권한으로 켜면 일반 PowerShell에서는 위치가 안 보인다
    foreach ($name in @('Client-Win64-Shipping', 'Wuthering Waves', 'WutheringWaves', 'launcher')) {
        foreach ($process in @(Get-Process -Name $name -ErrorAction SilentlyContinue)) {
            $exe = $null
            try { $exe = $process.Path } catch { }
            if ($exe -and ($name -ne 'launcher' -or $exe -match '(?i)wuthering')) { Add-WuwaRoot (Split-Path $exe -Parent) 5 }
        }
    }
    # 2. 설치 정보: 공식 런처는 설치 폴더를 InstallPath에 적는다
    foreach ($key in @('HKLM:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\*',
                       'HKLM:\SOFTWARE\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall\*',
                       'HKCU:\SOFTWARE\Microsoft\Windows\CurrentVersion\Uninstall\*')) {
        foreach ($entry in @(Get-ItemProperty -Path $key -ErrorAction SilentlyContinue)) {
            if ([string]$entry.DisplayName -notmatch '(?i)wuthering|鸣潮|명조') { continue }
            Add-WuwaRoot ([string]$entry.InstallPath)
            Add-WuwaRoot ([string]$entry.InstallLocation)
            # 아이콘·제거 프로그램 위치 (설치 폴더 안에 있다)
            foreach ($match in [regex]::Matches("$($entry.DisplayIcon) $($entry.UninstallString)", '(?i)[a-z]:[\\/][^|"<>*?\r\n,]*?\.exe')) {
                Add-WuwaRoot (Split-Path $match.Value -Parent) 1
            }
        }
    }
    # 3. Windows가 실행한 프로그램을 기억해 두는 곳 (관리자 권한 없이 읽을 수 있다)
    $texts = @()
    $texts += Get-RegistryValues 'HKCU:\Software\Classes\Local Settings\Software\Microsoft\Windows\Shell\MuiCache' -Names
    $texts += Get-RegistryValues 'HKCU:\Software\Microsoft\Windows NT\CurrentVersion\AppCompatFlags\Compatibility Assistant\Store' -Names
    $texts += Get-RegistryValues 'HKLM:\SYSTEM\CurrentControlSet\Services\SharedAccess\Parameters\FirewallPolicy\FirewallRules'
    foreach ($child in @(Get-ChildItem -Path 'HKCU:\System\GameConfigStore\Children' -ErrorAction SilentlyContinue)) {
        $texts += [string](Get-ItemProperty -LiteralPath $child.PSPath -ErrorAction SilentlyContinue).MatchedExeFullPath
    }
    foreach ($exe in (Find-WuwaExePaths $texts)) { Add-WuwaRoot (Split-Path $exe -Parent) 5 }
    # 4. Steam 라이브러리
    $steamBases = @((Get-ItemProperty -LiteralPath 'HKCU:\Software\Valve\Steam' -ErrorAction SilentlyContinue).SteamPath,
                    $(if (${env:ProgramFiles(x86)}) { Join-Path ${env:ProgramFiles(x86)} 'Steam' }))
    foreach ($base in $steamBases) {
        if (-not $base) { continue }
        $vdf = Join-Path $base 'steamapps\libraryfolders.vdf'
        $libraries = @($base)
        if (Test-Path -LiteralPath $vdf) {
            try {
                $libraries += @([regex]::Matches((Get-Content -LiteralPath $vdf -Raw), '"path"\s+"([^"]+)"') | ForEach-Object { $_.Groups[1].Value -replace '\\\\', '\' })
            } catch { }
        }
        foreach ($library in $libraries) { Add-WuwaRoot (Join-Path $library 'steamapps\common\Wuthering Waves') }
    }
    # 5. Epic Games
    if ($env:ProgramData) {
        foreach ($manifest in @(Get-ChildItem -Path (Join-Path $env:ProgramData 'Epic\EpicGamesLauncher\Data\Manifests') -Filter '*.item' -File -ErrorAction SilentlyContinue)) {
            try {
                $item = Get-Content -LiteralPath $manifest.FullName -Raw -Encoding UTF8 | ConvertFrom-Json
                if ("$($item.DisplayName) $($item.InstallLocation)" -match '(?i)wuthering') { Add-WuwaRoot ([string]$item.InstallLocation) }
            } catch { }
        }
    }
    # 6. 드라이브마다: Xbox 앱 설치 위치, 자주 쓰는 경로, 이름에 명조가 든 폴더 (두 단계까지만 훑는다)
    $drives = @([System.IO.DriveInfo]::GetDrives() | Where-Object { $_.DriveType -eq 'Fixed' -and $_.IsReady } | ForEach-Object { $_.RootDirectory.FullName })
    foreach ($drive in $drives) {
        foreach ($location in @(Get-GamingRootLocations $drive) + @(Join-Path $drive 'XboxGames')) {
            Add-WuwaRoot (Join-Path $location 'Wuthering Waves\Content')
        }
        foreach ($relative in @('Wuthering Waves', 'Program Files\Wuthering Waves', 'Program Files (x86)\Wuthering Waves',
                                'Program Files\Epic Games\WutheringWavesj3oFh', 'Games\Wuthering Waves',
                                'SteamLibrary\steamapps\common\Wuthering Waves', 'Steam\steamapps\common\Wuthering Waves')) {
            Add-WuwaRoot (Join-Path $drive $relative)
        }
        foreach ($top in @(Get-ChildItem -LiteralPath $drive -Directory -ErrorAction SilentlyContinue)) {
            if ($top.Name -match '(?i)wuthering|鸣潮|명조') { Add-WuwaRoot $top.FullName }
            foreach ($child in @(Get-ChildItem -LiteralPath $top.FullName -Directory -ErrorAction SilentlyContinue)) {
                if ($child.Name -match '(?i)wuthering|鸣潮|명조') { Add-WuwaRoot $child.FullName }
            }
        }
    }
    return ,$roots
}

function Get-WuwaGameDirs([string[]]$roots) {
    # 게임 폴더(...\Wuthering Waves Game, 안에 Client 폴더가 있다). 설치 폴더를 받으면 그 아래 게임 폴더를 본다
    $dirs = New-Object System.Collections.Generic.List[string]
    foreach ($root in $roots) {
        foreach ($dir in @($root, (Join-Path $root 'Wuthering Waves Game'))) {
            if ((Test-Path -LiteralPath (Join-Path $dir 'Client')) -and -not $dirs.Contains($dir)) { $dirs.Add($dir) }
        }
    }
    return ,$dirs
}

function Get-WuwaLogFiles([string[]]$gameDirs) {
    # 튜닝 기록 링크는 Client.log(와 지난 실행의 백업 로그)에 남고, 일부 버전은 SDK 웹뷰 로그(debug.log)에도 남는다
    $logs = @{}
    foreach ($dir in $gameDirs) {
        $logDir = Join-Path $dir 'Client\Saved\Logs'
        if (Test-Path -LiteralPath $logDir) {
            Get-ChildItem -LiteralPath $logDir -Filter '*.log' -File -ErrorAction SilentlyContinue | ForEach-Object { $logs[$_.FullName] = $_ }
        }
        foreach ($sdk in @(Get-ChildItem -LiteralPath (Join-Path $dir 'Client\Binaries\Win64\ThirdParty') -Directory -Filter 'KrPcSdk*' -ErrorAction SilentlyContinue)) {
            $debugLog = Join-Path $sdk.FullName 'KRSDKRes\KRSDKWebView\debug.log'
            if (Test-Path -LiteralPath $debugLog) { $logs[$debugLog] = Get-Item -LiteralPath $debugLog }
        }
    }
    return @($logs.Values | Sort-Object LastWriteTime -Descending)
}

function Resolve-WuwaLogPath([string]$path) {
    # -LogPath나 직접 입력: 로그 파일, 게임 폴더, 설치 폴더 어느 것이든 받는다
    $path = $path.Trim().Trim('"').Trim("'")
    if (-not $path -or -not (Test-Path -LiteralPath $path)) { return @() }
    if (Test-Path -LiteralPath $path -PathType Leaf) { return @(Get-Item -LiteralPath $path) }
    $roots = @($path, (Split-Path $path -Parent), (Split-Path (Split-Path $path -Parent) -Parent)) | Where-Object { $_ }
    $logs = @(Get-WuwaLogFiles (Get-WuwaGameDirs $roots))
    if ($logs.Count -eq 0) {
        # 로그 폴더를 바로 준 경우
        $logs = @(Get-ChildItem -LiteralPath $path -Filter '*.log' -File -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending)
    }
    return $logs
}

function Test-WuwaLoggingOff([string[]]$gameDirs) {
    # 게임 설정(Engine.ini)에서 로그를 꺼 두면 링크가 남지 않는다. 고칠 파일을 알려 주기만 한다 (게임 파일은 고치지 않는다)
    foreach ($dir in $gameDirs) {
        $ini = Join-Path $dir 'Client\Saved\Config\WindowsNoEditor\Engine.ini'
        try {
            if ((Test-Path -LiteralPath $ini) -and ((Get-Content -LiteralPath $ini -Raw) -match '(?im)^\[Core\.Log\][^\[]*^\s*Global\s*=\s*(off|none)')) { return $ini }
        } catch { }
    }
    return $null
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

try {
    if ($Game -eq 'wuwa') {
        Write-Host '명조 튜닝 기록 링크를 찾는 중이에요...'
        if ($LogPath) {
            $logFiles = @(Resolve-WuwaLogPath $LogPath)
            if ($logFiles.Count -eq 0) { Fail "그 위치에서 명조 로그를 찾지 못했어요: $LogPath" }
        } else {
            $logFiles = @(Get-WuwaLogFiles (Get-WuwaGameDirs (Get-WuwaRoots)))
        }
        if ($logFiles.Count -eq 0) {
            Write-Host ''
            Write-Host '명조 게임 폴더를 자동으로 찾지 못했어요.' -ForegroundColor Yellow
            Write-Host '런처 설정에서 게임 설치 경로를 확인한 뒤, 그 경로를 붙여넣고 Enter를 눌러 주세요. (그냥 Enter를 누르면 끝나요)'
            $answer = $null
            try { $answer = Read-Host '게임 설치 경로' } catch { }
            if ($answer) { $logFiles = @(Resolve-WuwaLogPath $answer) }
            if ($logFiles.Count -eq 0) {
                Fail ("명조 게임 로그를 찾지 못했어요. 게임을 켜고 튜닝 → 튜닝 기록을 연 뒤 다시 실행해 주세요.`n" +
                      "그래도 안 되면 PowerShell을 관리자 권한으로 열어 다시 실행하거나, 설치 경로를 정확히 넣어 주세요 (예: D:\Wuthering Waves).")
            }
        }
        # 로그가 있는 게임 폴더 (...\Client\Saved\Logs\Client.log → 그 위 게임 폴더)
        $gameDirs = @($logFiles | ForEach-Object { if ($_.FullName -match '^(.*)[\\/]Client[\\/]') { $Matches[1] } } | Select-Object -Unique)
        if ($gameDirs.Count -gt 0) { Write-Host "게임 폴더: $($gameDirs[0])" -ForegroundColor DarkGray }
        $candidates = New-Object System.Collections.Generic.List[string]
        $unreadable = 0
        foreach ($log in $logFiles) {
            try {
                $bytes = Read-LogTail $log.FullName
            } catch {
                $unreadable++
                continue
            }
            $found = Find-WuwaLinks $bytes
            # 로그 뒤쪽이 최신이다
            for ($i = $found.Count - 1; $i -ge 0; $i--) {
                if (-not $candidates.Contains($found[$i])) { $candidates.Add($found[$i]) }
            }
            if ($candidates.Count -gt 0) { break }
        }
        if ($candidates.Count -eq 0) {
            $ini = Test-WuwaLoggingOff $gameDirs
            if ($ini) {
                Fail ("게임 설정에서 로그가 꺼져 있어서 링크가 남지 않아요.`n" +
                      "$ini 파일에서 [Core.Log] 부분을 지우고 게임을 다시 켠 뒤, 튜닝 기록을 열고 다시 실행해 주세요.")
            }
            if ($unreadable -eq $logFiles.Count) {
                Fail "명조 로그 파일을 읽을 권한이 없어요. PowerShell을 관리자 권한으로 열어 다시 실행해 주세요."
            }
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
        return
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
} catch {
    # Fail은 안내를 이미 보여 줬다. 그 밖의 오류만 짧게 보여 준다
    if ("$_" -ne $stopSignal) {
        Write-Host "예상하지 못한 오류가 났어요: $($_.Exception.Message)" -ForegroundColor Red
    }
}
