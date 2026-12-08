#!/usr/bin/env bash
# 운영 서버에서 실행하는 배포 스크립트. CD 워크플로가 SSH 의 stdin 으로 흘려 보낸다(bash -s).
# 서버에서 직접 실행해도 된다(수동 배포·롤백): bash scripts/deploy.sh <커밋 SHA> <저장소 경로>
#
# 1) GHCR 에서 해당 커밋의 앱 이미지를 먼저 받는다. 없으면 서버를 건드리지 않고 멈춘다.
# 2) 저장소를 배포 커밋으로 맞춰 compose·nginx 설정을 이미지와 같은 버전으로 둔다.
# 3) 정의가 바뀐 서비스만 다시 만든다(보통 app 하나). 서버에서 빌드하지 않는다.
#
# 본문 전체를 main 함수로 감싼다. bash -s 는 스크립트를 stdin 에서 읽으면서 실행하므로,
# stdin 을 읽는 명령이 나머지 줄을 삼키지 않도록 함수 정의를 끝까지 읽은 뒤에 실행해야 한다.
set -euo pipefail

IMAGE="ghcr.io/potatocompletion/movierecord"
KEEP_IMAGES_FOR="168h"   # 이보다 오래된 미사용 이미지는 지운다. 롤백 시 GHCR 에서 다시 받는다.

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

    # 서버에서 직접 고친 추적 파일이 두 커밋 사이에서 바뀌었다면 checkout 이 실패해 배포가 멈춘다.
    git fetch --quiet origin < /dev/null
    git checkout --quiet --detach "$image_tag" < /dev/null
    echo "checked out $(git log --format='%h %s' -1)"

    export IMAGE_TAG="$image_tag"
    # 로컬 latest 를 배포한 이미지로 맞춰 둔다. IMAGE_TAG 없이 compose 를 실행해도 같은 이미지를 쓴다.
    docker tag "$IMAGE:$image_tag" "$IMAGE:latest"
    docker compose up -d --no-build < /dev/null

    # nginx 는 기동 시 app 의 IP 를 고정해 두므로, app 이 새로 만들어지면 다시 읽혀야 한다.
    # 마운트된 nginx 설정이 바뀌었을 수도 있으므로 먼저 검증한다.
    docker compose exec -T nginx nginx -t < /dev/null
    docker compose exec -T nginx nginx -s reload < /dev/null

    docker image prune -af --filter "until=$KEEP_IMAGES_FOR" < /dev/null > /dev/null
    echo "deployed $IMAGE:$image_tag"
}

main "$@"
