#!/usr/bin/env bash
# 운영 서버에서 실행하는 배포 스크립트. CD 워크플로가 SSH 의 stdin 으로 흘려 보낸다(bash -s).
# 서버에서 직접 실행해도 된다(수동 배포·롤백): bash scripts/deploy.sh <커밋 SHA> <저장소 경로>
#
# 1) GHCR 에서 해당 커밋의 앱 이미지와 웹 이미지(nginx + SPA)를 먼저 받는다. 없으면 서버를 건드리지 않고 멈춘다.
#    웹 이미지는 배포 커밋의 docker-compose.yml 이 참조할 때만 받는다(아래 "롤백 호환").
# 2) 저장소를 배포 커밋으로 맞춰 compose·nginx 설정을 이미지와 같은 버전으로 둔다.
# 3) 바뀔 nginx 컨테이너로 설정을 먼저 검증한 뒤, 정의가 바뀐 서비스만 다시 만든다. 서버에서 빌드하지 않는다.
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
KEEP_IMAGES_FOR="168h"   # 이보다 오래된 미사용 이미지는 지운다. 롤백 시 GHCR 에서 다시 받는다.

# 배포 커밋의 docker-compose.yml(첫 번째 인자로 받은 내용)이 웹 이미지를 쓰는지. 주석 줄은 보지 않는다.
compose_uses_web_image() {
    grep -Eq "^[[:space:]]*image:[[:space:]]*[\"']?${WEB_IMAGE//./\\.}:" <<< "$1"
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
    local target_compose uses_web=false
    target_compose="$(git show "$image_tag:docker-compose.yml" < /dev/null)"
    if compose_uses_web_image "$target_compose"; then
        uses_web=true
        # 웹 이미지 도입 뒤 커밋인데 이미지가 없으면(빌드 실패 등) 여기서 멈춘다.
        docker pull --quiet "$WEB_IMAGE:$image_tag" < /dev/null
    else
        echo "docker-compose.yml at ${image_tag:0:7} does not use $WEB_IMAGE; skipping web image (pre-web commit)"
    fi

    # 서버에서 직접 고친 추적 파일이 두 커밋 사이에서 바뀌었다면 checkout 이 실패해 배포가 멈춘다.
    git checkout --quiet --detach "$image_tag" < /dev/null
    echo "checked out $(git log --format='%h %s' -1)"

    export IMAGE_TAG="$image_tag"
    # 로컬 latest 를 배포한 이미지로 맞춰 둔다. IMAGE_TAG 없이 compose 를 실행해도 같은 이미지를 쓴다.
    docker tag "$IMAGE:$image_tag" "$IMAGE:latest"
    if [[ "$uses_web" == true ]]; then
        docker tag "$WEB_IMAGE:$image_tag" "$WEB_IMAGE:latest"
    fi

    # nginx 서비스의 이미지 태그가 커밋마다 바뀌므로 compose up 은 nginx 컨테이너도 새로 만든다.
    # 새 컨테이너가 설정 오류로 뜨지 못하면 사이트 전체가 내려가므로, 바꾸기 전에 같은 이미지·마운트의
    # 일회용 컨테이너로 먼저 검증한다(실행 중인 app 이 같은 네트워크에 있어 upstream 이름도 해석된다).
    docker compose run --rm --no-deps -T nginx nginx -t < /dev/null

    docker compose up -d --no-build < /dev/null

    # nginx 는 기동 시 app 의 IP 를 고정해 두므로, app 만 새로 만들어졌다면 다시 읽혀야 한다.
    # nginx 컨테이너가 새로 만들어졌어도 같은 순서로 검증·reload 해서 정상 기동을 확인한다.
    docker compose exec -T nginx nginx -t < /dev/null
    docker compose exec -T nginx nginx -s reload < /dev/null

    docker image prune -af --filter "until=$KEEP_IMAGES_FOR" < /dev/null > /dev/null
    echo "deployed $IMAGE:$image_tag"
    if [[ "$uses_web" == true ]]; then
        echo "deployed $WEB_IMAGE:$image_tag"
    fi
}

main "$@"
