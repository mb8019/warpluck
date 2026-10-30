#!/usr/bin/env bash
# 서버 자동 업데이트: main에 새 커밋이 있으면 받아서 다시 빌드·실행한다. cron으로 5분마다 돌린다 (docs/STACK_AND_DEPLOY.md 8번).
#
# - 바뀐 게 없으면 아무것도 출력하지 않고 끝난다 (로그가 쌓이지 않는다)
# - 빌드가 실패하면 지금 돌고 있는 버전이 그대로 남고, 같은 커밋은 3번까지만 다시 시도한다
# - 새 버전이 3분 안에 정상으로 뜨지 않으면 직전 버전 이미지로 되돌리고, 그 커밋은 다시 시도하지 않는다
# - 저장소 파일을 서버에서 직접 고쳐 두었으면 덮어쓰지 않고 멈춘다 (.env, docker-compose.override.yml은 괜찮다)
# - 마지막으로 성공한 커밋은 ~/.local/state/warpluck/deployed 에 남긴다. 지우면 다음 실행 때 다시 빌드한다
#
# 스크립트 자신도 git으로 바뀔 수 있어서, 전체를 main 함수로 읽어 들인 뒤 실행한다

main() {
    set -uo pipefail
    export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:${PATH:-}

    local repo state target deployed
    repo=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd) || exit 1
    state=${WARPLUCK_STATE_DIR:-${XDG_STATE_HOME:-$HOME/.local/state}/warpluck}
    mkdir -p "$state" || exit 1
    cd "$repo" || exit 1

    # 앞선 실행(긴 빌드)이 아직 돌고 있으면 이번 차례는 건너뛴다
    exec 9>"$state/lock"
    flock -n 9 || exit 0

    if ! git fetch -q origin main 2>"$state/fetch.err"; then
        warn "main을 받지 못했어요: $(tr '\n' ' ' < "$state/fetch.err")"
        return 1
    fi
    target=$(git rev-parse origin/main)
    deployed=$(cat "$state/deployed" 2>/dev/null || true)
    if [ "$target" = "$deployed" ]; then
        rm -f "$state/warned"
        return 0
    fi

    local failed_sha="" failed_count=0
    if [ -f "$state/failed" ]; then
        read -r failed_sha failed_count < "$state/failed" || true
    fi
    if [ "$failed_sha" = "$target" ] && [ "${failed_count:-0}" -ge 3 ]; then
        return 0
    fi

    if [ -n "$(git status --porcelain --untracked-files=no)" ]; then
        warn "저장소 파일이 서버에서 바뀌어 있어서 업데이트를 멈췄어요. git status로 확인한 뒤 git stash 또는 git checkout -- <파일>로 되돌려 주세요"
        return 1
    fi

    local before
    before=$(git rev-parse HEAD)
    if [ "$before" != "$target" ]; then
        if ! git merge -q --ff-only "$target" 2>/dev/null; then
            warn "main을 그대로 이어받을 수 없어요(서버에 따로 만든 커밋이 있어요). git log로 확인해 주세요"
            return 1
        fi
        log "업데이트 시작: $(git log -1 --format='%h %s' "$before") → $(git log -1 --format='%h %s' "$target")"
        if ! git diff --quiet "$before" "$target" -- .env.example deploy/docker-compose.override.example.yml; then
            log "설정 예시(.env.example 또는 deploy/docker-compose.override.example.yml)가 바뀌었어요. 서버의 .env, docker-compose.override.yml에 더할 값이 있는지 확인해 주세요"
        fi
        # 이 스크립트도 바뀌었으면 새 스크립트로 이어서 한다 (지금 도는 것은 받기 전 내용이라, 고친 검사·되돌리기를 쓰지 못한다).
        # 잠금은 새 스크립트가 다시 잡는다
        if ! git diff --quiet "$before" "$target" -- deploy/auto-update.sh; then
            log "자동 업데이트 스크립트가 바뀌어서 새 스크립트로 이어서 해요"
            exec 9>&-
            exec "$repo/deploy/auto-update.sh"
        fi
    else
        log "빌드 시작: $(git log -1 --format='%h %s' "$target")"
    fi

    keep_current
    if ! docker compose up -d --build --quiet-pull > "$state/build.log" 2>&1; then
        local count=1
        [ "$failed_sha" = "$target" ] && count=$((failed_count + 1))
        fail "$target" "$count" "빌드나 실행에 실패했어요. 지금 돌던 버전은 그대로예요. 자세한 내용: $state/build.log (이 커밋 $count/3번째 실패$([ "$count" -ge 3 ] && echo ', 다음 커밋이 올 때까지 다시 시도하지 않아요'))"
        return 1
    fi
    if ! healthy; then
        # 다시 빌드해도 같은 결과라서 재시도하지 않는다
        if rollback; then
            fail "$target" 3 "새 버전이 3분 안에 정상으로 뜨지 않아서 직전 버전으로 되돌렸어요. 이 커밋은 다시 시도하지 않아요. 원인은 docker compose logs backend 로 확인해 주세요"
        else
            fail "$target" 3 "새 버전이 3분 안에 정상으로 뜨지 않았고, 직전 버전으로 되돌리지도 못했어요. 이 커밋은 다시 시도하지 않아요. docker compose logs backend 로 바로 확인해 주세요"
        fi
        return 1
    fi

    echo "$target" > "$state/deployed"
    rm -f "$state/failed" "$state/warned"
    # 빌드할 때마다 남는 이름 없는 옛 이미지를 지워 디스크가 차지 않게 한다 (이 프로젝트 것만)
    docker image prune -f --filter "label=com.docker.compose.project=warpluck" > /dev/null 2>&1 || true
    log "업데이트 완료: $(git log -1 --format='%h %s' "$target")"
}

log() {
    printf '%s %s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$*"
}

# 고칠 때까지 5분마다 같은 문제가 나므로, 같은 경고는 한 번만 남긴다
warn() {
    [ "$(cat "$state/warned" 2>/dev/null)" = "$*" ] && return
    printf '%s' "$*" > "$state/warned"
    log "$*"
}

# 실패 횟수를 커밋별로 남긴다 (3이면 그 커밋은 다시 시도하지 않는다). 새 커밋이 오면 처음부터 다시 센다
fail() {
    echo "$1 $2" > "$state/failed"
    log "$3"
}

# 백엔드 health와 nginx 첫 화면이 모두 응답하면 정상.
# localhost가 아니라 127.0.0.1로 묻는다: IPv6를 켠 Docker에서는 컨테이너 안 localhost가 ::1로 풀리는데,
# nginx는 IPv4(listen 80)만 듣고 busybox wget은 다른 주소로 다시 시도하지 않아서 늘 실패한다
probe() {
    docker compose exec -T backend curl -sf http://127.0.0.1:8080/actuator/health > /dev/null 2>&1 \
        && docker compose exec -T frontend wget -qO /dev/null http://127.0.0.1/ > /dev/null 2>&1
}

# 3분 동안 5초마다 확인한다
healthy() {
    local _
    for _ in $(seq 1 36); do
        probe && return 0
        sleep 5
    done
    return 1
}

# 지금 정상으로 돌고 있는 이미지에 :rollback 이름을 붙여 둔다 (compose가 만드는 이미지 이름은 warpluck-<서비스>)
keep_current() {
    local service id
    probe || return 0
    for service in backend frontend; do
        id=$(docker compose ps -q "$service" 2>/dev/null | head -n 1)
        [ -n "$id" ] && docker tag "$(docker inspect --format '{{.Image}}' "$id")" "warpluck-$service:rollback" > /dev/null 2>&1
    done
    return 0
}

# :rollback 이미지로 컨테이너를 다시 만든다. git은 그대로 두고 다음 커밋을 기다린다
rollback() {
    local service restored=0
    for service in backend frontend; do
        if docker image inspect "warpluck-$service:rollback" > /dev/null 2>&1; then
            docker tag "warpluck-$service:rollback" "warpluck-$service:latest" && restored=1
        fi
    done
    [ "$restored" = 1 ] && docker compose up -d --no-build > "$state/rollback.log" 2>&1 && healthy
}

main "$@"; exit
