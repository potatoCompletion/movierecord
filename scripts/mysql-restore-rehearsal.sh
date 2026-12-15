#!/usr/bin/env bash
# 백업 파일 복구 리허설. 운영 컨테이너·볼륨은 건드리지 않고, 일회용 mysql 컨테이너에 백업을 복원해 결과를 출력한다.
#   bash scripts/mysql-restore-rehearsal.sh <백업 파일(movierecord-….sql.gz)>
# 절차와 결과를 운영 값과 비교하는 방법은 docs/backup.md 의 "복구 리허설" 에 있다.
#
# - 임시 컨테이너는 네트워크 없이(--network none) 띄우므로 바깥에서 접속할 수 없다. 그래서 root 비밀번호 없이 띄운다
#   (MYSQL_ALLOW_EMPTY_PASSWORD). 운영 인증정보는 읽지도 쓰지도 않는다.
# - 운영과 같은 문자셋 옵션을 주고, 운영 서버에서 돌려도 메모리를 덜 쓰도록 버퍼 풀을 줄인다.
# - 끝나면(실패·중단 포함) 임시 컨테이너와 그 익명 볼륨을 지운다. 같은 이름의 컨테이너가 이미 있으면 건드리지 않고 멈춘다.
# - 출력: 테이블별 정확한 행 수(COUNT(*)), Flyway 의 마지막 성공 마이그레이션. 테이블이 하나도 없으면 실패로 끝난다.
#
# 환경변수(선택):
#   MYSQL_IMAGE          복원에 쓸 이미지(기본 mysql:8.4, docker-compose.yml 과 같게)
#   REHEARSAL_CONTAINER  임시 컨테이너 이름(기본 movierecord-restore-rehearsal)
#   REHEARSAL_MEMORY     임시 컨테이너 메모리 한도(기본 512m)
set -euo pipefail

RESTORE_DB="restore_check"
READY_ATTEMPTS=90       # 임시 컨테이너가 TCP 접속을 받을 때까지 기다리는 횟수
READY_INTERVAL=2        # 초

log() { printf '%s %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*"; }
die() { log "ERROR: $*" >&2; exit 1; }

backup_file="${1:-}"
image="${MYSQL_IMAGE:-mysql:8.4}"
name="${REHEARSAL_CONTAINER:-movierecord-restore-rehearsal}"
memory="${REHEARSAL_MEMORY:-512m}"

started=false
cleanup() {
    if [[ "$started" == true ]]; then
        docker rm -fv "$name" > /dev/null 2>&1 || true
        log "removed rehearsal container $name"
    fi
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

[[ -n "$backup_file" ]] || die "usage: mysql-restore-rehearsal.sh <backup-file.sql.gz>"
[[ -f "$backup_file" && -r "$backup_file" ]] || die "backup file not readable: $backup_file"
command -v docker > /dev/null || die "required command not found: docker"
gzip -t -- "$backup_file" || die "backup file is not a valid gzip file: $backup_file"

if docker container inspect "$name" > /dev/null 2>&1; then
    die "container $name already exists; remove it or set REHEARSAL_CONTAINER"
fi

# 임시 컨테이너 안에서 mysql 클라이언트를 실행한다. 덤프를 흘려 넣을 때만 stdin 을 붙인다(-i).
rehearsal_mysql() {
    docker exec "$name" mysql -h 127.0.0.1 -uroot --default-character-set=utf8mb4 "$@"
}

log "starting rehearsal container $name ($image)"
started=true
docker run -d --name "$name" --network none --memory "$memory" \
    -e MYSQL_ALLOW_EMPTY_PASSWORD=yes -e MYSQL_DATABASE="$RESTORE_DB" \
    "$image" \
    --character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci \
    --innodb-buffer-pool-size=64M --performance-schema=OFF > /dev/null

# 이미지 초기화 단계의 임시 서버는 네트워크를 끄고(--skip-networking) 뜨므로, 127.0.0.1 로 응답하면 실제 서버가 뜬 것이다.
ready=false
for (( attempt = 1; attempt <= READY_ATTEMPTS; attempt++ )); do
    if [[ "$(docker inspect -f '{{.State.Running}}' "$name" 2> /dev/null)" != "true" ]]; then
        docker logs --tail 50 "$name" >&2 || true
        die "rehearsal container exited during startup"
    fi
    if docker exec "$name" mysqladmin ping -h 127.0.0.1 -uroot --silent > /dev/null 2>&1; then
        ready=true
        break
    fi
    sleep "$READY_INTERVAL"
done
[[ "$ready" == true ]] || die "rehearsal container not ready in $((READY_ATTEMPTS * READY_INTERVAL))s"

log "restoring $backup_file into $RESTORE_DB"
restore_started=$SECONDS
gzip -dc -- "$backup_file" \
    | docker exec -i "$name" mysql -h 127.0.0.1 -uroot --default-character-set=utf8mb4 "$RESTORE_DB" \
    || die "restore failed"
log "restore finished in $((SECONDS - restore_started))s"

mapfile -t tables < <(rehearsal_mysql -N -B -e \
    "SELECT table_name FROM information_schema.tables
     WHERE table_schema = '$RESTORE_DB' AND table_type = 'BASE TABLE' ORDER BY table_name")
(( ${#tables[@]} > 0 )) || die "restore produced no tables"

echo "--- row counts (table<TAB>rows) ---"
for table in "${tables[@]}"; do
    count="$(rehearsal_mysql -N -B "$RESTORE_DB" -e "SELECT COUNT(*) FROM \`${table//\`/\`\`}\`")"
    printf '%s\t%s\n' "$table" "$count"
done

echo "--- last successful flyway migration (version<TAB>description) ---"
if printf '%s\n' "${tables[@]}" | grep -qx 'flyway_schema_history'; then
    rehearsal_mysql -N -B "$RESTORE_DB" -e \
        "SELECT version, description FROM flyway_schema_history
         WHERE success = 1 AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1"
else
    echo "(no flyway_schema_history table)"
fi

log "rehearsal OK: ${#tables[@]} table(s) restored from $backup_file"
