#!/usr/bin/env bash
# 앱 이미지(backend/Dockerfile)를 운영 docker-compose.yml 의 app·mysql·redis 정의로 띄워 다음을 확인한다.
#   - app 의 healthcheck 가 healthy 로 바뀌는지(compose up --wait)
#   - 앱 프로세스(PID 1)가 root 가 아닌 고정 UID/GID 로 도는지
#   - 그 사용자로 JVM 이 /tmp 에 쓸 수 있는지(GC 로그) — 운영 JAVA_TOOL_OPTIONS 그대로
# CI 의 build 잡이 실행한다. Docker Compose v2.24 이상이 있으면 로컬에서도 저장소 루트에서 실행할 수 있다:
#   bash scripts/ci/app-smoke.sh <앱 이미지>
#
# 운영 시크릿은 쓰지 않는다. 실행할 때마다 임의 값으로 만든 일회용 env 파일을 임시 디렉터리에 두고, compose override 로
# env_file 을 그 파일로 바꾼다(저장소 루트의 .env 는 읽지도 쓰지도 않는다). awslogs 로깅은 json-file 로, 호스트 포트
# publish 는 없앤다. 외부 API 키는 가짜 값이라 외부 호출은 실패하지만 기동과 readiness 에는 영향이 없다.
# compose 프로젝트 이름을 따로 주지만 container_name 은 운영 이름 그대로라, 같은 호스트에 운영 이름의 컨테이너가 떠 있으면 실패한다.
set -euo pipefail

image="${1:?usage: app-smoke.sh <app-image>}"
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
work="$(mktemp -d)"
project="app-smoke-$$"
expected_uid=10001
expected_gid=10001
wait_timeout="${APP_SMOKE_WAIT_TIMEOUT:-240}"
compose=(docker compose -p "$project" -f "$repo_root/docker-compose.yml" -f "$work/override.yml")

cleanup() {
    "${compose[@]}" down -v --remove-orphans > /dev/null 2>&1 || true
    rm -rf "$work"
}
trap cleanup EXIT

fail() {
    echo "FAIL: $*" >&2
    "${compose[@]}" ps -a >&2 || true
    echo "--- app container logs ---" >&2
    "${compose[@]}" logs --no-color --tail 200 app >&2 || true
    exit 1
}

rand() { openssl rand -hex "$1"; }

db_password="$(rand 16)"
cat > "$work/app.env" <<EOF
SPRING_PROFILES_ACTIVE=prod
SPRING_DATASOURCE_URL=jdbc:mysql://mysql:3306/movierecord
SPRING_DATASOURCE_USERNAME=movierecord
SPRING_DATASOURCE_PASSWORD=$db_password
MYSQL_DATABASE=movierecord
MYSQL_USER=movierecord
MYSQL_PASSWORD=$db_password
MYSQL_ROOT_PASSWORD=$(rand 16)
APP_JWT_SECRET=$(rand 32)
ADMIN_PASSWORD=$(rand 16)
GOOGLE_CLIENT_ID=app-smoke
GOOGLE_CLIENT_SECRET=app-smoke
NAVER_CLIENT_ID=app-smoke
NAVER_CLIENT_SECRET=app-smoke
TMDB_API_TOKEN=app-smoke
KOBIS_API_KEY=app-smoke
OMDB_API_KEY=app-smoke
EOF

# !override·!reset 은 Docker Compose v2.24.0 이상의 병합 태그다(기본 파일의 값과 합치지 않고 바꾸거나 지운다).
cat > "$work/override.yml" <<EOF
services:
  app:
    image: $image
    env_file: !override
      - $work/app.env
    logging: !override
      driver: json-file
  mysql:
    env_file: !override
      - $work/app.env
    logging: !override
      driver: json-file
    ports: !reset []
  redis:
    logging: !override
      driver: json-file
    ports: !reset []
EOF

docker compose version
started=$SECONDS

# 빈 볼륨에서 처음 뜨는 MySQL 은 초기화용 임시 서버(소켓 전용)를 먼저 띄우므로, 그동안에도 compose 의 healthcheck
# (mysqladmin ping -h localhost, 소켓)가 성공한다. 그때 앱이 뜨면 TCP 연결이 실패해 앱이 재시작을 거듭한다.
# 운영은 이미 초기화된 볼륨이라 이 문제가 없다. 여기서는 앱 사용자로 TCP 접속이 될 때까지 기다린 뒤 앱을 띄운다.
"${compose[@]}" up -d --no-build --wait --wait-timeout "$wait_timeout" mysql redis \
    || fail "mysql/redis did not become healthy within ${wait_timeout}s"
db_ready=false
for _ in $(seq 1 60); do
    # 변수는 mysql 컨테이너 안의 sh 가 그 컨테이너의 환경 변수로 펼친다.
    # shellcheck disable=SC2016
    if "${compose[@]}" exec -T mysql sh -c \
        'MYSQL_PWD="$MYSQL_PASSWORD" mysqladmin ping -h 127.0.0.1 -u"$MYSQL_USER" --silent' > /dev/null 2>&1; then
        db_ready=true
        break
    fi
    sleep 2
done
[[ "$db_ready" == true ]] || fail "mysql did not accept TCP connections for the app user"
echo "mysql ready after $((SECONDS - started))s"

app_started=$SECONDS
if ! "${compose[@]}" up -d --no-build --wait --wait-timeout "$wait_timeout" app; then
    fail "app did not become healthy within ${wait_timeout}s"
fi
echo "app healthy $((SECONDS - app_started))s after compose up (healthcheck interval included)"

app_id="$("${compose[@]}" ps -q app)"
health="$(docker inspect -f '{{.State.Health.Status}}' "$app_id")"
[[ "$health" == healthy ]] || fail "app health is '$health', expected healthy"

image_user="$(docker inspect -f '{{.Config.User}}' "$app_id")"
echo "image user: $image_user"

# docker exec 의 기본 사용자가 아니라 실제 앱 프로세스(PID 1)의 실효 UID/GID 를 본다. $3 은 awk 필드다.
# shellcheck disable=SC2016
read -r pid1_uid pid1_gid < <("${compose[@]}" exec -T app \
    awk '/^Uid:/ { u = $3 } /^Gid:/ { g = $3 } END { print u, g }' /proc/1/status)
echo "PID 1 effective uid=$pid1_uid gid=$pid1_gid"
[[ "$pid1_uid" == "$expected_uid" ]] || fail "PID 1 runs as uid $pid1_uid, expected $expected_uid"
[[ "$pid1_gid" == "$expected_gid" ]] || fail "PID 1 runs as gid $pid1_gid, expected $expected_gid"

"${compose[@]}" exec -T app id

# JAVA_TOOL_OPTIONS 의 -Xlog:gc:file=/tmp/gc.log 가 이 사용자로 만들어졌는지(쓰기 실패면 JVM 이 경고만 하고 계속 뜬다).
if ! "${compose[@]}" exec -T app sh -c 'test -s /tmp/gc.log && stat -c "%U:%G %a %n" /tmp/gc.log'; then
    fail "/tmp/gc.log was not written by the app user"
fi

# healthcheck 와 같은 엔드포인트를 한 번 더 불러 본문을 남긴다.
readiness="$("${compose[@]}" exec -T app curl -fsS --max-time 4 http://127.0.0.1:9090/actuator/health/readiness)" \
    || fail "readiness endpoint did not return 2xx"
echo "readiness: $readiness"

echo "OK: app image $image is healthy and runs as uid $expected_uid"
