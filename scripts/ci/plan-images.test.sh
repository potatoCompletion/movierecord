#!/usr/bin/env bash
# scripts/ci/plan-images.sh 의 build/retag/keep 판단을 임시 git 저장소와 가짜 레지스트리로 확인한다.
# Docker·네트워크 없이 돈다(PATH 앞에 둔 가짜 docker 가 레지스트리 목록 파일만 본다). jq·GNU date 가 필요하다.
#   bash scripts/ci/plan-images.test.sh
set -euo pipefail

plan="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/plan-images.sh"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

export IMAGE=registry.test/app WEB_IMAGE=registry.test/web
# 레지스트리 목록: 한 줄에 "<ref> <created(ISO)|none> [multi]". none 이면 config 에 created 가 없다.
# multi 면 .Image 를 플랫폼별 맵(linux/amd64, linux/arm64)으로 돌려준다.
export FAKE_REGISTRY="$work/registry"
# 조회하면 "태그 없음"이 아닌 오류(레지스트리 장애 흉내)를 내는 ref 목록.
export FAKE_ERRORS="$work/errors"
: > "$FAKE_REGISTRY"
: > "$FAKE_ERRORS"
unset GITHUB_STEP_SUMMARY GITHUB_OUTPUT PLAN_MAX_ANCESTORS PLAN_FORCE_BUILD

mkdir -p "$work/bin"
cat > "$work/bin/docker" <<'EOF'
#!/usr/bin/env bash
# 가짜 docker: buildx imagetools inspect --raw <ref> 와 --format '{{json .Image}}' <ref> 만 흉내 낸다.
if [[ "$1 $2 $3" != "buildx imagetools inspect" ]]; then echo "fake docker: unsupported: $*" >&2; exit 2; fi
ref="${*: -1}"
if grep -qxF "$ref" "$FAKE_ERRORS"; then echo "ERROR: unexpected status from HEAD request: 503 Service Unavailable" >&2; exit 1; fi
line="$(awk -v r="$ref" '$1 == r' "$FAKE_REGISTRY" | tail -n 1)"
if [[ -z "$line" ]]; then echo "ERROR: $ref: not found" >&2; exit 1; fi
read -r _ created shape <<< "$line"
case "$4" in
    --raw) echo '{"schemaVersion":2}' ;;
    --format)
        if [[ "$created" == none ]]; then echo '{"architecture":"arm64","os":"linux"}'
        elif [[ "$shape" == multi ]]; then
            printf '{"linux/amd64":{"created":"2000-01-01T00:00:00Z"},"linux/arm64":{"created":"%s"}}\n' "$created"
        else printf '{"created":"%s","architecture":"arm64","os":"linux"}\n' "$created"; fi ;;
    *) echo "fake docker: unsupported: $*" >&2; exit 2 ;;
esac
EOF
chmod +x "$work/bin/docker"
export PATH="$work/bin:$PATH"

repo="$work/repo"
git init -q -b master "$repo"
cd "$repo"
git config user.name test
git config user.email test@example.invalid
git config commit.gpgsign false

# commit <메시지> <경로...>: 각 경로의 파일에 한 줄을 더해 커밋하고 SHA 를 출력한다.
commit() {
    local msg="$1" path
    shift
    for path in "$@"; do
        mkdir -p "$(dirname "$path")"
        echo "$msg" >> "$path"
    done
    git add -A
    git commit -q -m "$msg"
    git rev-parse HEAD
}

# pushed <sha> <며칠 전 빌드|none> <single|multi> app|web...: 그 커밋의 이미지 태그를 가짜 레지스트리에 올린다.
pushed() {
    local sha="$1" age="$2" shape="$3" created which
    shift 3
    if [[ "$age" == none ]]; then created=none; else created="$(date -u -d "-$age days" +%Y-%m-%dT%H:%M:%S.123456789Z)"; fi
    for which in "$@"; do
        case "$which" in
            app) echo "$IMAGE:$sha $created $shape" >> "$FAKE_REGISTRY" ;;
            web) echo "$WEB_IMAGE:$sha $created $shape" >> "$FAKE_REGISTRY" ;;
        esac
    done
}

passed=0
failed=0
# expect <이름> <head> <app 기대값> <web 기대값> [기대 ::warning:: 수(기본 0)]. 기대값은 action:base.
expect() {
    local name="$1" head="$2" want_app="$3" want_web="$4" want_warn="${5:-0}" out got_app got_web warns
    out="$(bash "$plan" "$head" 2> "$work/stderr")" || {
        echo "FAIL $name: plan-images.sh exited non-zero"
        sed 's/^/    /' "$work/stderr"
        failed=$((failed + 1))
        return
    }
    got_app="$(sed -n 's/^app_action=//p' <<< "$out"):$(sed -n 's/^app_base=//p' <<< "$out")"
    got_web="$(sed -n 's/^web_action=//p' <<< "$out"):$(sed -n 's/^web_base=//p' <<< "$out")"
    warns="$(grep -c '^::warning::' <<< "$out" || true)"
    if [[ "$got_app" == "$want_app" && "$got_web" == "$want_web" && "$warns" == "$want_warn" ]]; then
        echo "ok   $name"
        passed=$((passed + 1))
    else
        echo "FAIL $name: app=$got_app (want $want_app) web=$got_web (want $want_web) warnings=$warns (want $want_warn)"
        sed 's/^/    /' "$work/stderr"
        echo "    ${out//$'\n'/$'\n'    }"
        failed=$((failed + 1))
    fi
}

# 배포된 기준 커밋(하루 전 빌드). 이후 시나리오는 각자 이 커밋에서 갈라진 브랜치로 만든다.
base="$(commit init backend/src/A.java frontend/src/a.tsx api/openapi.yaml docs/a.md nginx/default.conf \
    .gitattributes .github/workflows/cd.yml .github/workflows/ci.yml)"
pushed "$base" 1 single app web
branch() { git checkout -q -B "$1" "$base"; }

branch docs-only
h="$(commit docs docs/a.md README.md)"
expect "docs only -> retag both" "$h" "retag:$base" "retag:$base"

branch ci-nginx-compose-scripts
h="$(commit infra .github/workflows/ci.yml nginx/default.conf docker-compose.yml scripts/deploy.sh)"
expect "ci.yml, nginx, compose, scripts only -> retag both" "$h" "retag:$base" "retag:$base"

branch cd-workflow
h="$(commit cd .github/workflows/cd.yml)"
expect "cd.yml change -> build both" "$h" "build:$base" "build:$base"

branch gitattributes
h="$(commit attrs .gitattributes)"
expect ".gitattributes change -> app build, web retag" "$h" "build:$base" "retag:$base"

branch frontend-only
h="$(commit fe frontend/src/a.tsx)"
expect "frontend only -> web build, app retag" "$h" "retag:$base" "build:$base"

branch backend-only
h="$(commit be backend/src/A.java)"
expect "backend only -> app build, web retag" "$h" "build:$base" "retag:$base"

branch api-change
h="$(commit spec api/openapi.yaml)"
expect "api change -> build both" "$h" "build:$base" "build:$base"

branch both
h="$(commit both backend/src/A.java frontend/src/a.tsx)"
expect "backend and frontend -> build both" "$h" "build:$base" "build:$base"

# 연달아 머지되어 중간 커밋의 CD 가 건너뛰어진 경우(중간 커밋에는 태그가 없다).
branch skipped-middle
commit "be (CD skipped)" backend/src/A.java > /dev/null
h="$(commit docs2 docs/a.md)"
expect "skipped middle commit changed backend -> app build from older base" "$h" "build:$base" "retag:$base"

# 직전 커밋의 CD 가 앱만 올리고 웹 빌드에서 실패한 경우.
branch partial-failure
m="$(commit "docs (web build failed)" docs/a.md)"
pushed "$m" 1 single app
h="$(commit docs3 docs/a.md)"
expect "previous commit has app only -> app base is previous, web base is older" "$h" "retag:$m" "retag:$base"

# 직전 커밋의 이미지가 retag 로 만들어졌어도 그 커밋을 기준으로 삼는다.
branch chained
m="$(commit "fe (app retagged)" frontend/src/a.tsx)"
pushed "$m" 1 single app web
h="$(commit fe2 frontend/src/a.tsx)"
expect "chained retag -> nearest base" "$h" "retag:$m" "build:$m"

# GitHub 의 merge commit: first parent 는 이전 master, PR 커밋에는 태그가 없다.
branch merge-master
git checkout -q -b merge-pr
commit "pr fe" frontend/src/a.tsx > /dev/null
commit "pr docs" docs/a.md > /dev/null
git checkout -q merge-master
git merge -q --no-ff -m "Merge pull request" merge-pr
h="$(git rev-parse HEAD)"
expect "merge commit with frontend PR -> web build, app retag" "$h" "retag:$base" "build:$base"

# 가까운 조상의 조회만 레지스트리 오류로 실패하면 경고를 남기고 더 먼 조상을 기준으로 쓴다(두 이미지 → 경고 2개).
branch lookup-error
m="$(commit "docs (lookup fails)" docs/a.md)"
pushed "$m" 1 single app web
printf '%s\n' "$IMAGE:$m" "$WEB_IMAGE:$m" > "$FAKE_ERRORS"
h="$(commit docs4 docs/a.md)"
expect "nearest ancestor lookup error -> warning, farther base" "$h" "retag:$base" "retag:$base" 2
: > "$FAKE_ERRORS"

# CD 를 다시 실행(Re-run)해 이 커밋의 SHA 태그가 이미 있으면 그대로 둔다.
branch rerun
h="$(commit rerun backend/src/A.java)"
pushed "$h" 0 single app
expect "head tag already exists -> keep (app), web decided normally" "$h" "keep:" "retag:$base"
PLAN_FORCE_BUILD=1 expect "PLAN_FORCE_BUILD=1 -> build both, even over keep" "$h" "build:" "build:"

# 기준 이미지의 빌드 시각(14일 상한).
branch too-old
m="$(commit "docs (old image)" docs/a.md)"
pushed "$m" 20 single app web
h="$(commit docs5 docs/a.md)"
expect "base image built 20 days ago -> build both" "$h" "build:$m" "build:$m"

branch recent-multi
m="$(commit "docs (multi-platform image)" docs/a.md)"
pushed "$m" 13 multi app web
h="$(commit docs6 docs/a.md)"
expect "multi-platform base built 13 days ago (linux/arm64 entry) -> retag" "$h" "retag:$m" "retag:$m"

branch no-created
m="$(commit "docs (no created)" docs/a.md)"
pushed "$m" none single app web
h="$(commit docs7 docs/a.md)"
expect "base build time unreadable -> build both" "$h" "build:$m" "build:$m"

# 기준 이미지가 조상 범위 밖이면 빌드한다.
branch too-far
commit far1 docs/a.md > /dev/null
h="$(commit far2 docs/a.md)"
PLAN_MAX_ANCESTORS=1 expect "base beyond PLAN_MAX_ANCESTORS -> build both" "$h" "build:" "build:"

# 이미지가 하나도 없으면(첫 배포) 빌드한다. "태그 없음"은 경고하지 않는다.
: > "$FAKE_REGISTRY"
branch no-images
h="$(commit fresh docs/a.md)"
expect "no images in registry -> build both, no warnings" "$h" "build:" "build:"

# GITHUB_OUTPUT 이 있으면 출력은 그 파일로만 간다(stdout 의 ::warning:: 과 섞이지 않는다).
gh_out="$work/github_output"
: > "$gh_out"
stdout_out="$(GITHUB_OUTPUT="$gh_out" bash "$plan" "$h" 2> /dev/null)"
if grep -q '_action=' <<< "$stdout_out" || [[ "$(grep -c '_action=' "$gh_out")" != 2 ]]; then
    echo "FAIL outputs must go only to GITHUB_OUTPUT when it is set"
    failed=$((failed + 1))
else
    echo "ok   outputs go to GITHUB_OUTPUT when set"
    passed=$((passed + 1))
fi

# 잘못된 입력은 실패해야 한다.
if bash "$plan" not-a-sha > /dev/null 2>&1; then
    echo "FAIL invalid sha accepted"
    failed=$((failed + 1))
else
    echo "ok   invalid sha rejected"
    passed=$((passed + 1))
fi

echo "passed=$passed failed=$failed"
[[ "$failed" == 0 ]]
