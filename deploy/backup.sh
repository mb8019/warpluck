#!/usr/bin/env bash
# 매일 DB 백업: cron으로 하루 한 번 돌린다 (docs/STACK_AND_DEPLOY.md 9번).
#
# - ~/warpluck-backups/warpluck-YYYY-MM-DD.sql.gz 를 만든다 (같은 날 다시 돌리면 그날 것을 바꾼다)
# - 최근 14개만 남기고 오래된 것은 지운다 (WARPLUCK_BACKUP_KEEP, 폴더는 WARPLUCK_BACKUP_DIR로 바꾼다)
# - 덤프가 끝까지 만들어졌는지 확인한 뒤에만 바꿔 넣는다. 실패하면 예전 백업은 그대로 두고 로그에 남긴다
# - 저장한 UID 기록이 들어 있어서 이 계정만 읽을 수 있게 만든다
# - 되돌리기는 9번의 복구 명령 그대로다 (--clean --if-exists라서 있던 표를 지우고 백업 내용으로 바꾼다)

set -uo pipefail
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin:${PATH:-}
umask 077

log() {
    printf '%s %s\n' "$(date '+%Y-%m-%d %H:%M:%S')" "$*"
}

repo=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd) || exit 1
dir=${WARPLUCK_BACKUP_DIR:-$HOME/warpluck-backups}
keep=${WARPLUCK_BACKUP_KEEP:-14}
[[ "$keep" =~ ^[1-9][0-9]*$ ]] || keep=14
mkdir -p "$dir" || exit 1
cd "$repo" || exit 1

file="$dir/warpluck-$(date +%F).sql.gz"
part="$file.part"
if ! docker compose exec -T db pg_dump --clean --if-exists -U warpluck warpluck | gzip > "$part"; then
    rm -f "$part"
    log "백업 실패: DB에서 받지 못했어요. docker compose ps 로 db가 떠 있는지 확인해 주세요"
    exit 1
fi
# pg_dump는 마지막에 "PostgreSQL database dump complete"를 쓴다 (뒤에 한두 줄이 더 붙기도 한다)
if ! gunzip -c "$part" | tail -n 5 | grep -q "PostgreSQL database dump complete"; then
    rm -f "$part"
    log "백업 실패: 백업 파일이 끝까지 만들어지지 않았어요"
    exit 1
fi
mv -f "$part" "$file"

# 이름에 날짜가 있어서 이름순이 날짜순이다: 최근 keep개만 남긴다
ls -1 "$dir"/warpluck-*.sql.gz 2>/dev/null | sort | head -n -"$keep" | xargs -r rm -f --
log "백업 완료: $file ($(du -h "$file" | cut -f1)), 보관 $(ls -1 "$dir"/warpluck-*.sql.gz | wc -l)개"
