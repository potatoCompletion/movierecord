#!/usr/bin/env bash
# docker-compose.yml 의 nginx volumes 와 scripts/deploy.sh 배포 전 검증(precheck_nginx_config)의 -v 목록이 같은지 확인한다.
# 둘은 따로 적혀 있어서, 한쪽에만 마운트를 더하면 배포 전 검증이 운영과 다른 설정으로 nginx -t 를 돌리게 된다.
# CI compose-config 잡이 저장소 루트에서 실행한다(.env 가 있어야 compose config 가 돈다):
#   bash scripts/ci/check-nginx-mounts.sh
#
# 비교 형식: "<저장소 기준 소스 경로>:<컨테이너 경로>:<ro|rw>"
#   compose  : docker compose config 가 절대 경로로 푼 source 에서 저장소 경로를 뗀다.
#   deploy.sh: -v "$PRECHECK_DIR/...:..." 와 -v "$repo_root/...:..." 에서 변수 접두어를 뗀다.
#              (배포 커밋의 nginx/ 는 임시 디렉터리에, 인증서는 서버 저장소에 있다. 둘 다 저장소 기준 경로로 보면 같다.)
# 접두어 검사: deploy.sh 의 nginx/ 소스는 반드시 $PRECHECK_DIR(배포 커밋에서 푼 설정)에서 와야 한다. $repo_root/nginx/ 를 쓰면
# checkout 전 작업 트리, 곧 직전 배포 커밋의 설정을 검사하게 되어 배포 전 검증이 무의미해진다. 반대로 $PRECHECK_DIR 에는
# nginx/ 만 풀리므로 그 밖의 경로가 $PRECHECK_DIR 에서 오면 안 된다.
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$repo_root"

compose_mounts() {
    docker compose -f docker-compose.yml config --format json \
        | jq -r --arg root "$repo_root/" '
            .services.nginx.volumes[]
            | "\(.source | ltrimstr($root)):\(.target):\(if .read_only then "ro" else "rw" end)"'
}

# precheck_nginx_config 함수 본문의 -v "..." 인자를 deploy.sh 에 적힌 그대로(변수 이름 포함) 읽는다.
# 다른 함수의 docker run 은 보지 않는다.
deploy_raw_mounts() {
    awk '/^precheck_nginx_config\(\)/ { f = 1 } f && /^}/ { exit } f' scripts/deploy.sh \
        | grep -oE -- '-v "[^"]+"' \
        | sed -E 's/^-v "//; s/"$//'
}

# 소스 접두어가 위 규칙을 지키는지 본다. 어긋난 마운트마다 한 줄씩 출력한다.
# shellcheck disable=SC2016 # '$PRECHECK_DIR/' 등은 deploy.sh 안의 문자열 그대로를 찾는 것이다.
deploy_prefix_violations() {
    local mount
    while read -r mount; do
        case "$mount" in
            '$PRECHECK_DIR/nginx/'*) ;;
            '$PRECHECK_DIR/'*) echo "$mount (only nginx/ is extracted to \$PRECHECK_DIR)" ;;
            '$repo_root/nginx/'*) echo "$mount (nginx/ must come from \$PRECHECK_DIR, the target commit)" ;;
            '$repo_root/'*) ;;
            *) echo "$mount (source must start with \$PRECHECK_DIR/ or \$repo_root/)" ;;
        esac
    done <<< "$1"
}

deploy_mounts() {
    # shellcheck disable=SC2016 # sed 식 안의 \$PRECHECK_DIR, \$repo_root 는 문자열 그대로다.
    sed -E 's#^\$PRECHECK_DIR/##; s#^\$repo_root/##' <<< "$1" \
        | awk -F: '{ print $1 ":" $2 ":" ($3 == "ro" ? "ro" : "rw") }'
}

deploy_raw="$(deploy_raw_mounts)"
violations="$(deploy_prefix_violations "$deploy_raw")"
if [[ -n "$violations" ]]; then
    echo "::error::scripts/deploy.sh precheck_nginx_config mounts use the wrong source directory"
    echo "$violations"
    exit 1
fi

compose_list="$(compose_mounts | sort)"
deploy_list="$(deploy_mounts "$deploy_raw" | sort)"

if [[ -z "$compose_list" || -z "$deploy_list" ]]; then
    echo "::error::could not read nginx mounts (compose: ${compose_list:-none}, deploy.sh: ${deploy_list:-none})"
    exit 1
fi

if [[ "$compose_list" != "$deploy_list" ]]; then
    echo "::error::nginx mounts differ between docker-compose.yml and scripts/deploy.sh (precheck_nginx_config)"
    diff <(echo "$compose_list") <(echo "$deploy_list") | sed 's/^</compose  /; s/^>/deploy.sh/' || true
    exit 1
fi

echo "nginx mounts match:"
echo "  ${compose_list//$'\n'/$'\n'  }"
