#!/usr/bin/env bash
# 웹 이미지(frontend/Dockerfile)를 운영 nginx 설정(nginx/default.conf + nginx/snippets/)으로 띄워 라우팅과 헤더를 확인한다.
# 먼저 nginx 가 마스터 프로세스까지 root 가 아닌 고정 UID/GID 로 도는지, 배포 스크립트가 쓰는 pid 파일·nginx -t·reload 가
# 그 사용자로 되는지 본다.
# CI 의 frontend 잡이 실행한다. Docker 가 있으면 로컬에서도 저장소 루트에서 실행할 수 있다:
#   bash scripts/ci/web-smoke.sh <웹 이미지>
#
# Spring 대신 고정 문자열을 돌려주는 nginx 컨테이너를 app 이라는 이름으로 같은 네트워크에 띄운다.
# 응답 본문이 "app-stub" 으로 시작하면 Spring 쪽(location /)으로 프록시된 것이다. 스텁은 nginx 가 넘긴 전달 헤더를
# x-stub-* 응답 헤더로 되돌려준다(값이 비면 nginx 는 그 헤더를 붙이지 않는다). Host·X-Real-IP 도 같이 돌려준다.
# 인증서는 일회용 자체 서명이고 커밋하지 않는다.
set -euo pipefail

# frontend/Dockerfile 의 USER 와 같아야 한다.
expected_uid=10002
expected_gid=10002

image="${1:?usage: web-smoke.sh <web-image>}"
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
work="$(mktemp -d)"
net="web-smoke-$$"
app="web-smoke-app-$$"
web="web-smoke-web-$$"
port="${WEB_SMOKE_PORT:-8443}"
http_port="${WEB_SMOKE_HTTP_PORT:-8080}"
base="https://127.0.0.1:$port"
http_base="http://127.0.0.1:$http_port"

cleanup() {
    docker rm -f "$web" "$app" > /dev/null 2>&1 || true
    docker network rm "$net" > /dev/null 2>&1 || true
    rm -rf "$work"
}
trap cleanup EXIT

fail() {
    echo "FAIL: $*" >&2
    echo "--- web container logs ---" >&2
    docker logs "$web" >&2 || true
    exit 1
}

cert_dir="$work/letsencrypt/live/mu-ra-bel.com"
mkdir -p "$cert_dir"
openssl req -x509 -nodes -newkey rsa:2048 -days 1 -subj "/CN=mu-ra-bel.com" \
    -keyout "$cert_dir/privkey.pem" -out "$cert_dir/fullchain.pem" 2> /dev/null
# 웹 컨테이너는 root 가 아니라 인증서 파일을 그 UID/GID 로 읽어야 한다. openssl 은 키를 0600(이 스크립트 실행자 소유)으로
# 만들므로 일회용 키에 한해 누구나 읽게 연다. 운영에서는 GID 10002 에만 읽기 권한을 준다(docs/deploy.md "실행 사용자").
chmod -R a+rX "$work/letsencrypt"

# ACME webroot(운영의 docker/certbot/www 자리). 확인 파일 하나와 하위 디렉터리 하나를 둔다.
acme_dir="$work/certbot/.well-known/acme-challenge"
mkdir -p "$acme_dir/web-smoke-dir"
echo "acme-smoke-file" > "$acme_dir/web-smoke-file"
chmod -R a+rX "$work/certbot"

cat > "$work/app-stub.conf" <<'EOF'
server {
    listen 8080;
    location / {
        # 응답 본문은 아래 8081 server 가 만든다. 프록시를 한 번 거쳐야 nginx 가 요청 본문을 읽어 $request_body 로 돌려줄 수 있다.
        proxy_pass http://127.0.0.1:8081;
        add_header X-Stub-Method "$request_method" always;
        add_header X-Stub-Body "$request_body" always;
        add_header X-Stub-Content-Type "$http_content_type" always;
        add_header X-Stub-Cookie "$http_cookie" always;
        add_header X-Stub-Forwarded-Host "$http_x_forwarded_host" always;
        add_header X-Stub-Forwarded-Proto "$http_x_forwarded_proto" always;
        add_header X-Stub-Forwarded-For "$http_x_forwarded_for" always;
        add_header X-Stub-Forwarded-Port "$http_x_forwarded_port" always;
        add_header X-Stub-Forwarded-Prefix "$http_x_forwarded_prefix" always;
        add_header X-Stub-Forwarded-Ssl "$http_x_forwarded_ssl" always;
        add_header X-Stub-Forwarded "$http_forwarded" always;
        add_header X-Stub-Host "$http_host" always;
        add_header X-Stub-Real-IP "$http_x_real_ip" always;
    }
}
server {
    listen 127.0.0.1:8081;
    # Spring 이 오류로 답하는 자리. 요청 URI(쿼리 포함)에 web-smoke-missing 이 있으면 404, web-smoke-error 가 있으면 500 이다.
    location / {
        default_type text/plain;
        if ($request_uri ~ web-smoke-missing) {
            return 404 "app-stub-404 $request_uri\n";
        }
        if ($request_uri ~ web-smoke-error) {
            return 500 "app-stub-500 $request_uri\n";
        }
        return 200 "app-stub $request_uri\n";
    }
    # API 의 404 는 Spring 처럼 Problem JSON 이다.
    location ~ ^/api/.*web-smoke-missing {
        default_type application/problem+json;
        return 404 '{"type":"about:blank","title":"Not Found","status":404,"detail":"app-stub-404"}';
    }
}
EOF

docker network create "$net" > /dev/null
docker run -d --name "$app" --network "$net" --network-alias app \
    -v "$work/app-stub.conf:/etc/nginx/conf.d/default.conf:ro" nginx:stable > /dev/null
# 웹 컨테이너는 비root 라 컨테이너 안에서 8443(https)·8080(http)으로 듣는다(docker-compose.yml 의 포트 매핑과 같다).
docker run -d --name "$web" --network "$net" -p "127.0.0.1:$port:8443" -p "127.0.0.1:$http_port:8080" \
    -v "$repo_root/nginx/default.conf:/etc/nginx/conf.d/default.conf:ro" \
    -v "$repo_root/nginx/snippets:/etc/nginx/snippets:ro" \
    -v "$work/certbot:/var/www/certbot:ro" \
    -v "$work/letsencrypt:/etc/letsencrypt:ro" \
    "$image" > /dev/null

ready=false
for _ in $(seq 1 30); do
    if curl -ksf -o /dev/null "$base/person/1"; then
        ready=true
        break
    fi
    sleep 1
done
[[ "$ready" == true ]] || fail "web container not ready after 30s ($base/person/1)"

# 0) 비root 실행. 이미지 메타데이터의 USER, nginx 마스터(PID 1)와 컨테이너 안 모든 프로세스의 실효 UID/GID 를 본다.
image_user="$(docker inspect -f '{{.Config.User}}' "$image")"
echo "image user: $image_user"
[[ "$image_user" == "$expected_uid:$expected_gid" ]] || fail "image USER is '$image_user', want $expected_uid:$expected_gid"

# 컨테이너 안 프로세스 상태(/proc/<pid>/status)를 모아 호스트의 awk 로 본다(glob 은 컨테이너 안 sh 가 펼친다).
# 그사이 끝난 프로세스의 cat 오류는 무시한다. 모으는 sh·cat 도 docker exec 의 기본 사용자(이미지의 USER)로 돈다.
proc_status() { docker exec "$web" sh -c 'cat /proc/[0-9]*/status 2> /dev/null; true'; }
# PID 1 은 공식 이미지의 entrypoint 가 exec 한 nginx 마스터다. $2·$3 은 awk 필드다(Uid/Gid 줄의 $3 이 실효 ID).
# shellcheck disable=SC2016
read -r pid1_name pid1_uid pid1_gid < <(docker exec "$web" cat /proc/1/status \
    | awk '/^Name:/ { n = $2 } /^Uid:/ { u = $3 } /^Gid:/ { g = $3 } END { print n, u, g }')
echo "PID 1 $pid1_name effective uid=$pid1_uid gid=$pid1_gid"
[[ "$pid1_name" == nginx ]] || fail "PID 1 is '$pid1_name', expected the nginx master"
[[ "$pid1_uid" == "$expected_uid" ]] || fail "nginx master runs as uid $pid1_uid, expected $expected_uid"
[[ "$pid1_gid" == "$expected_gid" ]] || fail "nginx master runs as gid $pid1_gid, expected $expected_gid"
# 실제·실효·저장 UID/GID 중 하나라도 기대값이 아닌 줄의 수와 nginx 프로세스 수(마스터 + worker)를 센다.
check_processes() {
    local counts bad nginx_procs
    # shellcheck disable=SC2016
    counts="$(proc_status | awk -v uid="$expected_uid" -v gid="$expected_gid" '
        /^Name:/ { if ($2 == "nginx") n++ }
        /^Uid:/ { if ($2 != uid || $3 != uid || $4 != uid) bad++ }
        /^Gid:/ { if ($2 != gid || $3 != gid || $4 != gid) bad++ }
        END { print bad + 0, n + 0 }')"
    read -r bad nginx_procs <<< "$counts"
    echo "$1: nginx processes=$nginx_procs, processes not running as $expected_uid:$expected_gid=$bad"
    [[ "$bad" == 0 ]] || fail "$1: some processes in the web container do not run as $expected_uid:$expected_gid"
    [[ "$nginx_procs" -ge 2 ]] || fail "$1: expected an nginx master and at least one worker, found $nginx_procs nginx processes"
}
check_processes "after start"
docker exec "$web" id

# scripts/deploy.sh 의 기동 확인은 pid 파일(/tmp/nginx.pid)의 프로세스가 살아 있는지 본다. 마스터(PID 1)가 쓴 것이어야 한다.
pid_file_value="$(docker exec "$web" cat /tmp/nginx.pid)" || fail "/tmp/nginx.pid was not written"
[[ "$pid_file_value" == 1 ]] || fail "/tmp/nginx.pid holds '$pid_file_value', expected 1 (the master)"
# 배포 스크립트가 컨테이너를 그대로 둘 때처럼 nginx -t 뒤 reload 한다. docker exec 도 이미지의 USER 로 돈다.
# 비root 마스터가 설정과 인증서를 다시 읽어 새 worker 를 띄우는지, 이후 단계의 요청이 그 worker 로 처리되는지 본다.
docker exec "$web" nginx -t || fail "nginx -t failed as uid $expected_uid"
docker exec "$web" nginx -s reload || fail "nginx -s reload failed as uid $expected_uid"
ready=false
for _ in $(seq 1 10); do
    if curl -ksf -o /dev/null "$base/person/1"; then
        ready=true
        break
    fi
    sleep 1
done
[[ "$ready" == true ]] || fail "web container stopped serving after reload"
check_processes "after reload"

# 요청 사이 간격. general 존(10r/s, burst 20)을 쓰는 요청이 이 스크립트 전체에서 60개가 넘는다. 간격 없이 빠르게 보내면
# 인증 존보다 general 존이 먼저 429 를 내서, 아래 레이트리밋 단언이 어느 존 때문인지 흐려지거나 프록시 단언이 깨질 수 있다.
# 100ms(= general 의 요청 간격) 이상 띄우면 general 존은 초과분이 쌓이지 않는다. 인증 존(분 단위)에는 영향이 없다.
pace() { sleep 0.1; }

# 재발급 레이트리밋은 리프레시 쿠키가 실린 요청만 센다. 쿠키를 실어 보낼 때 쓰는 curl 인자.
refresh_cookie=(-b 'REFRESH_TOKEN=web-smoke')

# 헤더를 소문자 이름으로 정리해 파일에 받는다. $1 경로(http:// 로 시작하면 그 URL 그대로), $2 저장 접두사,
# $3 메서드(기본 GET), 나머지는 curl 에 그대로 넘긴다.
# 연결 실패도 set -e 로 바로 끝내지 않고 fail() 이 컨테이너 로그를 남기게 한다.
fetch() {
    local url="$base$1"
    [[ "$1" == http://* ]] && url="$1"
    pace
    if ! curl -ks -X "${3:-GET}" "${@:4}" -D "$work/$2.headers" -o "$work/$2.body" -w '%{http_code}' "$url" > "$work/$2.status"; then
        fail "${3:-GET} $1: request failed"
    fi
    tr -d '\r' < "$work/$2.headers" | tr '[:upper:]' '[:lower:]' > "$work/$2.h"
}
expect_status() { [[ "$(cat "$work/$1.status")" == "$2" ]] || fail "$1: status $(cat "$work/$1.status"), want $2"; }
expect_header() { grep -q -- "$2" "$work/$1.h" || fail "$1: header '$2' missing"; }
reject_header() { ! grep -q -- "$2" "$work/$1.h" || fail "$1: header '$2' must not be present"; }
expect_body() { grep -q -- "$2" "$work/$1.body" || fail "$1: body does not contain '$2'"; }
reject_body() { ! grep -q -- "$2" "$work/$1.body" || fail "$1: body must not contain '$2'"; }
# 응답을 nginx 가 만들었고 Spring(스텁)까지 가지 않았는지 본다. 스텁을 거치면 x-stub-* 헤더와 app-stub 본문이 붙는다.
expect_not_proxied() {
    reject_header "$1" '^x-stub-'
    reject_body "$1" 'app-stub'
}
# SPA 화면 경로에 GET·HEAD 가 아닌 메서드를 보내면 nginx 가 405 로 끝낸다. $1 경로, $2 메서드, 나머지는 curl 에 그대로 넘긴다.
expect_spa_method_not_allowed() {
    fetch "$1" spa_not_allowed "$2" "${@:3}"
    expect_status spa_not_allowed 405
    expect_not_proxied spa_not_allowed
    expect_header spa_not_allowed '^x-content-type-options: nosniff$'
}

# 1) /person/* 은 SPA index.html 과 보안 헤더
fetch /person/1 person
expect_status person 200
expect_header person '^content-type: text/html'
expect_body person '<div id="root">'
expect_header person '^cache-control: no-cache$'
expect_header person '^x-frame-options: sameorigin$'
expect_header person '^x-content-type-options: nosniff$'
expect_header person '^x-xss-protection: 0$'
expect_header person '^strict-transport-security: max-age=31536000; includesubdomains$'
expect_header person '^referrer-policy: strict-origin-when-cross-origin$'
expect_header person "^content-security-policy: .*img-src 'self' data: https://image.tmdb.org"
expect_header person "^content-security-policy: .*frame-ancestors 'self'"

# 1-0) 영화·TV 상세와 검색 화면도 SPA index.html 과 같은 보안 헤더. 검색은 정확히 /search 만(쿼리는 SPA 가 읽는다).
for path in /movie/1 /movie/27205 /tv/1399 /search '/search?q=test' '/search?q=%EC%9D%B8%EC%85%89%EC%85%98'; do
    fetch "$path" spa_page
    expect_status spa_page 200
    expect_header spa_page '^content-type: text/html'
    expect_body spa_page '<div id="root">'
    expect_header spa_page '^cache-control: no-cache$'
    expect_header spa_page '^x-content-type-options: nosniff$'
    expect_header spa_page "^content-security-policy: .*img-src 'self' data: https://image.tmdb.org"
done
# 끝에 / 가 붙은 검색 주소는 쿼리를 살려 정규 경로로 301.
fetch '/search/?q=test' search_slash
expect_status search_slash 301
expect_header search_slash '^location: /search?q=test$'
# ID 가 빈 상세 주소도 SPA 가 받는다(SPA 의 "페이지를 찾을 수 없어요" 화면). Spring 으로 넘어가지 않는다.
for path in /movie/ /tv/; do
    fetch "$path" spa_empty_id
    expect_status spa_empty_id 200
    expect_body spa_empty_id '<div id="root">'
done
# HEAD 도 GET 과 같은 상태·헤더(본문 없음).
for path in /movie/27205 /tv/1399 '/search?q=test'; do
    fetch "$path" spa_head HEAD -I
    expect_status spa_head 200
    expect_header spa_head '^content-type: text/html'
    expect_header spa_head '^cache-control: no-cache$'
done
# 정적 파일이라 POST 는 받지 않는다(405). Spring 으로 넘어가지 않는다.
for path in /search /movie/27205 /tv/1399 /person/1; do
    expect_spa_method_not_allowed "$path" POST
done

# 1-0-1) 홈은 정확히 / 만 SPA(쿼리는 무시하고 같은 화면). HEAD 는 GET 과 같고, 정적 파일이라 POST 는 405 로 Spring 에 닿지 않는다.
for path in / '/?utm_source=web-smoke'; do
    fetch "$path" home_page
    expect_status home_page 200
    expect_header home_page '^content-type: text/html'
    expect_body home_page '<div id="root">'
    expect_header home_page '^cache-control: no-cache$'
    expect_header home_page '^x-frame-options: sameorigin$'
    expect_header home_page '^x-content-type-options: nosniff$'
    expect_header home_page '^strict-transport-security: max-age=31536000; includesubdomains$'
    expect_header home_page "^content-security-policy: .*img-src 'self' data: https://image.tmdb.org"
done
fetch / home_head HEAD -I
expect_status home_head 200
expect_header home_head '^content-type: text/html'
fetch / home_post POST
expect_status home_post 405
! grep -q 'app-stub' "$work/home_post.body" || fail "POST / must not reach Spring"

# 1-0-2) 감상평 목록·상세·작성·수정은 GET·HEAD 만 SPA(정확히 /records, /records/{숫자}, /records/new, /records/{숫자}/edit).
# 쿼리는 SPA 가 읽는다.
for path in /records '/records?page=2&sort=rating&filter=all' '/records?filter=mine' /records/1 /records/9007199254740993 \
    /records/new '/records/new?tmdbId=1&mediaType=movie&title=web-smoke&posterPath=%2Fa.jpg' /records/1/edit; do
    fetch "$path" records_page
    expect_status records_page 200
    expect_header records_page '^content-type: text/html'
    expect_body records_page '<div id="root">'
    expect_header records_page '^cache-control: no-cache$'
    expect_header records_page '^x-frame-options: sameorigin$'
    expect_header records_page '^x-content-type-options: nosniff$'
    expect_header records_page '^strict-transport-security: max-age=31536000; includesubdomains$'
    expect_header records_page "^content-security-policy: .*img-src 'self' data: https://image.tmdb.org"
done
for path in /records /records/1 /records/new /records/1/edit; do
    fetch "$path" records_head HEAD -I
    expect_status records_head 200
    expect_header records_head '^content-type: text/html'
    expect_header records_head '^cache-control: no-cache$'
    reject_header records_head '^x-stub-method:'
done
fetch '/records/?page=2&sort=title' records_slash
expect_status records_slash 301
expect_header records_slash '^location: /records?page=2&sort=title$'
for path in /records/1 /records/new /records/1/edit; do
    fetch "$path/?tmdbId=1&mediaType=movie" records_slash
    expect_status records_slash 301
    expect_header records_slash "^location: $path?tmdbid=1&mediatype=movie\$"
done
# 정적 파일이라 GET·HEAD 말고는 받지 않는다(405). 예전 서버 렌더링 폼이 보내던 저장(POST)도 Spring 으로 넘어가지 않는다.
for path in /records /records/1 /records/new /records/1/edit '/records?from=web-smoke'; do
    expect_spa_method_not_allowed "$path" POST --data 'title=web-smoke&rating=4.5' -b 'ACCESS_TOKEN=web-smoke; XSRF-TOKEN=csrf-smoke'
done
for method in PUT DELETE PATCH; do
    expect_spa_method_not_allowed /records/1 "$method"
done

# 1-0-3) 마이페이지 세 화면(정확히 /my-page, /my-page/records, /my-page/profile)도 GET·HEAD 만 SPA. 쿼리는 SPA 가 읽는다.
for path in /my-page '/my-page?utm_source=web-smoke' /my-page/records '/my-page/records?page=2&sort=rating' \
    /my-page/profile '/my-page/profile?success'; do
    fetch "$path" my_page
    expect_status my_page 200
    expect_header my_page '^content-type: text/html'
    expect_body my_page '<div id="root">'
    expect_header my_page '^cache-control: no-cache$'
    expect_header my_page '^x-frame-options: sameorigin$'
    expect_header my_page '^x-content-type-options: nosniff$'
    expect_header my_page '^strict-transport-security: max-age=31536000; includesubdomains$'
    expect_header my_page "^content-security-policy: .*img-src 'self' data: https://image.tmdb.org"
    reject_header my_page '^x-stub-method:'
done
for path in /my-page /my-page/records /my-page/profile; do
    fetch "$path" my_page_head HEAD -I
    expect_status my_page_head 200
    expect_header my_page_head '^content-type: text/html'
    expect_header my_page_head '^cache-control: no-cache$'
    reject_header my_page_head '^x-stub-method:'
    # 끝 / 는 쿼리를 살려 정규 경로로 301. 요청의 Host 는 Location 에 들어가지 않는다.
    fetch "$path/?page=2&sort=title" my_page_slash GET -H 'Host: other.example'
    expect_status my_page_slash 301
    expect_header my_page_slash "^location: $path?page=2&sort=title\$"
    reject_header my_page_slash 'other.example'
done
# 예전 서버 렌더링 폼이 보내던 닉네임 저장(POST /my-page/profile)과 나머지 두 경로의 POST 도 405 로 Spring 에 닿지 않는다.
for path in /my-page/profile /my-page /my-page/records '/my-page/profile?from=web-smoke'; do
    expect_spa_method_not_allowed "$path" POST --data 'nickname=web_smoke&_csrf=csrf-smoke' -b 'ACCESS_TOKEN=web-smoke; XSRF-TOKEN=csrf-smoke'
done

# 1-0-4) 회원 관리는 정확히 /admin/members 의 GET·HEAD 만 SPA. 쿼리(?view=)는 SPA 가 읽는다.
for path in /admin/members '/admin/members?view=suspended'; do
    fetch "$path" admin_page
    expect_status admin_page 200
    expect_header admin_page '^content-type: text/html'
    expect_body admin_page '<div id="root">'
    expect_header admin_page '^cache-control: no-cache$'
    expect_header admin_page '^x-frame-options: sameorigin$'
    expect_header admin_page '^x-content-type-options: nosniff$'
    expect_header admin_page '^strict-transport-security: max-age=31536000; includesubdomains$'
    expect_header admin_page "^content-security-policy: .*img-src 'self' data: https://image.tmdb.org"
    reject_header admin_page '^x-stub-method:'
done
fetch /admin/members admin_head HEAD -I
expect_status admin_head 200
expect_header admin_head '^content-type: text/html'
expect_header admin_head '^cache-control: no-cache$'
reject_header admin_head '^x-stub-method:'
# 끝 / 는 쿼리를 살려 정규 경로로 301. 요청의 Host 는 Location 에 들어가지 않는다.
fetch '/admin/members/?view=suspended' admin_slash GET -H 'Host: other.example'
expect_status admin_slash 301
expect_header admin_slash '^location: /admin/members?view=suspended$'
reject_header admin_slash 'other.example'
# 정확히 /admin/members 의 POST 는 405 로 Spring 에 닿지 않는다.
for path in /admin/members '/admin/members?from=web-smoke'; do
    expect_spa_method_not_allowed "$path" POST --data '_csrf=csrf-smoke' -b 'ACCESS_TOKEN=web-smoke; XSRF-TOKEN=csrf-smoke'
done
# SPA 화면이 아닌 하위 경로(예전 서버 렌더링 화면의 승인·이용 정지·복구, 감상평 삭제)는 다른 경로처럼 Spring 이다. location / 가 POST 의
# 메서드·본문·쿠키·URI 와 전달 헤더를 그대로 넘기고 SPA 응답의 보안 헤더·Cache-Control 은 붙이지 않는지 이 경로들로 본다.
for path in /admin/members/1/approve /admin/members/1/suspend /admin/members/1/restore /records/1/delete; do
    fetch "$path" admin_post POST --data '_csrf=csrf-smoke' -b 'ACCESS_TOKEN=web-smoke; XSRF-TOKEN=csrf-smoke' \
        -H 'Host: www.mu-ra-bel.com' -H 'X-Forwarded-Host: other.example' -H 'X-Forwarded-For: 192.0.2.10'
    expect_status admin_post 200
    expect_body admin_post "^app-stub $path\$"
    expect_header admin_post '^x-stub-method: post$'
    expect_header admin_post '^x-stub-body: _csrf=csrf-smoke$'
    expect_header admin_post '^x-stub-content-type: application/x-www-form-urlencoded$'
    expect_header admin_post '^x-stub-cookie: access_token=web-smoke; xsrf-token=csrf-smoke$'
    expect_header admin_post '^x-stub-host: www.mu-ra-bel.com$'
    expect_header admin_post '^x-stub-forwarded-host: www.mu-ra-bel.com$'
    expect_header admin_post '^x-stub-forwarded-proto: https$'
    reject_header admin_post '192.0.2.10'
    reject_header admin_post '^content-security-policy:'
    reject_header admin_post '^cache-control:'
done

# 1-1) 로그인·회원가입 화면도 SPA index.html 과 같은 보안 헤더(정확히 그 두 경로만). 쿼리는 SPA 가 읽는다.
for path in /auth/login /auth/signup '/auth/login?next=%2Fmy-page' '/auth/login?disabled'; do
    fetch "$path" auth_page
    expect_status auth_page 200
    expect_header auth_page '^content-type: text/html'
    expect_body auth_page '<div id="root">'
    expect_header auth_page '^cache-control: no-cache$'
    expect_header auth_page '^x-frame-options: sameorigin$'
    expect_header auth_page '^x-content-type-options: nosniff$'
    expect_header auth_page '^strict-transport-security: max-age=31536000; includesubdomains$'
    expect_header auth_page "^content-security-policy: .*default-src 'self'"
done
# 정적 파일이라 POST 는 받지 않는다(폼 회원가입 POST /auth/signup 은 없앴다). 예전 폼이 보내면 같은 화면으로 303(GET).
# Spring 으로 넘어가지 않는다.
for path in /auth/signup /auth/login; do
    fetch "$path" auth_post_page POST
    expect_status auth_post_page 303
    expect_header auth_post_page "^location: $path\$"
    reject_header auth_post_page '^content-type: text/plain'
done
# 끝에 / 가 붙은 주소는 쿼리를 살려 정규 경로로 301.
fetch '/auth/login/?next=%2Fmy-page' auth_slash
expect_status auth_slash 301
expect_header auth_slash '^location: /auth/login?next=%2fmy-page$'
fetch /auth/signup/ auth_slash
expect_status auth_slash 301
expect_header auth_slash '^location: /auth/signup$'
# nginx 가 직접 만드는 리다이렉트는 상대 경로라 요청의 Host 가 Location 에 들어가지 않는다(absolute_redirect off).
fetch /auth/login/ auth_slash GET -H 'Host: other.example'
expect_status auth_slash 301
expect_header auth_slash '^location: /auth/login$'
reject_header auth_slash 'other.example'
fetch /auth/signup auth_post_page POST -H 'Host: other.example'
expect_status auth_post_page 303
expect_header auth_post_page '^location: /auth/signup$'
reject_header auth_post_page 'other.example'

# 1-2) 80 포트는 https 로 301. 호스트는 server_name 의 두 도메인만 그대로, 그 밖의 Host 는 대표 도메인이다.
fetch "$http_base/records?page=2" http_redirect GET -H 'Host: other.example'
expect_status http_redirect 301
expect_header http_redirect '^location: https://mu-ra-bel.com/records?page=2$'
reject_header http_redirect 'other.example'
for host in mu-ra-bel.com www.mu-ra-bel.com; do
    fetch "$http_base/records" http_redirect GET -H "Host: $host"
    expect_status http_redirect 301
    expect_header http_redirect "^location: https://$host/records\$"
done
# ACME 확인 경로는 https 로 리다이렉트하지 않고 webroot 의 파일을 준다. 없는 파일은 404.
fetch "$http_base/.well-known/acme-challenge/web-smoke-file" acme
expect_status acme 200
expect_body acme '^acme-smoke-file$'
reject_header acme '^location:'
fetch "$http_base/.well-known/acme-challenge/web-smoke" acme
expect_status acme 404
reject_header acme '^location:'
# 디렉터리를 끝 / 없이 요청하면 nginx 가 직접 301 을 만든다. 이 Location 도 상대 경로라 요청의 Host 와 컨테이너 안의
# 포트(8080)가 들어가지 않는다(absolute_redirect off).
fetch "$http_base/.well-known/acme-challenge/web-smoke-dir" acme_dir GET -H 'Host: other.example'
echo "acme directory redirect: $(grep '^location:' "$work/acme_dir.h" || true)"
expect_status acme_dir 301
expect_header acme_dir '^location: /.well-known/acme-challenge/web-smoke-dir/$'
reject_header acme_dir 'other.example'

# 2) /spa-assets/* 는 장기 캐시. index.html 이 참조하는 실제 자산 하나를 고른다.
asset="$(grep -o '/spa-assets/[^"]*\.js' "$work/person.body" | head -n 1)"
[[ -n "$asset" ]] || fail "index.html does not reference /spa-assets/*.js"
fetch "$asset" asset
expect_status asset 200
expect_header asset '^cache-control: public, max-age=31536000, immutable$'
expect_header asset '^x-content-type-options: nosniff$'
expect_header asset '^content-type: .*javascript'

# 3) 없는 자산은 404 이고, 오래 캐시되지 않으며, Spring 으로 넘어가지 않는다.
fetch /spa-assets/does-not-exist.js missing
expect_status missing 404
reject_header missing 'immutable'
expect_header missing '^x-content-type-options: nosniff$'

# 4) 나머지 경로는 Spring(app) 프록시 그대로. SPA 보안 헤더가 덧붙지 않는다.
# /login 은 더 이상 폼 로그인 경로가 아니라 다른 경로처럼 Spring 으로 간다. 위 두 화면이 아닌 /auth/* 도 Spring 이다.
# 새로 SPA 로 옮긴 화면의 API(/api/search, /api/movies/*, /api/tv/*)와 접두사만 비슷한 경로(/movie, /tvshow, /search/x),
# 정확히 /admin/members 가 아닌 관리자 경로(/admin/members 로 리다이렉트하는 /admin/users 등), SPA 경로가 아닌 기록 주소(숫자가 아닌 ID, 하위 경로)와 마이페이지의 다른 하위 경로(배포 전에 연 화면의
# 중복 확인 /my-page/check-nickname 등)도 Spring 이다. /api/auth/csrf 는 CD 스모크 테스트 URL
# (DEPLOY_HEALTHCHECK_URL, docs/deploy.md)이라 반드시 Spring 까지 가야 한다(정적 파일이면 앱이 죽어도 2xx). 홈은 정확히 / 만 SPA 라 홈 섹션 API(/api/home/*),
# /index.html, 비슷한 경로(/home)는 Spring 이다.
for path in /api/people/1 /api/me /api/auth/csrf /api/auth/refresh /person /index.html \
    '/api/search?q=test' '/api/search/titles?q=test' /api/movies/1 /api/movies/1/booking-links /api/tv/1 \
    /movie /tv /tvshow /search/x /records/abc /records/1x /records/abc/edit /records/1/edit/x /records/1/delete /records/new/x /records/newer \
    /recordsx '/api/records?page=0' /api/records/1 \
    /admin /admin/ /admin/users /admin/members/1 /admin/members/1/approve /admin/membersx /api/admin/users '/api/admin/users?status=WITHDRAWN' \
    '/my-page/check-nickname?nickname=web_smoke' /my-page/records/1 /my-page/recordsx /my-page/profile/x /my-page/stats /my-pagex \
    /api/me/stats '/api/me/nickname-availability?nickname=web_smoke' \
    /api/home/spotlights /api/home/box-office /api/home/now-playing /api/home/upcoming /api/home/top-ratings \
    /api/home/recent-records /home \
    /login /auth/other /auth/login/x /login/oauth2/code/google /oauth2/authorization/naver; do
    fetch "$path" proxied
    expect_status proxied 200
    expect_body proxied "^app-stub $path\$"
    reject_header proxied '^content-security-policy:'
done
# 로그아웃 대체 경로(SPA 가 API 로그아웃에 실패하면 제출하는 폼)는 계속 Spring.
fetch /auth/logout ssr_logout POST
expect_status ssr_logout 200
expect_body ssr_logout '^app-stub /auth/logout$'
reject_header ssr_logout '^content-security-policy:'

# 4-0) 헤더·푸터 로고(/images/*)는 웹 이미지의 정적 파일(frontend/public/images)을 nginx 가 바로 준다. 저장소의 파일과 바이트가
# 같고 Spring 으로 넘어가지 않는다. 파일명에 해시가 없으므로 매번 재검증한다(no-cache + ETag/Last-Modified).
for image_file in murabel_logo.png:image/png tmdb-logo.svg:image/svg+xml; do
    name="${image_file%%:*}"
    fetch "/images/$name" image
    expect_status image 200
    expect_header image "^content-type: ${image_file#*:}"
    cmp -s "$work/image.body" "$repo_root/frontend/public/images/$name" || fail "/images/$name: body differs from frontend/public/images/$name"
    expect_not_proxied image
    expect_header image '^cache-control: no-cache$'
    expect_header image '^x-content-type-options: nosniff$'
    expect_header image "^content-security-policy: .*default-src 'self'"
    etag="$(sed -n 's/^etag: //p' "$work/image.h")"
    [[ -n "$etag" ]] || fail "/images/$name: no etag"
    fetch "/images/$name" image_revalidate GET -H "If-None-Match: $etag"
    expect_status image_revalidate 304
    fetch "/images/$name" image_head HEAD -I
    expect_status image_head 200
    expect_header image_head "^content-type: ${image_file#*:}"
    expect_not_proxied image_head
done
# 없는 파일(SPA 가 쓰지 않아 옮기지 않은 poster-fallback.svg 포함)과 디렉터리는 404 이고, Spring 으로 넘어가지 않으며 캐시 헤더가 없다.
for path in /images/web-smoke-missing.png /images/poster-fallback.svg /images/ /images/sub/murabel_logo.png; do
    fetch "$path" image_missing
    expect_status image_missing 404
    expect_not_proxied image_missing
    expect_header image_missing '^x-content-type-options: nosniff$'
    reject_header image_missing '^cache-control:'
done
expect_spa_method_not_allowed /images/murabel_logo.png POST

# 4-0-1) SPA 에 없는 주소. /api 밖의 경로에서 Spring 이 404 를 주면 nginx 가 SPA index.html 을 404 상태로 준다(SPA 가
# "페이지를 찾을 수 없어요" 화면을 그린다). Spring 의 응답 헤더·본문은 버리고 SPA 응답과 같은 보안 헤더·Cache-Control 을 붙인다.
# 스텁은 경로나 쿼리에 web-smoke-missing 이 있으면 404 를 준다.
for path in /web-smoke-missing '/web-smoke-missing?q=1' /records/abc/web-smoke-missing /my-page/web-smoke-missing \
    /admin/web-smoke-missing /apix/web-smoke-missing '/index.html?web-smoke-missing'; do
    fetch "$path" not_found
    expect_status not_found 404
    expect_header not_found '^content-type: text/html'
    expect_body not_found '<div id="root">'
    expect_not_proxied not_found
    expect_header not_found '^cache-control: no-cache$'
    expect_header not_found '^x-frame-options: sameorigin$'
    expect_header not_found '^x-content-type-options: nosniff$'
    expect_header not_found '^x-xss-protection: 0$'
    expect_header not_found '^strict-transport-security: max-age=31536000; includesubdomains$'
    expect_header not_found '^referrer-policy: strict-origin-when-cross-origin$'
    expect_header not_found "^content-security-policy: .*img-src 'self' data: https://image.tmdb.org"
done
# HEAD 는 본문 없이 같은 상태·헤더. 다른 메서드의 404 도 같은 SPA 화면(nginx 가 GET 으로 바꿔 index.html 을 준다).
fetch /web-smoke-missing not_found_head HEAD -I
expect_status not_found_head 404
expect_header not_found_head '^content-type: text/html'
expect_header not_found_head '^cache-control: no-cache$'
expect_not_proxied not_found_head
for method in POST PUT DELETE; do
    fetch /web-smoke-missing not_found_method "$method" --data 'web-smoke=1'
    expect_status not_found_method 404
    expect_body not_found_method '<div id="root">'
    expect_not_proxied not_found_method
done
# SPA 404 화면을 내주는 내부 location 은 바깥에서 직접 열리지 않는다.
fetch /.spa-not-found spa_not_found_direct
expect_status spa_not_found_direct 404
expect_not_proxied spa_not_found_direct
reject_body spa_not_found_direct '<div id="root">'
# 404 가 아닌 오류는 가로채지 않는다(Spring 응답 그대로).
for path in /web-smoke-error /records/abc/web-smoke-error; do
    fetch "$path" app_error
    expect_status app_error 500
    expect_body app_error "^app-stub-500 $path\$"
    expect_header app_error '^x-stub-method: get$'
    reject_header app_error '^content-security-policy:'
done
# /api 아래의 404 는 Spring 의 Problem JSON 그대로다. 정확히 /api 도 API 경로로 본다(Spring Security 의 /api/** 와 같다).
for path in /api/web-smoke-missing /api/auth/web-smoke-missing /api/records/web-smoke-missing; do
    fetch "$path" api_not_found
    expect_status api_not_found 404
    expect_header api_not_found '^content-type: application/problem+json'
    expect_body api_not_found '"status":404'
    expect_header api_not_found '^x-stub-method: get$'
    reject_header api_not_found '^content-security-policy:'
done
fetch '/api?web-smoke-missing' api_root_not_found
expect_status api_root_not_found 404
expect_body api_root_not_found '^app-stub-404 /api?web-smoke-missing$'
# OAuth2 경로와 로그아웃 대체 경로의 응답은 404 라도 Spring 그대로다(가로채지 않는다).
for path in /oauth2/authorization/web-smoke-missing /login/oauth2/code/web-smoke-missing; do
    fetch "$path" oauth2_not_found
    expect_status oauth2_not_found 404
    expect_body oauth2_not_found "^app-stub-404 $path\$"
    reject_header oauth2_not_found '^content-security-policy:'
done
fetch '/auth/logout?web-smoke-missing' logout_not_found POST
expect_status logout_not_found 404
expect_body logout_not_found '^app-stub-404 /auth/logout?web-smoke-missing$'
expect_header logout_not_found '^x-stub-method: post$'
reject_header logout_not_found '^content-security-policy:'

# 4-1) Spring 으로 가는 전달 헤더는 nginx 가 정한 값이다. 클라이언트가 보낸 X-Forwarded-*·Forwarded 는 넘어가지 않는다.
# 프록시하는 location(/api/auth/login|signup|social-signup·/api/me/withdrawal, /api/auth/refresh, /)이 같은 snippet 을 쓰는지(location / 는 /api/me 로 본다.
# 정확히 / 는 SPA 홈이다. location / 의 POST 는 위 1-0-4 에서 본다) 함께 본다(GET 은 인증 존이 세지 않는다).
spoofed=(-H 'X-Forwarded-Host: other.example' -H 'X-Forwarded-Proto: http' -H 'X-Forwarded-For: 192.0.2.10'
    -H 'X-Real-IP: 192.0.2.10'
    -H 'X-Forwarded-Port: 8443' -H 'X-Forwarded-Prefix: /prefix' -H 'X-Forwarded-Ssl: off'
    -H 'Forwarded: for=192.0.2.10;host=other.example;proto=http')
for path in /api/me /api/auth/login /api/auth/social-signup /api/me/withdrawal /api/auth/refresh; do
    fetch "$path" forwarded GET "${spoofed[@]}"
    expect_status forwarded 200
    expect_body forwarded "^app-stub $path\$"
    # Host 가 server_name 이 아니면(여기서는 127.0.0.1) 대표 도메인으로 고정한다.
    expect_header forwarded '^x-stub-forwarded-host: mu-ra-bel.com$'
    expect_header forwarded '^x-stub-forwarded-proto: https$'
    # 클라이언트가 보낸 목록을 이어 붙이지 않고 nginx 가 본 주소 하나만 넘긴다.
    expect_header forwarded '^x-stub-forwarded-for: [0-9a-f.:]*$'
    expect_header forwarded '^x-stub-real-ip: [0-9a-f.:]*$'
    reject_header forwarded '192.0.2.10'
    reject_header forwarded '^x-stub-forwarded-port:'
    reject_header forwarded '^x-stub-forwarded-prefix:'
    reject_header forwarded '^x-stub-forwarded-ssl:'
    reject_header forwarded '^x-stub-forwarded:'
done
# server_name 의 도메인은 X-Forwarded-Host 로 그대로 넘긴다. Host 는 어떤 값이든 요청의 Host 그대로 넘긴다.
for host in mu-ra-bel.com www.mu-ra-bel.com; do
    fetch /api/me forwarded_host GET -H "Host: $host" -H 'X-Forwarded-Host: other.example'
    expect_status forwarded_host 200
    expect_header forwarded_host "^x-stub-forwarded-host: $host\$"
    expect_header forwarded_host "^x-stub-host: $host\$"
done
fetch /api/me forwarded_host GET -H 'Host: other.example'
expect_status forwarded_host 200
expect_header forwarded_host '^x-stub-host: other.example$'
expect_header forwarded_host '^x-stub-forwarded-host: mu-ra-bel.com$'


# 5) 인증 POST 레이트리밋. 상태 코드를 공백으로 이어 붙여 돌려준다. $1 경로, $2 횟수, 나머지는 curl 에 그대로 넘긴다.
post_codes() {
    local codes=""
    for _ in $(seq 1 "$2"); do
        pace
        codes+="$(curl -ks -X POST "${@:3}" -o /dev/null -w '%{http_code}' "$base$1") " || fail "POST $1: request failed"
    done
    echo "$codes"
}
# auth_post(5r/m, burst 5): 처음 요청은 Spring 으로 가고, 한도를 넘으면 429.
codes="$(post_codes /api/auth/login 8)"
[[ "$codes" == 200* ]] || fail "POST /api/auth/login: first status not 200 ($codes)"
[[ "$codes" == *429* ]] || fail "POST /api/auth/login: no 429 within 8 requests ($codes)"
# 회원가입 API 는 로그인과 같은 auth_post 존(IP 당 합산)이라 이미 소진돼 있다.
codes="$(post_codes /api/auth/signup 1)"
[[ "$codes" == "429 " ]] || fail "POST /api/auth/signup: want 429 from shared auth_post zone ($codes)"
# 소셜 첫 가입과 회원 탈퇴(비밀번호 확인)도 같은 auth_post 존이다. 429 본문의 instance 는 그 경로다.
for path in /api/auth/social-signup /api/me/withdrawal; do
    fetch "$path" limited_shared POST
    expect_status limited_shared 429
    expect_header limited_shared '^content-type: application/problem+json'
    expect_body limited_shared "\"instance\":\"$path\""
done
# 토큰 재발급은 리프레시 쿠키가 실린 POST 만 센다(auth_refresh_session). 쿠키 없는 재발급(비로그인 방문자의 확인)은
# 같은 횟수를 보내도 재발급 한도에 걸리지 않는다.
codes="$(post_codes /api/auth/refresh 14)"
[[ "$codes" != *429* ]] || fail "POST /api/auth/refresh without cookie: must not be rate limited ($codes)"
# 쿠키가 있으면 별도 존(30r/m, burst 10)이라 로그인 한도와 무관하게 통과하다가, 한도를 넘으면 429.
codes="$(post_codes /api/auth/refresh 14 "${refresh_cookie[@]}")"
[[ "$codes" == 200* ]] || fail "POST /api/auth/refresh with cookie: first status not 200 ($codes)"
[[ "$codes" == *429* ]] || fail "POST /api/auth/refresh with cookie: no 429 within 14 requests ($codes)"
# 아래 단언은 존이 얼마나 비었는지(시간)에 기대지 않는다. 세지 않는 요청은 몇 번을 보내도 429 가 없고,
# 세는 요청은 존이 비어 있어도 14회 안에 반드시 429 가 난다(burst 10 + 분당 30).
# 재발급 존이 소진된 뒤에도 쿠키 없는 재발급과 값이 빈 리프레시 쿠키는 세지 않는다.
codes="$(post_codes /api/auth/refresh 14)"
[[ "$codes" != *429* ]] || fail "POST /api/auth/refresh without cookie after limit: must not be rate limited ($codes)"
codes="$(post_codes /api/auth/refresh 14 -b 'REFRESH_TOKEN=')"
[[ "$codes" != *429* ]] || fail "POST /api/auth/refresh with empty cookie: must not be counted ($codes)"
# 쿠키 이름은 대소문자 구분 없이 센다. 빈 값의 다른 대소문자 쿠키를 앞에 두어도, 소문자 이름만 보내도 센다.
codes="$(post_codes /api/auth/refresh 14 -b 'refresh_token=; REFRESH_TOKEN=web-smoke')"
[[ "$codes" == *429* ]] || fail "POST /api/auth/refresh with mixed-case cookies: must be counted ($codes)"
codes="$(post_codes /api/auth/refresh 14 -b 'refresh_token=web-smoke')"
[[ "$codes" == *429* ]] || fail "POST /api/auth/refresh with lower-case cookie name: must be counted ($codes)"
# 이름과 = 사이, = 와 값 사이에 공백이 있어도 센다. 공백뿐인 값과 이름이 다른 쿠키(접두사가 붙은 이름)는 세지 않는다.
codes="$(post_codes /api/auth/refresh 14 -H 'Cookie: theme=dark; REFRESH_TOKEN = web-smoke')"
[[ "$codes" == *429* ]] || fail "POST /api/auth/refresh with spaces around '=': must be counted ($codes)"
codes="$(post_codes /api/auth/refresh 14 -H 'Cookie: REFRESH_TOKEN=  ; theme=dark')"
[[ "$codes" != *429* ]] || fail "POST /api/auth/refresh with blank cookie value: must not be counted ($codes)"
codes="$(post_codes /api/auth/refresh 14 -H 'Cookie: X_REFRESH_TOKEN=web-smoke')"
[[ "$codes" != *429* ]] || fail "POST /api/auth/refresh with other cookie name: must not be counted ($codes)"

# 6) API 경로의 429 는 Problem JSON(code RATE_LIMITED). instance 는 요청 URI 를 반사하지 않고 정해진 값이다.
# 앞 단계가 길어 auth_post 존도 조금씩 비었을 수 있으므로, 429 가 날 때까지(최대 8회) 보낸 뒤 그 응답을 본다.
for _ in $(seq 1 8); do
    fetch /api/auth/login limited_api POST
    [[ "$(cat "$work/limited_api.status")" == 429 ]] && break
done
expect_status limited_api 429
expect_header limited_api '^content-type: application/problem+json'
expect_body limited_api '"code":"RATE_LIMITED"'
expect_body limited_api '"status":429'
expect_body limited_api '"instance":"/api/auth/login"'
# 재발급 존은 초당 0.5 씩 비므로, 429 가 날 때까지(최대 14회) 보낸 뒤 그 응답을 본다.
for _ in $(seq 1 14); do
    fetch /api/auth/refresh limited_refresh POST "${refresh_cookie[@]}"
    [[ "$(cat "$work/limited_refresh.status")" == 429 ]] && break
done
expect_status limited_refresh 429
expect_body limited_refresh '"instance":"/api/auth/refresh"'
# 폼 로그인 경로(/login)는 없앴으므로 auth_post 존이 소진돼도 제한받지 않고 Spring 으로 간다.
fetch /login former_form POST
expect_status former_form 200
expect_body former_form '^app-stub /login$'

echo "web smoke test passed: $image"
