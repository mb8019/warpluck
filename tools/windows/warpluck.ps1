# 워프럭을 GitHub의 최신 버전(main)으로 받아서 내 PC의 Docker로 실행하고 브라우저를 연다.
# 처음 한 번 실행하면 바탕화면에 "워프럭"(최신 버전으로 실행)과 "워프럭 끄기" 바로가기를 만든다.
#
#   처음:  PowerShell에 README의 한 줄 명령을 붙여넣기
#   다음부터: 바탕화면의 "워프럭" 더블클릭
#
# Windows PowerShell 5.1이 한글을 읽도록 이 파일은 UTF-8(BOM 있음)으로 저장한다.
param(
    # 켜져 있는 워프럭을 끈다 (저장한 UID 기록은 남는다)
    [switch]$Stop,
    # 바로가기를 만들지 않는다 (시험용)
    [switch]$NoShortcut
)

# docker가 진행 상황을 stderr로 쓰므로, 오류 판단은 종료 코드로 한다
$ErrorActionPreference = 'Continue'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12

$Project = 'warpluck'
$ZipUrl = if ($env:WARPLUCK_ZIP_URL) { $env:WARPLUCK_ZIP_URL } else { 'https://github.com/mb8019/devops/archive/refs/heads/main.zip' }
$Site = 'http://localhost:8000'
$Root = if ($env:WARPLUCK_HOME) { $env:WARPLUCK_HOME } elseif ($env:LOCALAPPDATA) { Join-Path $env:LOCALAPPDATA 'WarpLuck' } else { Join-Path $HOME '.warpluck' }
$App = Join-Path $Root 'app'
$OnWindows = $env:OS -eq 'Windows_NT'

function Say([string]$Text, [string]$Color = 'White') {
    Write-Host $Text -ForegroundColor $Color
}

function Finish([int]$Code) {
    if ($OnWindows -and -not $env:WARPLUCK_NO_PAUSE) {
        Write-Host ''
        Read-Host '엔터를 누르면 이 창이 닫혀요' | Out-Null
    }
    exit $Code
}

function Fail([string]$Text) {
    Write-Host ''
    Say $Text 'Red'
    Finish 1
}

function DockerReady {
    docker info *> $null
    return $LASTEXITCODE -eq 0
}

# 1. Docker 확인 (꺼져 있으면 켜 본다)
if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
    Fail 'Docker Desktop이 설치돼 있지 않아요. https://www.docker.com/products/docker-desktop/ 에서 설치하고 다시 실행해 주세요.'
}
if ($Stop -and -not (DockerReady)) {
    # Docker가 꺼져 있으면 워프럭도 꺼져 있다: 끄려고 Docker를 켤 필요는 없다
    Say '워프럭은 이미 꺼져 있어요.' 'Green'
    Finish 0
}
if (-not (DockerReady)) {
    Say 'Docker Desktop을 켜는 중이에요... (1~2분)' 'Yellow'
    $exe = if ($env:ProgramFiles) { Join-Path $env:ProgramFiles 'Docker\Docker\Docker Desktop.exe' } else { $null }
    if ($exe -and (Test-Path $exe)) {
        Start-Process $exe
    }
    for ($i = 0; $i -lt 60 -and -not (DockerReady); $i++) {
        Start-Sleep -Seconds 3
    }
    if (-not (DockerReady)) {
        Fail 'Docker가 켜지지 않았어요. Docker Desktop을 열어 왼쪽 아래가 "Engine running"(초록색)인지 확인한 뒤 다시 실행해 주세요.'
    }
}

if ($Stop) {
    Say '워프럭을 끄는 중이에요...'
    docker compose -p $Project down
    if ($LASTEXITCODE -ne 0) { Fail '끄지 못했어요. Docker Desktop의 Containers에서 warpluck을 직접 멈춰 주세요.' }
    Say '껐어요. 저장한 UID 기록은 그대로 남아 있어요.' 'Green'
    Finish 0
}

# 2. 최신 버전 받기. 임시 폴더는 설치 폴더 안에 둔다: 다른 드라이브의 TEMP에서는 폴더를 옮길 수 없다
New-Item -ItemType Directory -Path $Root -Force | Out-Null
# 지난번에 중간에 멈춘 실행이 남긴 다운로드 폴더를 치운다
Get-ChildItem -Path $Root -Directory -Filter 'download-*' -ErrorAction SilentlyContinue | Remove-Item -Recurse -Force -ErrorAction SilentlyContinue
$haveApp = Test-Path (Join-Path $App 'docker-compose.yml')
Say '최신 버전을 받는 중이에요...'
$temp = Join-Path $Root ('download-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $temp -Force | Out-Null
$zip = Join-Path $temp 'main.zip'
$source = $null
try {
    Invoke-WebRequest -UseBasicParsing -Uri $ZipUrl -OutFile $zip -ErrorAction Stop
} catch {
    # 실패한 응답이 파일로 남았으면 지운다 (받은 파일로 착각하지 않게)
    Remove-Item -Path $zip -Force -ErrorAction SilentlyContinue
    if (-not $haveApp) {
        Remove-Item -Path $temp -Recurse -Force -ErrorAction SilentlyContinue
        Fail "최신 버전을 받지 못했어요. 인터넷 연결을 확인해 주세요. ($($_.Exception.Message))"
    }
    # 이미 받아 둔 버전이 있으면 인터넷이 안 돼도 그걸로 켠다
    Say "최신 버전을 받지 못해서 지난번 버전으로 켤게요. ($($_.Exception.Message))" 'Yellow'
}
if (Test-Path $zip) {
    # Windows 10 이상에 있는 tar가 Expand-Archive보다 훨씬 빠르다
    $tar = Get-Command tar -ErrorAction SilentlyContinue
    if ($tar) {
        tar -xf $zip -C $temp 2>$null
    }
    if (-not $tar -or $LASTEXITCODE -ne 0) {
        try {
            Expand-Archive -Path $zip -DestinationPath $temp -Force -ErrorAction Stop
        } catch {
            Fail "받은 파일을 풀지 못했어요. ($($_.Exception.Message))"
        }
    }
    $source = Get-ChildItem -Path $temp -Directory | Where-Object { Test-Path (Join-Path $_.FullName 'docker-compose.yml') } | Select-Object -First 1
    if (-not $source) {
        Fail '받은 파일에서 워프럭을 찾지 못했어요.'
    }
}

# 3. 코드 바꾸기. 설정(.env)은 처음 한 번 만들고 계속 쓴다 (비밀번호가 바뀌면 저장한 기록 DB에 못 들어간다)
$envFile = Join-Path $Root '.env'
if (-not (Test-Path $envFile)) {
    Set-Content -Path $envFile -Value 'POSTGRES_PASSWORD=warpluck-local-1234' -Encoding Ascii
}
if ($source) {
    if (Test-Path $App) {
        Remove-Item -Path $App -Recurse -Force -ErrorAction SilentlyContinue
        if (Test-Path $App) {
            # 반쯤 지운 폴더 위에 새 버전을 얹으면 섞인 코드로 만들어진다
            Fail "이전 버전 폴더를 다 지우지 못했어요. 그 폴더를 연 탐색기·편집기를 닫고 다시 실행해 주세요. ($App)"
        }
    }
    try {
        Move-Item -Path $source.FullName -Destination $App -ErrorAction Stop
    } catch {
        Fail "새 버전을 설치 폴더로 옮기지 못했어요. ($($_.Exception.Message))"
    }
}
Copy-Item -Path $envFile -Destination (Join-Path $App '.env') -Force
Remove-Item -Path $temp -Recurse -Force -ErrorAction SilentlyContinue

# 4. 예전에 다른 폴더에서 직접 실행한 워프럭이 8000번을 쓰고 있으면 끈다.
#    다른 프로그램은 건드리지 않는다: 8000번이 실제로 워프럭 화면(기록 URL 스크립트)을 주는지 확인한다.
#    (--format의 라벨 이름은 Go 템플릿의 `역따옴표` 문자열로 쓴다. 큰따옴표는 PowerShell 5.1이 docker에 넘길 때 지운다)
$busy = docker ps --filter 'publish=8000' --format '{{.ID}}|{{.Label `com.docker.compose.project`}}|{{.Label `com.docker.compose.service`}}|{{.Names}}'
# (PowerShell 변수 이름은 대소문자를 가리지 않으므로 $Project와 겹치지 않는 이름을 쓴다)
foreach ($line in @($busy | Where-Object { $_ })) {
    $null, $otherProject, $otherService, $otherName = $line -split '\|'
    if ($otherProject -eq $Project) { continue }
    $isWarpLuck = $false
    if ($otherService -eq 'frontend' -and $otherProject) {
        try {
            $page = Invoke-WebRequest -UseBasicParsing -Uri "$Site/get-gacha-url.ps1" -TimeoutSec 5 -ErrorAction Stop
            $isWarpLuck = $page.RawContent -match 'getGachaLog'
        } catch {
            $isWarpLuck = $false
        }
    }
    if (-not $isWarpLuck) {
        Fail "8000번 주소를 다른 프로그램($otherName)이 쓰고 있어요. 그 프로그램을 끄고 다시 실행해 주세요."
    }
    Say "예전에 실행한 워프럭($otherProject)을 끄는 중이에요..." 'Yellow'
    $old = docker ps -q --filter "label=com.docker.compose.project=$otherProject"
    if ($old) { docker stop $old | Out-Null }
}

# 5. 새로 만들어 실행 (처음에는 5~10분, 다음부터는 바뀐 부분만 다시 만든다)
Say '새 버전을 만들어 실행하는 중이에요... (처음에는 5~10분 걸려요)'
try {
    Push-Location -Path $App -ErrorAction Stop
} catch {
    Fail "설치 폴더를 열지 못했어요. ($App)"
}
docker compose -p $Project up --build -d
$code = $LASTEXITCODE
Pop-Location
if ($code -ne 0) {
    Fail '실행하지 못했어요. 위에 나온 빨간 글자를 캡처해서 보내 주세요.'
}

# 6. 바탕화면 바로가기 (다음부터는 이걸 더블클릭)
$installed = Join-Path $Root 'warpluck.ps1'
$latest = Join-Path $App 'tools/windows/warpluck.ps1'
if (Test-Path $latest) {
    Copy-Item -Path $latest -Destination $installed -Force
}
if ($OnWindows -and -not $NoShortcut -and (Test-Path $installed)) {
    try {
        $desktop = [Environment]::GetFolderPath('Desktop')
        $powershell = Join-Path $env:SystemRoot 'System32\WindowsPowerShell\v1.0\powershell.exe'
        $shell = New-Object -ComObject WScript.Shell
        foreach ($item in @(
                @{ Name = '워프럭'; Args = ''; Description = '워프럭을 최신 버전으로 받아서 실행해요' },
                @{ Name = '워프럭 끄기'; Args = ' -Stop'; Description = '켜져 있는 워프럭을 꺼요' })) {
            $link = $shell.CreateShortcut((Join-Path $desktop ($item.Name + '.lnk')))
            $link.TargetPath = $powershell
            $link.Arguments = "-NoProfile -ExecutionPolicy Bypass -File `"$installed`"$($item.Args)"
            $link.WorkingDirectory = $Root
            $link.Description = $item.Description
            $link.IconLocation = "$env:SystemRoot\System32\shell32.dll,43"
            $link.Save()
        }
    } catch {
        Say "바탕화면 바로가기는 만들지 못했어요. ($($_.Exception.Message))" 'Yellow'
    }
}

# 7. 서버가 뜨면 브라우저 열기
Say '서버가 켜지기를 기다리는 중이에요...'
$ready = $false
for ($i = 0; $i -lt 90 -and -not $ready; $i++) {
    try {
        $response = Invoke-WebRequest -UseBasicParsing -Uri "$Site/api/games" -TimeoutSec 3 -ErrorAction Stop
        $ready = $response.StatusCode -eq 200
    } catch {
        Start-Sleep -Seconds 2
    }
}
if (-not $ready) {
    # 저장 기록 DB는 처음 만들 때의 비밀번호를 계속 쓴다. 다른 방법(직접 docker compose)으로 다른 비밀번호를 쓴 적이 있으면 여기서 막힌다
    $logs = docker compose -p $Project logs --tail 80 backend 2>&1 | Out-String
    if ($logs -match 'password authentication failed') {
        Fail "저장 기록 DB의 비밀번호가 달라요. 예전에 직접 실행할 때 정한 POSTGRES_PASSWORD로 $envFile 의 값을 바꾼 뒤 다시 실행해 주세요."
    }
    Fail "서버가 아직 안 켜졌어요. 1~2분 뒤 브라우저에서 $Site 를 직접 열어 보세요."
}
if ($OnWindows) {
    Start-Process $Site
}
Write-Host ''
Say "준비됐어요! $Site 가 열렸어요." 'Green'
if ($OnWindows -and -not $NoShortcut) {
    Say '다음부터는 바탕화면의 "워프럭"을 더블클릭하면 최신 버전으로 실행돼요. 끌 때는 "워프럭 끄기"를 쓰세요.' 'Green'
}
Finish 0
