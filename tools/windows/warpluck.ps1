# 워프럭을 GitHub의 최신 버전(main)으로 받아서 내 PC의 Docker로 실행하고 브라우저를 연다.
# 처음 한 번 실행하면 바탕화면에 "워프럭"(최신 버전으로 실행)과 "워프럭 끄기" 바로가기를 만든다.
#
#   처음:  PowerShell에 README의 한 줄 명령을 붙여넣기
#   다음부터: 바탕화면의 "워프럭" 더블클릭
#
# 저장소가 비공개라서 GitHub 토큰(classic, repo 권한)으로 받는다. 처음 넣은 토큰은 이 Windows 계정으로만
# 풀 수 있게 암호화(DPAPI)해서 저장해 두고, 만료되거나 맞지 않으면 다시 물어본다.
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
# 비공개 저장소의 압축 파일은 GitHub API로만 받을 수 있다 (공개 저장소면 토큰 없이도 받을 수 있다)
$ZipUrl = if ($env:WARPLUCK_ZIP_URL) { $env:WARPLUCK_ZIP_URL } else { 'https://api.github.com/repos/mb8019/devops/zipball/main' }
# main의 최신 커밋을 알려 준다 (지난번에 설치한 버전과 같으면 받지 않는다)
$BranchUrl = if ($env:WARPLUCK_BRANCH_URL) { $env:WARPLUCK_BRANCH_URL } else { 'https://api.github.com/repos/mb8019/devops/branches/main' }
# 초대받은 친구 계정에서도 되도록 classic 토큰을 쓴다 (fine-grained 토큰은 남의 개인 저장소에 못 쓴다)
$TokenPage = 'https://github.com/settings/tokens/new?scopes=repo&description=WarpLuck'
$Site = 'http://localhost:8000'
$Root = if ($env:WARPLUCK_HOME) { $env:WARPLUCK_HOME } elseif ($env:LOCALAPPDATA) { Join-Path $env:LOCALAPPDATA 'WarpLuck' } else { Join-Path $HOME '.warpluck' }
$App = Join-Path $Root 'app'
$TokenFile = Join-Path $Root 'github-token'
# 설치해서 만들기까지 끝난 버전(main 커밋)
$VersionFile = Join-Path $Root 'version.txt'
$OnWindows = $env:OS -eq 'Windows_NT'
$CanAsk = -not $env:WARPLUCK_NO_PROMPT
# 한 줄 명령이 넘겨준 토큰. docker 같은 하위 프로그램에는 넘기지 않는다
$GivenToken = $env:WARPLUCK_TOKEN
Remove-Item -Path Env:WARPLUCK_TOKEN -ErrorAction SilentlyContinue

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

# SecureString → 글자. Windows PowerShell 5.1과 PowerShell 7에서 똑같이 된다
function Plain([Security.SecureString]$Secure) {
    return [Net.NetworkCredential]::new('', $Secure).Password
}

function SavedToken {
    if (-not (Test-Path $TokenFile)) { return $null }
    try {
        $secure = Get-Content -Path $TokenFile -TotalCount 1 -ErrorAction Stop | ConvertTo-SecureString -ErrorAction Stop
        return Plain $secure
    } catch {
        # 다른 Windows 계정에서 저장했거나 파일이 깨졌다: 다시 물어본다
        return $null
    }
}

function SaveToken([string]$Token) {
    try {
        ConvertTo-SecureString -String $Token -AsPlainText -Force | ConvertFrom-SecureString | Set-Content -Path $TokenFile -Encoding Ascii -ErrorAction Stop
    } catch {
        Say "토큰을 저장하지 못해서 다음에 다시 물어볼게요. ($($_.Exception.Message))" 'Yellow'
    }
}

# 토큰 만드는 페이지를 열고 붙여넣은 토큰을 받는다. 화면에는 *로만 보인다. 그냥 엔터면 빈 값
function AskToken([string]$Why) {
    Write-Host ''
    Say $Why 'Yellow'
    Say '  1. 열린 GitHub 페이지 맨 아래의 초록색 "Generate token"을 누르세요.'
    Say '     (Expiration에서 기간을 길게 고르면 덜 물어봐요. 페이지가 안 열렸으면 아래 주소를 브라우저에 넣으세요)'
    Say "     $TokenPage"
    Say '  2. ghp_로 시작하는 토큰을 복사해서 여기에 붙여넣고(마우스 오른쪽 클릭) 엔터를 누르세요.'
    Say '     토큰은 이 PC에만 암호화해서 저장해요. 그냥 엔터를 누르면 건너뛰어요.'
    if ($OnWindows -and -not $script:tokenPageOpened) {
        Start-Process $TokenPage
        $script:tokenPageOpened = $true
    }
    $secure = Read-Host 'GitHub 토큰' -AsSecureString
    if (-not $secure) { return '' }
    return (Plain $secure).Trim()
}

# main의 최신 커밋. 못 알아내면 $null (그러면 비교하지 않고 새로 받는다)
function LatestVersion([string]$Token) {
    $headers = @{}
    if ($Token) { $headers['Authorization'] = "token $Token" }
    try {
        $branch = Invoke-RestMethod -UseBasicParsing -Uri $BranchUrl -Headers $headers -TimeoutSec 15 -ErrorAction Stop
        $sha = [string]$branch.commit.sha
        if ($sha -match '^[0-9a-f]{40}$') { return $sha }
    } catch {
        # 토큰이 없거나 틀렸으면 아래에서 받으면서 다시 물어본다
    }
    return $null
}

# 받으면 0, 못 받으면 HTTP 상태 코드 (응답조차 없으면 -1). 실패 이유는 $script:downloadError에 남긴다
function TryDownload([string]$Token) {
    $headers = @{}
    if ($Token) { $headers['Authorization'] = "token $Token" }
    try {
        Invoke-WebRequest -UseBasicParsing -Uri $ZipUrl -Headers $headers -OutFile $zip -ErrorAction Stop
        return 0
    } catch {
        # 실패한 응답이 파일로 남았으면 지운다 (받은 파일로 착각하지 않게)
        Remove-Item -Path $zip -Force -ErrorAction SilentlyContinue
        $script:downloadError = $_.Exception.Message
        if ($_.Exception.Response) { return [int]$_.Exception.Response.StatusCode }
        return -1
    }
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
$temp = Join-Path $Root ('download-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $temp -Force | Out-Null
$zip = Join-Path $temp 'main.zip'
$source = $null
# 토큰은 한 줄 명령이 넘겨준 것 → 지난번에 저장한 것 순서로 쓰고, 없으면 토큰 없이 받아 본다
$token = $GivenToken
$newToken = [bool]$token
if (-not $token) { $token = SavedToken }
# 지난번에 설치한 버전이 main의 최신 커밋과 같으면 받기·압축 풀기·다시 만들기를 건너뛰고 바로 켠다
$latest = LatestVersion $token
$current = if (Test-Path $VersionFile) { Get-Content -Path $VersionFile -TotalCount 1 -ErrorAction SilentlyContinue } else { $null }
$upToDate = $haveApp -and $latest -and $latest -eq $current
if ($upToDate) {
    Say '이미 최신 버전이에요.' 'Green'
    if ($newToken) { SaveToken $token }
    $status = 0
} else {
    Say '최신 버전을 받는 중이에요...'
    $status = TryDownload $token
}
# 401·403·404: 토큰이 없거나, 만료됐거나, 저장소에 초대받지 않은 계정이다
for ($tries = 0; $status -in 401, 403, 404 -and $CanAsk -and $tries -lt 3; $tries++) {
    $why = if ($token) {
        'GitHub 토큰이 맞지 않아요. 만료됐거나, 저장소 초대를 받지(수락하지) 않은 계정일 수 있어요. 새 토큰을 넣어 주세요.'
    } else {
        '워프럭 저장소는 비공개라서 처음 한 번 GitHub 토큰이 필요해요.'
    }
    $token = AskToken $why
    if (-not $token) { break }
    $newToken = $true
    $status = TryDownload $token
}
if (-not $upToDate -and $status -eq 0) {
    if ($newToken) { SaveToken $token }
    # 저장해 둔 토큰이 틀려서 버전을 못 알아냈으면 새 토큰으로 다시 알아낸다
    if (-not $latest) { $latest = LatestVersion $token }
}
if ($status -ne 0) {
    $reason = if ($status -in 401, 403, 404) { 'GitHub 토큰이 없거나 맞지 않아요. 다시 실행해서 토큰을 넣어 주세요' } else { "인터넷 연결을 확인해 주세요. $script:downloadError" }
    if (-not $haveApp) {
        Remove-Item -Path $temp -Recurse -Force -ErrorAction SilentlyContinue
        Fail "최신 버전을 받지 못했어요. ($reason)"
    }
    # 이미 받아 둔 버전이 있으면 인터넷이 안 돼도 그걸로 켠다
    Say "최신 버전을 받지 못해서 지난번 버전으로 켤게요. ($reason)" 'Yellow'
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

# 5. 새로 만들어 실행 (처음에는 5~10분, 다음부터는 바뀐 부분만 다시 만든다). 최신 버전 그대로면 만들지 않고 켜기만 한다
try {
    Push-Location -Path $App -ErrorAction Stop
} catch {
    Fail "설치 폴더를 열지 못했어요. ($App)"
}
if ($upToDate) {
    Say '워프럭을 켜는 중이에요...'
    docker compose -p $Project up -d
} else {
    Say '새 버전을 만들어 실행하는 중이에요... (처음에는 5~10분 걸려요)'
    docker compose -p $Project up --build -d
}
$code = $LASTEXITCODE
Pop-Location
if ($code -ne 0) {
    Fail '실행하지 못했어요. 위에 나온 빨간 글자를 캡처해서 보내 주세요.'
}
# 새로 받은 버전을 만들기까지 끝냈을 때만 적는다 (만들다 실패하면 다음에 다시 만든다)
if ($source -and $latest) {
    Set-Content -Path $VersionFile -Value $latest -Encoding Ascii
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
