#!/usr/bin/env bash
# 운영 서버에서 실행하는 배포 스크립트. CD 워크플로가 SSH 의 stdin 으로 흘려 보낸다(bash -s).
# 서버에서 직접 실행할 때(수동 배포·롤백)는 작업 트리가 옛 커밋일 수 있으므로 master 의 최신 스크립트를 쓴다:
#   git fetch origin && git show origin/master:scripts/deploy.sh | bash -s -- <커밋 SHA> "$(pwd)"
#
# 1) GHCR 에서 해당 커밋의 앱 이미지와 웹 이미지(nginx + SPA)를 먼저 받는다. 없으면 서버를 건드리지 않고 멈춘다.
#    웹 이미지는 배포 커밋의 docker-compose.yml 이 참조할 때만 받는다(아래 "롤백 호환").
# 2) checkout 전에 배포 커밋의 nginx 설정을 임시 디렉터리에 풀어, 그 커밋이 쓸 nginx 이미지로 nginx -t 를 돌린다.
#    실패하면 서버를 건드리지 않고 멈춘다.
# 3) 저장소를 배포 커밋으로 맞추고 정의가 바뀐 서비스만 다시 만든다. 서버에서 빌드하지 않는다.
# 4) nginx 를 확인한 뒤에만 로컬 :latest 를 배포한 이미지로 옮긴다.
#
# 롤백 호환: CD 는 롤백(workflow_dispatch)할 때도 항상 master 의 이 스크립트를 실행한다. 웹 이미지 도입 전 커밋은
# GHCR 에 웹 이미지가 없고 compose 도 nginx:stable 을 쓰므로, 웹 이미지가 필요한지는 이 스크립트가 아니라
# 배포 커밋의 docker-compose.yml 로 판단한다. 그래서 어느 커밋으로 롤백해도 그 커밋이 쓰는 이미지만 받는다.
#
# 본문 전체를 main 함수로 감싼다. bash -s 는 스크립트를 stdin 에서 읽으면서 실행하므로,
# stdin 을 읽는 명령이 나머지 줄을 삼키지 않도록 함수 정의를 끝까지 읽은 뒤에 실행해야 한다.
set -euo pipefail

IMAGE="ghcr.io/potatocompletion/movierecord"
WEB_IMAGE="ghcr.io/potatocompletion/movierecord-web"
# 웹 이미지 도입 전 커밋의 compose 는 모두 nginx 서비스에 nginx:stable 을 쓴다. 배포 커밋의 compose 에서
# nginx 이미지를 읽지 못하거나(형식 변화) 변수 치환이 든 값이면 이 값으로 검증한다.
LEGACY_NGINX_IMAGE="nginx:stable"
# 이보다 오래전에 "빌드된" 미사용 이미지는 지운다(받은 시각이 아니라 이미지 created 기준이라, retag 로 재사용된 이미지는
# 받은 지 얼마 안 됐어도 지워질 수 있다). 롤백 시 GHCR 에서 다시 받는다.
KEEP_IMAGES_FOR="168h"
NGINX_READY_ATTEMPTS=15     # 새로 만든 nginx 컨테이너가 설정을 읽을 때까지 기다리는 횟수
NGINX_READY_INTERVAL=2      # 초
# nginx 컨테이너 안의 pid 파일 경로. nginx 는 설정을 읽고 포트를 연 뒤에 pid 파일을 쓴다. 파일의 pid 가 살아 있으면(kill -0)
# 마스터 프로세스가 실제로 떠 있는 것이다. 이 스크립트는 롤백 때도 master 버전으로 돌므로 두 경로를 모두 본다.
#   /tmp/nginx.pid: 비root 웹 이미지(frontend/Dockerfile 이 nginx.conf 의 pid 를 바꾼다. root 만 /run 에 쓸 수 있다)
#   /run/nginx.pid: 그 이전의 웹 이미지와 웹 이미지 이전 커밋의 nginx:stable(nginx.org 패키지 nginx.conf 의 "pid /run/nginx.pid;")
# 한 컨테이너에는 둘 중 하나만 생긴다.
NGINX_PID_FILES=(/tmp/nginx.pid /run/nginx.pid)

PRECHECK_DIR=""
cleanup() {
    if [[ -n "$PRECHECK_DIR" ]]; then rm -rf "$PRECHECK_DIR"; fi
}
trap cleanup EXIT

# 배포 커밋의 docker-compose.yml(첫 번째 인자로 받은 내용)이 웹 이미지를 쓰는지. 주석 줄은 보지 않는다.
compose_uses_web_image() {
    grep -Eq "^[[:space:]]*image:[[:space:]]*[\"']?${WEB_IMAGE//./\\.}:" <<< "$1"
}

# 배포 커밋의 docker-compose.yml 에서 nginx 서비스의 image 값을 읽는다(services 아래 2칸 들여쓴 nginx: 블록).
compose_nginx_image() {
    awk '
        /^  nginx:[[:space:]]*\r?$/ { svc = 1; next }
        svc && /^  [^[:space:]#]/ { exit }
        svc && /^[[:space:]]+image:/ {
            sub(/^[[:space:]]+image:[[:space:]]*/, ""); sub(/\r$/, ""); gsub(/["\047]/, ""); print; exit
        }
    ' <<< "$1"
}

# 배포 커밋이 쓸 nginx 이미지와 그 커밋의 설정으로 nginx -t 를 돌린다. 작업 트리·실행 중인 컨테이너는 건드리지 않는다.
# CI 의 nginx-config 잡과 같은 방식이다. 네트워크 없이 app 을 127.0.0.1 로 해석시키므로 app 컨테이너가
# 없거나 멈춰 있어도(최초 배포, 장애 중 롤백) 검증할 수 있다. compose 를 거치지 않아 awslogs 로그도 남기지 않는다.
# 아래 -v 목록은 docker-compose.yml 의 nginx volumes 와 같아야 한다(소스 경로·컨테이너 경로 모두).
# 한쪽을 바꾸면 다른 쪽도 바꾼다. CI compose-config 잡이 scripts/ci/check-nginx-mounts.sh 로 둘을 비교한다.
precheck_nginx_config() {
    local image_tag="$1" repo_root="$2" nginx_image="$3"

    PRECHECK_DIR="$(mktemp -d)"
    git archive "$image_tag" nginx < /dev/null | tar -x -C "$PRECHECK_DIR"

    local mounts=(-v "$PRECHECK_DIR/nginx/default.conf:/etc/nginx/conf.d/default.conf:ro")
    # include 파일 디렉터리는 웹 이미지 도입 뒤 커밋에만 있다.
    if [[ -d "$PRECHECK_DIR/nginx/snippets" ]]; then
        mounts+=(-v "$PRECHECK_DIR/nginx/snippets:/etc/nginx/snippets:ro")
    fi
    mounts+=(-v "$repo_root/docker/certbot/conf:/etc/letsencrypt:ro")
    mounts+=(-v "$repo_root/docker/certbot/www:/var/www/certbot:ro")

    echo "checking nginx config at ${image_tag:0:7} with $nginx_image"
    docker run --rm --network none --add-host app:127.0.0.1 "${mounts[@]}" \
        "$nginx_image" nginx -t < /dev/null
}

# up 으로 nginx 컨테이너가 새로 만들어졌으면 이미 새 app 을 보고 떴으므로 reload 하지 않고 기동만 확인한다.
# (막 뜬 nginx 는 pid 파일이 아직 없어 reload 가 실패할 수 있다.) 기동 확인은 pid 파일의 프로세스가 살아 있는지(마스터가 실제로 떴는지)와
# nginx -t(마운트된 설정이 유효한지)를 함께 본다. 그대로면 app 의 IP 를 다시 읽도록 검증 후 reload 한다.
verify_nginx() {
    local before_id="$1" after_id="$2"

    if [[ -n "$after_id" && "$before_id" == "$after_id" ]]; then
        docker compose exec -T nginx nginx -t < /dev/null
        docker compose exec -T nginx nginx -s reload < /dev/null
        return
    fi

    local attempt
    for ((attempt = 1; attempt <= NGINX_READY_ATTEMPTS; attempt++)); do
        # 있는 pid 파일을 고른다(둘 다 없으면 마지막 경로의 cat 이 실패한다).
        if docker compose exec -T nginx sh -c \
            'for f in "$@"; do [ -f "$f" ] && break; done; p=$(cat "$f") && kill -0 "$p" && nginx -t' \
            sh "${NGINX_PID_FILES[@]}" < /dev/null > /dev/null 2>&1; then
            echo "new nginx container is up (attempt $attempt)"
            return
        fi
        if ((attempt < NGINX_READY_ATTEMPTS)); then sleep "$NGINX_READY_INTERVAL"; fi
    done
    echo "new nginx container did not become ready in $((NGINX_READY_ATTEMPTS * NGINX_READY_INTERVAL))s" \
        "(no live process in ${NGINX_PID_FILES[*]} or nginx -t failed);" \
        "check: docker compose ps nginx, docker logs movierecord-nginx" >&2
    return 1
}

main() {
    local image_tag="${1:?usage: deploy.sh <commit-sha> <repo-path>}"
    local deploy_path="${2:?usage: deploy.sh <commit-sha> <repo-path>}"

    if [[ ! "$image_tag" =~ ^[0-9a-f]{40}$ ]]; then
        echo "invalid image tag: must be a 40-character commit SHA" >&2
        exit 1
    fi

    cd "$deploy_path"

    # CD 도입 이전 커밋이나 빌드되지 않은 SHA 는 이미지가 없으므로 여기서 멈춘다.
    docker pull --quiet "$IMAGE:$image_tag" < /dev/null

    # fetch 는 원격 참조만 갱신하고 작업 트리와 실행 중인 컨테이너는 건드리지 않는다.
    git fetch --quiet origin < /dev/null

    # 배포 커밋의 compose 를 checkout 전에 읽어 웹 이미지가 필요한지 정한다. 파이프(| grep -q) 대신 변수에 담는다.
    # pipefail 에서 grep -q 가 먼저 끝나면 git show 가 SIGPIPE 로 실패해 판단이 뒤집힐 수 있기 때문이다.
    local target_compose nginx_image uses_web=false
    target_compose="$(git show "$image_tag:docker-compose.yml" < /dev/null)"
    if compose_uses_web_image "$target_compose"; then
        uses_web=true
        nginx_image="$WEB_IMAGE:$image_tag"
        # 웹 이미지 도입 뒤 커밋인데 이미지가 없으면(빌드 실패 등) 여기서 멈춘다.
        docker pull --quiet "$nginx_image" < /dev/null
    else
        nginx_image="$(compose_nginx_image "$target_compose")"
        if [[ -z "$nginx_image" || "$nginx_image" == *'$'* ]]; then nginx_image="$LEGACY_NGINX_IMAGE"; fi
        echo "docker-compose.yml at ${image_tag:0:7} does not use $WEB_IMAGE; nginx runs $nginx_image (pre-web commit)"
    fi

    # 마운트 경로는 절대 경로여야 하므로 cd 한 뒤의 $PWD 를 넘긴다.
    precheck_nginx_config "$image_tag" "$PWD" "$nginx_image"

    # 서버에서 직접 고친 추적 파일이 두 커밋 사이에서 바뀌었다면 checkout 이 실패해 배포가 멈춘다.
    git checkout --quiet --detach "$image_tag" < /dev/null
    echo "checked out $(git log --format='%h %s' -1)"

    export IMAGE_TAG="$image_tag"
    local nginx_before nginx_after
    nginx_before="$(docker compose ps -q nginx < /dev/null)"
    docker compose up -d --no-build < /dev/null
    nginx_after="$(docker compose ps -q nginx < /dev/null)"

    verify_nginx "$nginx_before" "$nginx_after"

    # 확인까지 끝난 뒤에만 로컬 latest 를 배포한 이미지로 맞춘다. IMAGE_TAG 없이 compose 를 실행해도 같은 이미지를 쓴다.
    docker tag "$IMAGE:$image_tag" "$IMAGE:latest" < /dev/null
    if [[ "$uses_web" == true ]]; then
        docker tag "$WEB_IMAGE:$image_tag" "$WEB_IMAGE:latest" < /dev/null
    fi

    docker image prune -af --filter "until=$KEEP_IMAGES_FOR" < /dev/null > /dev/null
    echo "deployed $IMAGE:$image_tag"
    echo "deployed nginx image $nginx_image"
}

main "$@"
