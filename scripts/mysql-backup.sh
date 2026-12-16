#!/usr/bin/env bash
# 운영 MySQL 백업. 운영 서버(호스트)에서 cron 으로 실행한다. 설치·확인·복구 절차는 docs/backup.md 에 있다.
#   bash scripts/mysql-backup.sh <백업 디렉터리(절대 경로)>
#
# 1) 실행 중인 mysql 컨테이너 안에서 mysqldump --single-transaction 으로 앱 DB 한 개를 덤프한다.
#    InnoDB 테이블은 한 스냅샷으로 일관되게 읽히고, 덤프하는 동안 앱의 읽기·쓰기를 막지 않는다.
#    계정·권한(mysql 시스템 DB)은 덤프하지 않는다. 새 볼륨에서는 이미지 초기화가 .env 값으로 계정을 다시 만든다.
# 2) gzip 으로 압축해 숨김 임시 파일(.….partial)에 쓰고, 압축 무결성과 덤프 끝 표시("-- Dump completed")를 확인한 뒤에만
#    최종 이름(movierecord-<UTC 시각>.sql.gz)으로 옮긴다. 도중에 실패하면 임시 파일을 지우고 0 이 아닌 코드로 끝난다.
# 3) BACKUP_S3_BUCKET 이 있으면 그 파일을 aws cli 로 S3 에 복사한다. aws cli 가 없거나 복사가 실패하면 로컬 백업은
#    그대로 두고 오류를 남긴 뒤 0 이 아닌 코드로 끝난다. S3 쪽 보관 기간은 버킷 수명주기 규칙이 맡는다(이 스크립트는
#    S3 객체를 지우지 않는다). 비어 있으면 S3 단계를 건너뛴다.
# 4) 로컬 백업이 성공했을 때만 이 스크립트가 만든 이름 형식의 파일 중 최근 BACKUP_KEEP 개를 남기고 오래된 것을 지운다.
#    이름 형식이 다른 파일(수동 백업 등)은 건드리지 않는다.
#
# 인증정보는 이 스크립트와 명령줄에 없다. 컨테이너에 .env 로 이미 주입된 MYSQL_ROOT_PASSWORD·MYSQL_DATABASE 를
# 컨테이너 안의 sh 가 읽어 MYSQL_PWD 환경변수로 mysqldump 에 넘긴다(아래 sh -c 인자는 작은따옴표라 호스트에서 펼쳐지지 않는다).
# 그래서 호스트·컨테이너의 ps 에 비밀번호가 보이지 않는다.
#
# 백업에는 회원 데이터가 들어 있으므로 umask 077 로 만든다: 파일 600, 새로 만드는 디렉터리 700.
#
# 환경변수(선택):
#   MYSQL_CONTAINER  덤프할 컨테이너 이름(기본 movierecord-mysql, docker-compose.yml 의 container_name)
#   BACKUP_KEEP      남길 로컬 백업 개수(기본 14, 1 이상 정수)
#   BACKUP_S3_BUCKET S3 버킷 이름. 비어 있으면 S3 복사를 건너뛴다(로컬만).
#   BACKUP_S3_PREFIX 버킷 안의 키 접두사(기본 mysql/). 객체 키는 <접두사><파일 이름>.
#   AWS_CLI          aws cli 실행 파일(기본 aws). 리전·자격 증명은 aws cli 의 기본 방식(EC2 인스턴스 역할 등)을 따른다.
set -euo pipefail

FILE_PREFIX="movierecord-"
FILE_SUFFIX=".sql.gz"
# 이 형식의 파일만 보관 개수 정리 대상이다. UTC 시각이라 이름순 = 시간순이다.
FILE_GLOB="${FILE_PREFIX}[0-9][0-9][0-9][0-9][0-9][0-9][0-9][0-9]T[0-9][0-9][0-9][0-9][0-9][0-9]Z${FILE_SUFFIX}"
DEFAULT_CONTAINER="movierecord-mysql"
DEFAULT_KEEP=14
DEFAULT_S3_PREFIX="mysql/"

log() { printf '%s %s\n' "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "$*"; }
die() { log "ERROR: $*" >&2; exit 1; }

partial=""
cleanup() {
    if [[ -n "$partial" ]]; then rm -f -- "$partial"; fi
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

backup_dir="${1:-}"
container="${MYSQL_CONTAINER:-$DEFAULT_CONTAINER}"
keep="${BACKUP_KEEP:-$DEFAULT_KEEP}"
s3_bucket="${BACKUP_S3_BUCKET:-}"
s3_prefix="${BACKUP_S3_PREFIX-$DEFAULT_S3_PREFIX}"
aws_cli="${AWS_CLI:-aws}"

[[ -n "$backup_dir" ]] || die "usage: mysql-backup.sh <backup-dir>"
[[ "$backup_dir" == /* ]] || die "backup dir must be an absolute path: $backup_dir"
[[ "$keep" =~ ^[1-9][0-9]*$ ]] || die "BACKUP_KEEP must be a positive integer: $keep"
if [[ -n "$s3_bucket" ]]; then
    # 설정 오류는 덤프 전에 알린다. aws cli 가 없는 것은 로컬 백업을 남기기 위해 덤프 뒤에 확인한다.
    [[ "$s3_bucket" =~ ^[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]$ ]] || die "BACKUP_S3_BUCKET is not a valid bucket name"
    [[ "$s3_prefix" =~ ^[A-Za-z0-9._/-]*$ && "$s3_prefix" != /* ]] \
        || die "BACKUP_S3_PREFIX may only contain A-Z a-z 0-9 . _ / - and must not start with /"
    if [[ -n "$s3_prefix" && "$s3_prefix" != */ ]]; then s3_prefix="$s3_prefix/"; fi
fi
for cmd in docker gzip flock; do
    command -v "$cmd" > /dev/null || die "required command not found: $cmd"
done

umask 077
mkdir -p -- "$backup_dir" || die "cannot create backup dir: $backup_dir"

# 같은 디렉터리로 두 번 겹쳐 돌지 않게 한다(cron 과 수동 실행이 겹칠 때).
exec 9> "$backup_dir/.mysql-backup.lock" || die "cannot open lock file in $backup_dir"
flock -n 9 || die "another backup is running in $backup_dir"

# 락을 잡았으니 남아 있는 임시 파일은 강제 종료(SIGKILL 등)된 이전 실행의 잔여물이다.
find "$backup_dir" -maxdepth 1 -type f -name ".${FILE_PREFIX}*${FILE_SUFFIX}.partial" -delete

running="$(docker container inspect -f '{{.State.Running}}' "$container" 2> /dev/null)" \
    || die "container not found: $container"
[[ "$running" == "true" ]] || die "container is not running: $container"

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
final="$backup_dir/${FILE_PREFIX}${stamp}${FILE_SUFFIX}"
[[ ! -e "$final" ]] || die "backup file already exists: $final"
partial="$backup_dir/.${FILE_PREFIX}${stamp}${FILE_SUFFIX}.partial"

log "dumping database from $container"
# shellcheck disable=SC2016  # $MYSQL_* 는 컨테이너 안의 sh 가 펼친다.
if ! docker exec "$container" sh -c '
        if [ -z "${MYSQL_DATABASE:-}" ] || [ -z "${MYSQL_ROOT_PASSWORD:-}" ]; then
            echo "MYSQL_DATABASE or MYSQL_ROOT_PASSWORD is not set in the container" >&2
            exit 2
        fi
        MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysqldump -h 127.0.0.1 -uroot \
            --single-transaction --quick --routines --triggers --events --hex-blob \
            --no-tablespaces --set-gtid-purged=OFF --default-character-set=utf8mb4 \
            "$MYSQL_DATABASE"
    ' | gzip -c > "$partial"; then
    die "mysqldump failed (see the message above); no backup was written"
fi

gzip -t -- "$partial" || die "compressed dump is corrupt; no backup was written"
# mysqldump 는 정상 종료할 때만 마지막 줄에 "-- Dump completed" 를 쓴다.
if ! gzip -dc -- "$partial" | tail -n 1 | grep -q '^-- Dump completed'; then
    die "dump is incomplete (no completion marker); no backup was written"
fi

chmod 600 -- "$partial"
mv -- "$partial" "$final"
partial=""
log "backup written: $final ($(stat -c %s -- "$final") bytes)"

s3_failed=false
if [[ -z "$s3_bucket" ]]; then
    log "BACKUP_S3_BUCKET is empty; skipping S3 copy"
elif ! command -v "$aws_cli" > /dev/null; then
    log "ERROR: aws cli not found ($aws_cli); S3 copy failed, local backup kept" >&2
    s3_failed=true
else
    s3_uri="s3://$s3_bucket/$s3_prefix$(basename -- "$final")"
    if "$aws_cli" s3 cp --only-show-errors --no-progress "$final" "$s3_uri"; then
        log "copied to $s3_uri"
    else
        log "ERROR: S3 copy to $s3_uri failed; local backup kept" >&2
        s3_failed=true
    fi
fi

shopt -s nullglob
# shellcheck disable=SC2206  # FILE_GLOB 은 펼쳐야 하는 글롭이다(공백 없는 고정 패턴). 이름순 = 시간순.
backups=("$backup_dir"/$FILE_GLOB)
shopt -u nullglob
excess=$(( ${#backups[@]} - keep ))
for (( i = 0; i < excess; i++ )); do
    rm -f -- "${backups[i]}"
    log "removed old backup: ${backups[i]}"
done
log "$(( ${#backups[@]} - (excess > 0 ? excess : 0) )) local backup(s) kept in $backup_dir (BACKUP_KEEP=$keep)"

[[ "$s3_failed" == false ]] || die "backup finished with S3 copy failure"
log "done"
