#!/usr/bin/env bash
# scripts/ci/plan-images.sh 의 빌드/retag 판단을 임시 git 저장소와 가짜 레지스트리로 확인한다.
# Docker·네트워크 없이 돈다(PATH 앞에 둔 가짜 docker 가 "있는 태그" 목록 파일만 본다).
#   bash scripts/ci/plan-images.test.sh
set -euo pipefail

plan="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/plan-images.sh"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

export IMAGE=registry.test/app WEB_IMAGE=registry.test/web
export FAKE_REGISTRY="$work/registry"
: > "$FAKE_REGISTRY"
unset GITHUB_STEP_SUMMARY PLAN_MAX_ANCESTORS

mkdir -p "$work/bin"
cat > "$work/bin/docker" <<'EOF'
#!/usr/bin/env bash
# 가짜 docker: buildx imagetools inspect <ref> 만 흉내 낸다.
if [[ "$1 $2 $3" == "buildx imagetools inspect" ]]; then grep -qxF "$4" "$FAKE_REGISTRY"; exit; fi
echo "fake docker: unsupported: $*" >&2
exit 2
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

# pushed <sha> app|web...: 그 커밋의 이미지 태그를 가짜 레지스트리에 올린다.
pushed() {
    local sha="$1" which
    shift
    for which in "$@"; do
        case "$which" in
            app) echo "$IMAGE:$sha" >> "$FAKE_REGISTRY" ;;
            web) echo "$WEB_IMAGE:$sha" >> "$FAKE_REGISTRY" ;;
        esac
    done
}

passed=0
failed=0
# expect <이름> <head> <app 기대값> <web 기대값>. 기대값은 action:base(base 가 없으면 action:).
expect() {
    local name="$1" head="$2" want_app="$3" want_web="$4" out got_app got_web
    out="$(bash "$plan" "$head" 2> "$work/stderr")" || {
        echo "FAIL $name: plan-images.sh exited non-zero"
        sed 's/^/    /' "$work/stderr"
        failed=$((failed + 1))
        return
    }
    got_app="$(sed -n 's/^app_action=//p' <<< "$out"):$(sed -n 's/^app_base=//p' <<< "$out")"
    got_web="$(sed -n 's/^web_action=//p' <<< "$out"):$(sed -n 's/^web_base=//p' <<< "$out")"
    if [[ "$got_app" == "$want_app" && "$got_web" == "$want_web" ]]; then
        echo "ok   $name"
        passed=$((passed + 1))
    else
        echo "FAIL $name: app=$got_app (want $want_app) web=$got_web (want $want_web)"
        sed 's/^/    /' "$work/stderr"
        failed=$((failed + 1))
    fi
}

# 배포된 기준 커밋. 이후 시나리오는 각자 이 커밋에서 갈라진 브랜치로 만든다.
base="$(commit init backend/src/A.java frontend/src/a.tsx api/openapi.yaml docs/a.md nginx/default.conf)"
pushed "$base" app web
branch() { git checkout -q -B "$1" "$base"; }

branch docs-only
h="$(commit docs docs/a.md README.md)"
expect "docs only -> retag both" "$h" "retag:$base" "retag:$base"

branch workflow-nginx-compose
h="$(commit infra .github/workflows/cd.yml nginx/default.conf docker-compose.yml scripts/deploy.sh)"
expect "workflow, nginx, compose, scripts only -> retag both" "$h" "retag:$base" "retag:$base"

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
pushed "$m" app
h="$(commit docs3 docs/a.md)"
expect "previous commit has app only -> app base is previous, web base is older" "$h" "retag:$m" "retag:$base"

# 직전 커밋의 앱 이미지가 retag 로 만들어졌어도 그 커밋을 기준으로 삼는다.
branch chained
m="$(commit "fe (app retagged)" frontend/src/a.tsx)"
pushed "$m" app web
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

# 기준 이미지가 조상 범위 밖이면 빌드한다.
branch too-far
commit far1 docs/a.md > /dev/null
h="$(commit far2 docs/a.md)"
PLAN_MAX_ANCESTORS=1 expect "base beyond PLAN_MAX_ANCESTORS -> build both" "$h" "build:" "build:"

# 이미지가 하나도 없으면(첫 배포) 빌드한다.
: > "$FAKE_REGISTRY"
branch no-images
h="$(commit fresh docs/a.md)"
expect "no images in registry -> build both" "$h" "build:" "build:"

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
