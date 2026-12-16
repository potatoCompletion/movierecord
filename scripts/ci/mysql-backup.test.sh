#!/usr/bin/env bash
# scripts/mysql-backup.sh 와 scripts/mysql-restore-rehearsal.sh 를 일회용 mysql:8.4 컨테이너로 확인한다.
#   - 덤프 → gzip 파일 → 다른 DB 로 복원했을 때 행 수·내용(한글·이모지·바이너리 포함)이 같은지
#   - 파일 권한(600)·새 디렉터리 권한(700), 보관 개수 정리(형식이 다른 파일은 남김), 남은 .partial 정리
#   - S3 복사: 가짜 aws cli 로 호출 인자를 확인하고, aws cli 가 없으면 로컬 백업은 남기고 0 이 아닌 코드로 끝나는지
#   - 실패(컨테이너 없음, 덤프 실패, 잘못된 BACKUP_KEEP)는 0 이 아닌 코드로 끝나고 파일을 남기지 않는지
#   - 복구 리허설 스크립트가 행 수와 Flyway 버전을 출력하고 임시 컨테이너를 지우는지
# CI 의 mysql-backup 잡이 실행한다. Docker 가 있으면 로컬에서도 저장소 루트에서 실행할 수 있다:
#   bash scripts/ci/mysql-backup.test.sh
# 운영 시크릿은 쓰지 않는다. root 비밀번호는 실행마다 임의 값이고, 컨테이너는 네트워크 없이 띄운다.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
backup_script="$repo_root/scripts/mysql-backup.sh"
rehearsal_script="$repo_root/scripts/mysql-restore-rehearsal.sh"
image="mysql:8.4"
src="mysql-backup-test-src-$$"
rehearsal="mysql-backup-test-rehearsal-$$"
db="movierecord"
seed_rows=500
work="$(mktemp -d)"
backups="$work/backups"
MYSQL_ROOT_PASSWORD="$(openssl rand -hex 16)"
export MYSQL_ROOT_PASSWORD

cleanup() {
    docker rm -fv "$src" "$rehearsal" > /dev/null 2>&1 || true
    rm -rf "$work"
}
trap cleanup EXIT

fail() { echo "FAIL: $*" >&2; exit 1; }
pass() { echo "ok - $*"; }

# 원본 컨테이너 안에서 mysql 클라이언트를 실행한다. 비밀번호는 컨테이너의 환경변수에서 읽는다.
src_mysql() {
    # shellcheck disable=SC2016
    docker exec -i "$src" sh -c \
        'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -h 127.0.0.1 -uroot --default-character-set=utf8mb4 "$@"' sh "$@"
}

rotation_files() {
    find "$backups" -maxdepth 1 -type f -name 'movierecord-*T*Z.sql.gz' -printf '%f\n' | sort
}

latest_backup() { rotation_files | tail -n 1; }

# --- 원본 DB 준비 -------------------------------------------------------------------------------
docker run -d --name "$src" --network none -e MYSQL_ROOT_PASSWORD -e MYSQL_DATABASE="$db" "$image" \
    --character-set-server=utf8mb4 --collation-server=utf8mb4_unicode_ci > /dev/null
ready=false
for _ in $(seq 1 90); do
    if src_mysql -e 'SELECT 1' > /dev/null 2>&1; then ready=true; break; fi
    sleep 2
done
[[ "$ready" == true ]] || { docker logs --tail 50 "$src" >&2; fail "source mysql did not become ready"; }

src_mysql "$db" <<SQL
CREATE TABLE flyway_schema_history (
    installed_rank INT PRIMARY KEY, version VARCHAR(50), description VARCHAR(200) NOT NULL, success TINYINT(1) NOT NULL
);
INSERT INTO flyway_schema_history VALUES (1, '1', 'init', 1), (2, '2', 'second', 1), (3, '3', 'third', 1);
CREATE TABLE review (
    id INT PRIMARY KEY, body VARCHAR(200) NOT NULL, data VARBINARY(64) NOT NULL, created_at DATETIME(6) NOT NULL
) ENGINE=InnoDB;
SET SESSION cte_max_recursion_depth = $seed_rows;
INSERT INTO review (id, body, data, created_at)
WITH RECURSIVE seq (n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < $seed_rows)
SELECT n, CONCAT('감상 기록 ', n, ' 🎬 ''quote'' "dq" \\\\ end'), UNHEX(SHA2(n, 256)),
       TIMESTAMP('2026-01-01 00:00:00') + INTERVAL n SECOND
FROM seq;
SQL

fingerprint() {
    src_mysql -N -B "$1" -e \
        "SELECT COUNT(*), SUM(CRC32(CONCAT_WS('|', id, HEX(body), HEX(data), created_at))) FROM review"
}
expected_fingerprint="$(fingerprint "$db")"

# --- 1) 성공: 새 디렉터리, 보관 정리, S3 복사(가짜 aws) ------------------------------------------------
# 백업 디렉터리는 만들지 않는다: 스크립트가 직접 만들 때 권한이 700 인지 본다.
mkdir -p "$work/bin" "$work/seed"
for stamp in 20200101T000000Z 20200102T000000Z 20200103T000000Z; do
    echo "old" | gzip > "$work/seed/movierecord-$stamp.sql.gz"
done
cat > "$work/bin/fake-aws" <<'FAKE'
#!/usr/bin/env bash
printf '%s\n' "$*" >> "${FAKE_AWS_LOG:?}"
FAKE
chmod +x "$work/bin/fake-aws"
export FAKE_AWS_LOG="$work/aws.log"

out="$work/run1.log"
BACKUP_KEEP=2 MYSQL_CONTAINER="$src" BACKUP_S3_BUCKET="example-bucket" BACKUP_S3_PREFIX="db" \
    AWS_CLI="$work/bin/fake-aws" bash "$backup_script" "$backups" > "$out" 2>&1 \
    || { cat "$out" >&2; fail "first backup run failed"; }
[[ "$(stat -c %a "$backups")" == "700" ]] || fail "new backup dir mode is $(stat -c %a "$backups"), want 700"
pass "backup dir created with mode 700"

first="$(latest_backup)"
[[ -n "$first" ]] || fail "no backup file written"
[[ "$(stat -c %a "$backups/$first")" == "600" ]] || fail "backup file mode is $(stat -c %a "$backups/$first"), want 600"
pass "backup file $first has mode 600"

grep -qx "s3 cp --only-show-errors --no-progress $backups/$first s3://example-bucket/db/$first" "$FAKE_AWS_LOG" \
    || { cat "$FAKE_AWS_LOG" >&2; fail "unexpected aws cli call"; }
pass "S3 copy called with bucket/prefix/key"

if grep -q "$MYSQL_ROOT_PASSWORD" "$out"; then fail "password appeared in script output"; fi
pass "password not in output"

# --- 2) 복원 왕복: 같은 서버의 다른 DB 로 복원해 내용 비교 ---------------------------------------------
src_mysql -e "CREATE DATABASE restore_rt"
gzip -dc "$backups/$first" | src_mysql restore_rt
[[ "$(fingerprint restore_rt)" == "$expected_fingerprint" ]] \
    || fail "restored data differs: $(fingerprint restore_rt) vs $expected_fingerprint"
[[ "$(src_mysql -N -B restore_rt -e 'SELECT body FROM review WHERE id = 7')" \
    == "$(src_mysql -N -B "$db" -e 'SELECT body FROM review WHERE id = 7')" ]] || fail "utf8mb4 text differs"
pass "round trip restore matches ($expected_fingerprint)"

# --- 3) 보관 정리: 오래된 형식 파일 3개 + 수동 백업 + 남은 .partial 을 두고 BACKUP_KEEP=2 ---------------------
cp "$work"/seed/*.sql.gz "$backups/"
echo "manual" | gzip > "$backups/movierecord-before-migration.sql.gz"
echo "stale" > "$backups/.movierecord-20200104T000000Z.sql.gz.partial"
sleep 1   # 파일 이름은 초 단위 시각이라 같은 초의 재실행을 피한다.
BACKUP_KEEP=2 MYSQL_CONTAINER="$src" bash "$backup_script" "$backups" > "$work/run2.log" 2>&1 \
    || { cat "$work/run2.log" >&2; fail "second backup run failed"; }
mapfile -t kept < <(rotation_files)
[[ "${#kept[@]}" -eq 2 && "${kept[0]}" == "$first" ]] \
    || fail "rotation kept: ${kept[*]} (want $first and the newest)"
[[ -f "$backups/movierecord-before-migration.sql.gz" ]] || fail "manual backup was removed"
[[ ! -e "$backups/.movierecord-20200104T000000Z.sql.gz.partial" ]] || fail "stale partial file was not removed"
grep -q "skipping S3 copy" "$work/run2.log" || fail "S3 step not skipped without BACKUP_S3_BUCKET"
pass "rotation keeps newest 2, leaves manual backup, removes stale partial, skips S3 when unset"

# --- 4) aws cli 가 없으면: 로컬 백업은 남고 종료 코드는 0 이 아님 ---------------------------------------
sleep 1
before="$(rotation_files | wc -l)"
if BACKUP_KEEP=5 MYSQL_CONTAINER="$src" BACKUP_S3_BUCKET="example-bucket" AWS_CLI="$work/bin/no-such-aws" \
    bash "$backup_script" "$backups" > "$work/run3.log" 2>&1; then
    fail "missing aws cli did not fail the run"
fi
grep -q "aws cli not found" "$work/run3.log" || { cat "$work/run3.log" >&2; fail "missing aws cli not reported"; }
[[ "$(rotation_files | wc -l)" -eq $((before + 1)) ]] || fail "local backup not kept when S3 copy failed"
pass "missing aws cli fails the run but keeps the local backup"

# --- 5) 복구 리허설 스크립트 ----------------------------------------------------------------------
REHEARSAL_CONTAINER="$rehearsal" bash "$rehearsal_script" "$backups/$first" > "$work/rehearsal.log" 2>&1 \
    || { cat "$work/rehearsal.log" >&2; fail "rehearsal failed"; }
grep -qP "^review\t$seed_rows$" "$work/rehearsal.log" || { cat "$work/rehearsal.log" >&2; fail "rehearsal row count"; }
grep -qP "^3\tthird$" "$work/rehearsal.log" || { cat "$work/rehearsal.log" >&2; fail "rehearsal flyway version"; }
if docker container inspect "$rehearsal" > /dev/null 2>&1; then fail "rehearsal container was not removed"; fi
pass "rehearsal prints row counts and flyway version, then removes its container"

# --- 6) 실패 경로: 파일을 남기지 않고 0 이 아닌 코드 --------------------------------------------------
expect_failure() {
    local label="$1"; shift
    sleep 1
    local count_before
    count_before="$(find "$backups" -maxdepth 1 -type f | wc -l)"
    if "$@" > "$work/fail.log" 2>&1; then fail "$label: exited 0"; fi
    grep -q "ERROR:" "$work/fail.log" || { cat "$work/fail.log" >&2; fail "$label: no error message"; }
    [[ "$(find "$backups" -maxdepth 1 -type f | wc -l)" -eq "$count_before" ]] || fail "$label: left files behind"
    pass "$label fails with a message and leaves no file"
}
expect_failure "missing container" env MYSQL_CONTAINER="no-such-container-$$" bash "$backup_script" "$backups"
expect_failure "invalid BACKUP_KEEP" env BACKUP_KEEP=0 MYSQL_CONTAINER="$src" bash "$backup_script" "$backups"
expect_failure "relative backup dir" env MYSQL_CONTAINER="$src" bash "$backup_script" "relative/dir"
src_mysql -e "DROP DATABASE $db"
expect_failure "mysqldump error" env MYSQL_CONTAINER="$src" bash "$backup_script" "$backups"

echo "all mysql backup tests passed"
