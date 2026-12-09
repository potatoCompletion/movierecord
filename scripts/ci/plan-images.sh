#!/usr/bin/env bash
# CD(build-push)가 앱·웹 이미지를 각각 빌드할지(build), 기준 커밋의 이미지를 새 SHA 태그로 복사할지(retag),
# 이미 있는 SHA 태그를 그대로 둘지(keep) 정한다.
#   bash scripts/ci/plan-images.sh <배포 커밋 SHA>
# 필요한 환경변수: IMAGE(앱 이미지 이름), WEB_IMAGE(웹 이미지 이름). 레지스트리 조회에 docker buildx, 시각 계산에 jq·GNU date 를 쓴다.
# 선택 환경변수: PLAN_FORCE_BUILD=1 이면 두 이미지 모두 무조건 build(keep 보다 우선). PLAN_MAX_ANCESTORS(기본 20).
#
# 출력(GITHUB_OUTPUT 이 있으면 그 파일, 없으면 stdout. key=value 형식):
#   app_action=build|retag|keep   app_base=<기준 커밋 SHA, retag 일 때만 의미 있음>
#   web_action=build|retag|keep   web_base=<...>
# 판단 근거는 stderr 와 (있으면) GITHUB_STEP_SUMMARY 에 남긴다. ::warning:: 은 stdout 으로 나가므로 출력을 stdout 으로
# 받아 GITHUB_OUTPUT 에 붙이면 안 된다(그래서 스크립트가 GITHUB_OUTPUT 에 직접 쓴다).
#
# 판단 순서(이미지마다):
# 1. PLAN_FORCE_BUILD=1 이면 build.
# 2. 배포 커밋의 SHA 태그가 이미 GHCR 에 있으면 keep. CD 를 다시 실행(Re-run)해도 이미 배포에 쓴 태그의 digest 를 바꾸지 않는다.
# 3. 기준 커밋: first-parent 조상 중 GHCR 에 그 이미지의 SHA 태그가 있는 가장 가까운 커밋.
#    중간 커밋의 CD 가 건너뛰어졌거나(master HEAD 검사), 실패했거나, 아직 CD 도입 전이면 그 커밋에는 태그가 없으므로 더 올라간다.
#    없으면 build.
# 4. 기준 커밋과 배포 커밋의 트리를 이미지 입력 경로로 직접 비교한다(git diff A B). 바뀌었으면 build.
#    그 사이 커밋 이력과 무관하게 "기준 이미지를 만든 입력 == 배포 커밋의 입력"일 때만 retag 하므로 중간 커밋이 몇 개 빠져도
#    변경이 누락되지 않는다.
# 5. 기준 이미지의 빌드 시각이 MAX_BASE_AGE_DAYS 를 넘었거나 읽지 못하면 build. 베이스 이미지(nginx:stable 등) 패치를 들이기 위해서다.
# 6. 그 밖에는 retag.
# 레지스트리 조회가 "태그 없음"이 아닌 이유로 실패하면 ::warning:: 을 남기고 "태그 없음"으로 본다. 판단이 애매하면 늘 build 쪽이다.
set -euo pipefail

# 각 이미지의 빌드 입력. CD 의 docker/build-push-action 설정(context, build-contexts)과 같아야 한다.
#   앱: context backend/ + named context api=api/  (backend/Dockerfile, backend/.dockerignore 포함)
#       + 루트 .gitattributes(checkout 할 때 backend/gradlew 의 줄 끝을 정한다)
#   웹: context frontend/ + named context api=api/ (frontend/Dockerfile, frontend/nginx.conf 포함)
#   둘 다: .github/workflows/cd.yml(빌드 설정이 바뀌면 retag 로 묻히지 않게 다시 빌드한다)
# nginx/ 운영 설정과 docker-compose.yml 은 이미지에 들어가지 않고 서버에서 마운트·사용하므로 입력이 아니다.
APP_INPUTS=(backend api .gitattributes .github/workflows/cd.yml)
WEB_INPUTS=(frontend api .github/workflows/cd.yml)
# 기준 커밋을 찾아 올라갈 first-parent 조상 수. 넘으면 빌드한다(레지스트리 조회가 이 수만큼 늘어난다).
MAX_ANCESTORS="${PLAN_MAX_ANCESTORS:-20}"
# 기준 이미지가 이보다 오래전에 빌드됐으면 retag 하지 않고 다시 빌드한다(베이스 이미지 패치 반영 상한).
MAX_BASE_AGE_DAYS=14
# 이미지 config 의 created 를 읽을 플랫폼. 운영 서버(t4g)와 CD 빌드 플랫폼이 linux/arm64 다.
TARGET_PLATFORM="linux/arm64"
CHANGED_FILES_SHOWN=20

log() { echo "$*" >&2; }

emit() { echo "$*" >> "${GITHUB_OUTPUT:-/dev/stdout}"; }

summary() {
    if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then echo "$*" >> "$GITHUB_STEP_SUMMARY"; fi
}

# tag_exists <ref>: 있으면 0, 없으면 1. "태그 없음"이 아닌 오류(인증, 레지스트리 장애 등)는 경고를 남기고 1.
tag_exists() {
    local ref="$1" err
    if err="$(docker buildx imagetools inspect --raw "$ref" 2>&1 > /dev/null)"; then
        return 0
    fi
    if ! grep -Eqi 'not found|manifest[ _]unknown' <<< "$err"; then
        echo "::warning::registry lookup failed for $ref (treated as missing): $(tr '\n' ' ' <<< "$err" | cut -c1-300)"
    fi
    return 1
}

# image_created_epoch <ref>: 이미지 config 의 created 를 epoch 초로 출력한다. 읽지 못하면 실패한다.
# 단일 플랫폼 이미지(attestation 포함)는 .Image 가 config 하나, 멀티 플랫폼이면 플랫폼별 맵이다.
image_created_epoch() {
    local ref="$1" json created
    json="$(docker buildx imagetools inspect --format '{{json .Image}}' "$ref" 2> /dev/null)" || return 1
    created="$(jq -r --arg p "$TARGET_PLATFORM" \
        'if type == "object" and has("created") then .created else (.[$p].created // empty) end' \
        <<< "$json" 2> /dev/null)" || return 1
    [[ -n "$created" ]] || return 1
    date -u -d "$created" +%s 2> /dev/null
}

# decide <key> <image> <inputs...>: 전역 action, base, reason 을 채운다.
decide() {
    local key="$1" image="$2"
    shift 2
    local inputs=("$@")
    local candidate created age_days
    action="" base="" reason=""

    if [[ "${PLAN_FORCE_BUILD:-}" == 1 ]]; then
        action=build reason="PLAN_FORCE_BUILD=1"
        return
    fi
    if tag_exists "$image:$HEAD_SHA"; then
        action=keep reason="$image:${HEAD_SHA:0:7} already exists (re-run); left unchanged"
        return
    fi

    while read -r candidate; do
        if tag_exists "$image:$candidate"; then
            base="$candidate"
            break
        fi
    done < <(git rev-list --first-parent --skip=1 --max-count="$MAX_ANCESTORS" "$HEAD_SHA")

    if [[ -z "$base" ]]; then
        action=build reason="no $image:<sha> tag among the last $MAX_ANCESTORS first-parent ancestors"
        return
    fi
    if ! git diff --quiet "$base" "$HEAD_SHA" -- "${inputs[@]}"; then
        action=build reason="inputs (${inputs[*]}) changed since ${base:0:7}"
        log "$key: changed files since ${base:0:7}:"
        # head 대신 sed 로 자른다. head 가 먼저 끝나면 git 이 SIGPIPE 로 실패하고 pipefail 때문에 스크립트가 멈춘다.
        git diff --name-only "$base" "$HEAD_SHA" -- "${inputs[@]}" | sed -n "1,${CHANGED_FILES_SHOWN}s/^/  /p" >&2
        return
    fi
    if ! created="$(image_created_epoch "$image:$base")"; then
        action=build reason="could not read build time of $image:${base:0:7}"
        return
    fi
    age_days=$(( ($(date -u +%s) - created) / 86400 ))
    if (( age_days > MAX_BASE_AGE_DAYS )); then
        action=build reason="$image:${base:0:7} was built ${age_days} days ago (> ${MAX_BASE_AGE_DAYS})"
        return
    fi
    action=retag reason="inputs (${inputs[*]}) unchanged since ${base:0:7}, built ${age_days} days ago"
}

# plan_image <출력 접두어> <이미지 이름> <입력 경로...>
plan_image() {
    local key="$1" image="$2" action base reason
    decide "$@"
    log "$key: $action ($reason)"
    summary "| $key | \`$image\` | $action | ${base:+\`${base:0:7}\`} | $reason |"
    emit "${key}_action=$action"
    emit "${key}_base=$base"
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
