#!/usr/bin/env bash
# CD(build-push)가 앱·웹 이미지를 각각 빌드할지, 기준 커밋의 이미지를 새 SHA 태그로 복사(retag)할지 정한다.
#   bash scripts/ci/plan-images.sh <배포 커밋 SHA>  >> "$GITHUB_OUTPUT"
# 필요한 환경변수: IMAGE(앱 이미지 이름), WEB_IMAGE(웹 이미지 이름). 레지스트리 조회에 docker buildx 를 쓴다.
#
# 출력(stdout, GITHUB_OUTPUT 형식):
#   app_action=build|retag   app_base=<기준 커밋 SHA, build 면 비어 있을 수 있음>
#   web_action=build|retag   web_base=<...>
# 판단 근거는 stderr 와 (있으면) GITHUB_STEP_SUMMARY 에 남긴다.
#
# 기준 커밋: 배포 커밋의 first-parent 조상 중 GHCR 에 그 이미지의 SHA 태그가 있는 가장 가까운 커밋(이미지마다 따로 찾는다).
# - 중간 커밋의 CD 가 건너뛰어졌거나(master HEAD 검사), 실패했거나, 아직 CD 도입 전이면 그 커밋에는 태그가 없으므로 더 올라간다.
# - 기준 커밋과 배포 커밋의 트리를 이미지 입력 경로로 직접 비교한다(git diff A B). 그 사이 커밋 이력과 무관하게
#   "기준 이미지를 만든 입력 == 배포 커밋의 입력"일 때만 retag 하므로, 중간 커밋이 몇 개 빠져도 변경이 누락되지 않는다.
# - 태그를 찾지 못하거나(조회 실패 포함) 입력이 바뀌었으면 build 한다. 판단이 애매하면 항상 빌드 쪽으로 떨어진다.
set -euo pipefail

# 각 이미지의 빌드 입력. CD 의 docker/build-push-action 설정(context, build-contexts)과 같아야 한다.
#   앱: context backend/ + named context api=api/  (backend/Dockerfile, backend/.dockerignore 포함)
#   웹: context frontend/ + named context api=api/ (frontend/Dockerfile, frontend/nginx.conf 포함)
# nginx/ 운영 설정과 docker-compose.yml 은 이미지에 들어가지 않고 서버에서 마운트·사용하므로 입력이 아니다.
APP_INPUTS=(backend api)
WEB_INPUTS=(frontend api)
# 기준 커밋을 찾아 올라갈 first-parent 조상 수. 넘으면 빌드한다(레지스트리 조회가 이 수만큼 늘어난다).
MAX_ANCESTORS="${PLAN_MAX_ANCESTORS:-20}"
CHANGED_FILES_SHOWN=20

log() { echo "$*" >&2; }

summary() {
    if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then echo "$*" >> "$GITHUB_STEP_SUMMARY"; fi
}

image_exists() {
    docker buildx imagetools inspect "$1" > /dev/null 2>&1
}

# plan_image <출력 접두어> <이미지 이름> <입력 경로...>
plan_image() {
    local key="$1" image="$2"
    shift 2
    local inputs=("$@")
    local base="" candidate action reason

    while read -r candidate; do
        if image_exists "$image:$candidate"; then
            base="$candidate"
            break
        fi
    done < <(git rev-list --first-parent --skip=1 --max-count="$MAX_ANCESTORS" "$HEAD_SHA")

    if [[ -z "$base" ]]; then
        action=build
        reason="no $image:<sha> tag among the last $MAX_ANCESTORS first-parent ancestors"
    elif git diff --quiet "$base" "$HEAD_SHA" -- "${inputs[@]}"; then
        action=retag
        reason="inputs (${inputs[*]}) unchanged since ${base:0:7}"
    else
        action=build
        reason="inputs (${inputs[*]}) changed since ${base:0:7}"
    fi

    log "$key: $action ($reason)"
    if [[ "$action" == build && -n "$base" ]]; then
        # head 대신 sed 로 자른다. head 가 먼저 끝나면 git 이 SIGPIPE 로 실패하고 pipefail 때문에 스크립트가 멈춘다.
        git diff --name-only "$base" "$HEAD_SHA" -- "${inputs[@]}" | sed -n "1,${CHANGED_FILES_SHOWN}s/^/  /p" >&2
    fi
    summary "| $key | \`$image\` | $action | ${base:+\`${base:0:7}\`} | $reason |"

    echo "${key}_action=$action"
    echo "${key}_base=$base"
}

main() {
    HEAD_SHA="${1:?usage: plan-images.sh <commit-sha>}"
    : "${IMAGE:?IMAGE is required}" "${WEB_IMAGE:?WEB_IMAGE is required}"
    if [[ ! "$HEAD_SHA" =~ ^[0-9a-f]{40}$ ]]; then
        log "invalid commit SHA: must be 40 lowercase hex characters"
        exit 1
    fi
    if [[ ! "$MAX_ANCESTORS" =~ ^[0-9]+$ ]]; then
        log "PLAN_MAX_ANCESTORS must be a non-negative integer"
        exit 1
    fi
    git rev-parse --verify --quiet "$HEAD_SHA^{commit}" > /dev/null || {
        log "commit $HEAD_SHA is not in the local clone (checkout needs fetch-depth: 0)"
        exit 1
    }

    summary "### Image plan for \`${HEAD_SHA:0:7}\`"
    summary ""
    summary "| image | name | action | base | reason |"
    summary "|---|---|---|---|---|"
    plan_image app "$IMAGE" "${APP_INPUTS[@]}"
    plan_image web "$WEB_IMAGE" "${WEB_INPUTS[@]}"
}

main "$@"
