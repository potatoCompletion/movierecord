# 운영 배포

> [← README](../README.md)

## 개요

AWS EC2 단일 인스턴스 위에서 Docker Compose로 Nginx · Spring Boot · MySQL · Redis 네 컨테이너를 운영합니다. 서버 구성과 설계 포인트는 [architecture.md](architecture.md), 관측은 [monitoring.md](monitoring.md)에 있습니다.

## CI와 Docker 빌드의 역할 분담

- 테스트는 GitHub Actions([`.github/workflows/ci.yml`](../.github/workflows/ci.yml))에서 실행합니다. master push, PR, 수동 실행 시 temurin 21에서 `backend/` 기준으로 `./gradlew test` → 테스트 리포트 업로드(실패 시에도) → `./gradlew bootJar` → `docker build`(push 없음) 순으로 돌며, 시크릿 없이 H2와 목만으로 완주합니다.
- master는 브랜치 보호 규칙으로 직접 push가 막혀 있고, PR은 CI의 필수 잡([testing.md](testing.md#ci))이 모두 통과해야 머지할 수 있습니다.
- `backend/Dockerfile`은 `backend/`를 빌드 컨텍스트로 `./gradlew clean bootJar -x test`를 실행해 이미지를 만듭니다. 테스트는 CI에서 이미 끝났다는 전제이므로 CD가 이미지를 빌드할 때 반복하지 않습니다.
- `backend/Dockerfile`은 소스를 복사하기 전에 빌드 스크립트·wrapper만으로 의존성 레이어를 만들고([이미지 빌드](#이미지-빌드)), CI·CD는 BuildKit 레이어 캐시를 GitHub Actions 캐시(`type=gha`)에 남깁니다. 빌드 스크립트(`build.gradle`, `settings.gradle`, `gradle.properties`, `gradle/`, `gradlew`)가 그대로면 Docker 빌드가 Maven Central에서 의존성을 다시 받지 않습니다. CI 캐시(`scope=ci-app`)는 setup-gradle 캐시처럼 master에서만 쓰고 PR은 읽기만 하며, CD 앱 이미지(기본 scope)·웹 이미지(`scope=web`) 캐시와 나눠 둡니다.
- `build` 잡은 이어서 그 앱 이미지를 운영 `docker-compose.yml`의 app·mysql·redis 정의로 띄워, app의 [healthcheck](#컨테이너-시작-순서)가 healthy가 되는지, 앱 프로세스가 root가 아닌 UID/GID 10001로 돌고 `/tmp`에 GC 로그를 쓰는지 확인합니다([`scripts/ci/app-smoke.sh`](../scripts/ci/app-smoke.sh)). 시크릿은 실행마다 만든 임의 값이고, override로 awslogs 대신 json-file 로깅을 쓰며 호스트 포트는 열지 않습니다.
- CI의 `frontend` 잡은 React SPA의 린트·타입 검사·테스트·빌드 뒤 [웹 이미지](#웹-이미지-nginx--spa)(`frontend/Dockerfile`)를 빌드하고, 운영 nginx 설정으로 띄워 라우팅·헤더(Spring으로 넘기는 전달 헤더 포함)를 확인합니다([`scripts/ci/web-smoke.sh`](../scripts/ci/web-smoke.sh)). 이 스모크는 먼저 nginx 마스터·worker가 root가 아닌 UID/GID 10002로 도는지, 그 사용자로 pid 파일(`/tmp/nginx.pid`)·`nginx -t`·reload가 되는지 확인합니다([웹 컨테이너 실행 사용자](#웹-컨테이너-실행-사용자와-인증서-권한)). `nginx-config` 잡은 `nginx/default.conf`와 include 파일(`nginx/snippets/`)로 `nginx -t`를 돌립니다.
- `frontend` 잡의 웹 이미지 빌드도 앱 이미지와 같은 정책으로 CI 레이어 캐시를 씁니다(`scope=ci-web`, master만 쓰기, PR은 읽기만). `frontend/Dockerfile`이 `package.json`·`package-lock.json`만 먼저 복사해 `npm ci` 레이어를 만들므로, 두 파일과 베이스 이미지(`node:22-slim`)가 그대로면 CI Docker 빌드가 npm 레지스트리를 다시 부르지 않습니다. 이 레이어는 최종 이미지(nginx)가 아닌 builder 스테이지에 있어 `mode=max`로 내보냅니다.
- `compose-config` 잡은 compose 파일을 해석해 보고, `docker-compose.yml`의 nginx 마운트 목록과 `scripts/deploy.sh` 배포 전 검증의 마운트 목록이 같은지, 배포 전 검증이 `nginx/` 설정을 배포 커밋에서 푼 임시 디렉터리에서 읽는지 확인합니다([`scripts/ci/check-nginx-mounts.sh`](../scripts/ci/check-nginx-mounts.sh)). `deploy-scripts` 잡은 `scripts/` 셸 스크립트에 `bash -n`과 shellcheck를 돌리고, CD 빌드 대상 판단([`scripts/ci/plan-images.sh`](../scripts/ci/plan-images.sh))을 임시 저장소로 테스트합니다([`plan-images.test.sh`](../scripts/ci/plan-images.test.sh)).

## CD (자동 배포)

[`.github/workflows/cd.yml`](../.github/workflows/cd.yml)이 master의 CI가 통과하면 배포합니다. PR에서 돈 CI와 실패한 CI로는 배포하지 않습니다. 해당 커밋이 이미 master HEAD가 아니면(그사이 새 커밋이 머지됐거나 예전 CI를 다시 실행한 경우) 빌드와 배포를 건너뜁니다. 새 커밋은 자기 CD가 배포합니다.

CD는 CI 워크플로 전체의 성공을 조건으로 하므로, 같은 워크플로에 있는 `frontend` 잡(React SPA 린트·테스트·빌드, 웹 이미지 빌드·스모크 테스트) 실패도 CD 배포를 막습니다. 이미지는 입력이 바뀐 쪽(또는 기준 이미지가 14일보다 오래된 쪽)만 빌드하고, 나머지는 이전 이미지를 새 커밋 SHA 태그로 복사합니다([빌드 대상 결정](#빌드-대상-결정-경로-필터)). 배포(deploy)는 문서만 바뀐 머지에도 항상 실행합니다. compose·nginx 설정은 이미지가 아니라 서버 저장소의 배포 커밋에서 읽으므로, 이미지가 같아도 바뀌었을 수 있기 때문입니다.

1. **build-push**: GitHub의 ARM64 러너(`ubuntu-24.04-arm`)에서 앱 이미지 `ghcr.io/potatocompletion/movierecord:<커밋 SHA>`(`backend/`)와 웹 이미지 `ghcr.io/potatocompletion/movierecord-web:<커밋 SHA>`(`frontend/`)를 준비합니다. 둘 다 `api/`를 named context `api`로 받습니다. 이미지마다 빌드해 올리거나, 입력이 그대로면 기준 커밋의 이미지를 이 커밋의 SHA 태그로 복사(retag)하거나, 이 커밋의 SHA 태그가 이미 있으면(CD 재실행) 그대로 둡니다(keep). 어느 쪽이든 이 단계가 끝나면 **두 이미지 모두 이 커밋의 SHA 태그가 GHCR에 있습니다**(배포가 SHA 태그로 받기 때문입니다). 두 이미지가 모두 준비된 뒤에만 레지스트리 안에서 `:latest`를 옮기므로, 한쪽이 실패하면 어느 `:latest`도 옮기지 않습니다. `:latest` 이동 자체는 이미지마다 최대 3번 시도하는데, 그래도 앱은 옮겨지고 웹은 실패하면 두 `:latest`가 서로 다른 커밋을 가리킬 수 있습니다(잡은 실패로 끝나고 배포하지 않습니다). 배포와 롤백은 SHA 태그만 쓰므로 이 경우에도 영향이 없고, 다음 배포가 둘을 다시 맞춥니다. 운영 서버와 같은 아키텍처에서 네이티브로 빌드하므로 에뮬레이션이 없고, 메모리 2GB인 운영 서버에서 Gradle·Node 빌드를 돌리지 않습니다.
2. **deploy**: SSH로 서버에 접속해 [`scripts/deploy.sh`](../scripts/deploy.sh)를 실행합니다. 스크립트는 먼저 해당 SHA의 앱 이미지를 받고, 배포 커밋의 `docker-compose.yml`이 웹 이미지를 쓰면 웹 이미지도 받습니다. 어느 이미지든 없으면 서버를 건드리지 않고 멈춥니다(`git fetch`만 한 상태). 이어서 **checkout 전에** 배포 커밋의 `nginx/` 설정을 임시 디렉터리에 풀어, 그 커밋이 쓸 nginx 이미지(웹 이미지, 웹 이전 커밋이면 그 커밋 compose의 `nginx:stable`)로 `nginx -t`를 돌립니다. CI `nginx-config` 잡과 같은 방식(`--network none --add-host app:127.0.0.1`)이라 app 컨테이너가 없거나 멈춰 있어도(최초 배포, 장애 중 롤백) 검증할 수 있고, 실패하면 서버를 건드리지 않고 멈춥니다. 이 검증의 마운트 목록은 `docker-compose.yml`의 nginx `volumes`와 따로 적혀 있으므로, 한쪽을 바꾸면 다른 쪽도 바꿔야 합니다(CI `compose-config` 잡이 어긋나면 실패합니다). 그다음 저장소를 배포 커밋으로 checkout(detached)하고 `docker compose up -d --no-build`로 정의가 바뀐 서비스(보통 app과 nginx)를 다시 만듭니다. 같은 커밋에서 다른 서비스의 compose 정의를 바꿨다면 그 서비스(예: MySQL)도 재시작됩니다. nginx 컨테이너가 이번에 새로 만들어졌으면 새 app을 보고 떴으므로 reload 없이 기동을 확인합니다. 컨테이너 안의 pid 파일(비root 웹 이미지는 `/tmp/nginx.pid`, 그 이전 웹 이미지와 `nginx:stable`은 `/run/nginx.pid`. 롤백 대상에 따라 다르므로 있는 쪽을 봅니다)에 적힌 프로세스가 살아 있고(`kill -0`) `nginx -t`가 성공할 때까지(최대 약 30초) 기다립니다. nginx는 설정을 읽고 포트를 연 뒤에 pid 파일을 쓰므로, `nginx -t`만으로는 알 수 없는 "마스터 프로세스가 실제로 떠 있는지"를 pid 파일과 그 프로세스로 봅니다. 컨테이너가 그대로면 설정을 검증한 뒤 다시 읽힙니다(nginx는 app의 IP를 기동 시 고정해 둡니다). 이 확인까지 성공한 뒤에만 로컬 `:latest`를 배포한 이미지로 옮기고, 미사용 이미지 중 **빌드된 지** 7일이 넘은 것을 지웁니다(`docker image prune --filter until=168h`). 기준은 서버가 받은 시각이 아니라 이미지의 빌드 시각이라, retag로 재사용된 이미지는 받은 지 얼마 안 됐어도 지워질 수 있습니다. 지워진 이미지는 롤백할 때 GHCR에서 다시 받습니다.
3. **smoke test**: `DEPLOY_HEALTHCHECK_URL`(nginx 를 거쳐 Spring 까지 가는 `/api/auth/csrf`, 아래 표)이 3분 안에 2xx를 돌려주는지 확인합니다. 실패하면 job이 실패로 끝나며, 자동 롤백은 하지 않습니다.

배포는 `cd-production` 동시성 그룹으로 한 번에 하나씩만 돕니다. 진행 중인 배포는 취소하지 않고, 대기 중인 배포는 더 새 배포가 들어오면 GitHub가 취소합니다.

**롤백**: Actions → CD → Run workflow(브랜치는 master)에 이전 커밋의 40자 SHA를 넣으면 그 이미지를 다시 배포합니다. GHCR에 이미지가 남아 있어 다시 빌드하지 않습니다. master가 아닌 브랜치에서 실행하면 배포 job이 건너뜁니다. CD 도입 이전 커밋은 GHCR에 이미지가 없어 서버를 건드리기 전에 멈춥니다. CD가 건너뛴 커밋(그사이 다음 커밋이 머지되어 master HEAD가 아니었던 커밋)도 이미지가 없으므로, 롤백 대상은 CD가 배포까지 한 커밋(Actions의 CD 실행 목록)에서 고릅니다. retag로 만든 SHA 태그는 기준 커밋의 이미지와 같은 이미지(같은 digest)이고, 입력이 같다는 것을 확인한 뒤에만 만들어지므로 롤백에 그대로 쓸 수 있습니다.

**GHCR 정리는 태그 단위로**: retag된 SHA 태그들은 digest 하나, 곧 GHCR 패키지 버전 하나를 함께 씁니다. GHCR 화면이나 API에서 패키지 버전을 지우면 그 버전에 붙은 SHA 태그가 모두 함께 사라지고, 그 SHA들로는 롤백할 수 없게 됩니다(배포 스크립트가 이미지 pull 단계에서 멈춥니다). 오래된 이미지를 정리할 때는 지우려는 버전에 남겨야 할 SHA 태그가 붙어 있지 않은지 먼저 확인합니다.

롤백도 항상 master의 `scripts/deploy.sh`로 실행되므로, 스크립트는 웹 이미지가 필요한지를 자기 버전이 아니라 **배포 커밋의 `docker-compose.yml`**로 판단합니다(주석이 아닌 `image:` 줄에 `ghcr.io/potatocompletion/movierecord-web:`이 있는지). 그래서 웹 이미지 도입 전 커밋(GHCR에 웹 이미지가 없고 compose가 `nginx:stable` + 설정 마운트를 쓰는 커밋)으로도 롤백할 수 있습니다. 이때는 앱 이미지만 받고, nginx는 그 커밋의 compose대로 `nginx:stable`과 그 커밋의 `nginx/default.conf`로 다시 만들어집니다. 웹 이미지로 바꾼 뒤에는 `nginx:stable`을 쓰는 컨테이너가 없어 이미지 정리(prune)가 서버의 `nginx:stable`을 지울 수 있습니다. 그 경우 롤백할 때 Docker Hub에서 **그 시점의** `nginx:stable`을 다시 받으므로, 예전에 쓰던 nginx와 버전이 다를 수 있습니다(배포 전 검증도 그 이미지로 합니다). `/person/*`도 그 커밋처럼 Spring이 그립니다. 웹 이미지 도입 뒤 커밋인데 웹 이미지가 없으면(빌드 실패 등) 서버를 건드리기 전에 멈춥니다.

롤백 전에 열어 둔 SPA 탭은 롤백 뒤에도 새 번들로 동작합니다. 인증 쪽은 서로 호환되게 두었습니다: SPA 는 CSRF 쿠키 두 이름(`__Host-XSRF-TOKEN`, `XSRF-TOKEN`)을 모두 읽고 CSRF 실패 때 다른 이름의 값으로 한 번 다시 보내며(쿠키 이름 전환 두 단계, [auth.md](auth.md) 3장. 2단계 이전 커밋으로 롤백하면 그 서버는 `__Host-XSRF-TOKEN`을 지우지 않으므로, 그 쿠키가 브라우저를 닫아 사라질 때까지 SPA 의 상태 변경 요청은 매번 한 번 403 뒤 다시 보내 성공합니다), 예전 서버는 액세스 토큰의 `sid` 클레임을 무시합니다. 그래도 상태 변경 요청이 계속 실패하면 새로고침으로 롤백한 번들을 받습니다.

롤백한 뒤 서버에서 `IMAGE_TAG` 없이 `docker compose pull`을 실행하면 GHCR의 `:latest`(master 최신)를 받아 롤백이 풀립니다. `docker compose up -d`만 실행하는 것은 안전합니다. 배포 스크립트가 배포와 nginx 확인이 성공한 뒤 로컬 앱·웹 `:latest`를 배포한 이미지로 맞춰 두기 때문입니다. 배포가 중간에 실패하면 로컬 `:latest`는 직전에 성공한 배포의 이미지를 가리킨 채로 남습니다.

**DB 마이그레이션이 포함된 배포**는 CD가 백업을 하지 않으므로, 매일 도는 정기 백업([backup.md](backup.md))과 별도로 머지하기 직전에 아래 [수동 배포](#수동-배포)의 백업 단계를 먼저 실행합니다.

### 빌드 대상 결정 (경로 필터)

build-push의 `Plan image builds` 단계([`scripts/ci/plan-images.sh`](../scripts/ci/plan-images.sh))가 이미지마다 build, retag, keep 중 하나를 고릅니다.

| 이미지 | 입력(이 경로가 바뀌면 빌드) | 입력이 아닌 것(바뀌어도 retag) |
|--------|------------------------------|--------------------------------|
| 앱 `movierecord` | `backend/`, `api/`, `.gitattributes`, `.github/workflows/cd.yml` | `frontend/`, `nginx/`, `docker-compose*.yml`, `scripts/`, 그 밖의 `.github/`, `docs/`, 루트 문서 |
| 웹 `movierecord-web` | `frontend/`, `api/`, `.github/workflows/cd.yml` | `backend/`, `nginx/`, `docker-compose*.yml`, `scripts/`, 그 밖의 `.github/`, `docs/`, 루트 문서 |

입력은 각 Dockerfile이 실제로 읽을 수 있는 범위, 곧 빌드 컨텍스트(`backend/`, `frontend/`)와 named context `api`(`api/`)가 기본입니다. 여기에 두 가지를 더합니다. 루트 `.gitattributes`는 checkout할 때 `backend/gradlew`의 줄 끝을 정하므로 앱 입력입니다. CD 워크플로(`cd.yml`)는 빌드 설정(`context`, `build-contexts`, platforms 등)을 담고 있어서, 바뀌면 retag로 묻히지 않게 두 이미지 모두 다시 빌드합니다. `nginx/` 운영 설정과 compose 파일은 이미지에 들어가지 않고 서버 저장소에서 읽습니다. 그래서 문서·CI 워크플로·nginx 설정만 바꾼 머지는 두 이미지 모두 retag로 끝나고 배포만 다시 합니다.

판단 순서(이미지마다):

1. 강제 빌드(저장소 변수 `CD_FORCE_BUILD`가 `1`)이면 build.
2. 이 커밋의 SHA 태그가 GHCR에 이미 있으면 **keep**. 빌드도 retag도 하지 않습니다. CD를 다시 실행(Re-run)해도 이미 배포에 쓴 SHA 태그의 digest가 바뀌지 않습니다.
3. **기준 커밋**을 찾습니다. 배포 커밋의 first-parent 조상(머지 커밋이면 이전 master 쪽)을 가까운 순서로 최대 20개 보면서, GHCR에 그 이미지의 SHA 태그가 있는 첫 커밋을 고릅니다. 앱과 웹은 따로 찾습니다. 못 찾으면 build합니다.
4. 기준 커밋과 배포 커밋의 **트리를 입력 경로로 직접 비교**(`git diff <기준> <배포> -- <입력>`)해, 다르면 build합니다.
5. 기준 이미지의 빌드 시각(이미지 config의 `created`, 멀티 플랫폼이면 `linux/arm64` 항목)이 **14일**을 넘었거나 읽지 못하면 build합니다.
6. 그 밖에는 기준 이미지를 `docker buildx imagetools create`로 새 SHA 태그에 복사(retag)합니다. retag가 실패하면 빌드 단계가 대신 빌드합니다.

레지스트리 조회가 "태그 없음"이 아닌 이유(인증, 레지스트리 장애 등)로 실패하면 `::warning::`을 남기고 "태그 없음"으로 봅니다. 그래서 더 앞 커밋을 찾거나 빌드합니다. 판단이 애매하면 늘 빌드 쪽으로 갑니다.

직전 master 커밋을 그대로 기준으로 삼지 않는 이유는 다음과 같습니다. 그 커밋에 이미지가 있다는 보장이 없습니다.

- **연달아 머지되어 중간 CD를 건너뛴 경우**: PR A, B가 잇달아 머지되면 A의 CD는 "Check commit is master HEAD"에서 건너뛰므로 A 커밋에는 SHA 태그가 없습니다. B의 CD는 A를 지나 그 전에 배포된 커밋 M을 기준으로 고르고, M과 B의 트리를 비교하므로 A의 변경도 비교 범위에 들어갑니다. A가 `backend/`를 바꿨다면 앱은 빌드됩니다. 중간 커밋이 몇 개 빠져도 같습니다.
- **중간 CD가 실패한 경우**: 앱만 올리고 웹 빌드에서 실패한 커밋은 앱 태그만 있습니다. 다음 CD에서 앱은 그 커밋을, 웹은 그보다 앞의 커밋을 기준으로 씁니다.
- **CI가 실패한 커밋**, rebase·squash 머지로 생긴 중간 커밋도 태그가 없으므로 건너뜁니다.
- CD는 `cd-production` 동시성 그룹으로 한 번에 하나만 돌므로, 다른 실행이 올리는 중인 이미지를 기준으로 고르는 일은 없습니다.

이 방식이 맞으려면 "기준 커밋의 SHA 태그 이미지는 기준 커밋의 입력으로 만들어졌다"만 성립하면 됩니다. 빌드한 이미지는 당연히 그렇고, retag한 이미지도 입력이 같을 때만 만들어지므로 귀납적으로 성립합니다. 비교는 이력이 아니라 두 트리의 차이라서, 기준 커밋이 몇 커밋 앞이든 그 사이 변경이 빠지지 않습니다.

**베이스 이미지 패치**: 베이스 이미지(`nginx:stable`, `node:22-slim`, `eclipse-temurin`)의 새 패치는 그 이미지를 다시 빌드할 때만 들어옵니다. 기준 이미지가 14일보다 오래되면 다시 빌드하므로, 머지가 이어지는 동안에는 운영 이미지의 베이스가 14일보다 오래 묵지 않습니다(머지가 없으면 지금처럼 그대로입니다). 긴급 보안 패치처럼 바로 다시 빌드해야 할 때는 다음처럼 합니다.

1. Settings → Secrets and variables → Actions → Variables에 저장소 변수 `CD_FORCE_BUILD`를 `1`로 만듭니다.
2. Actions → CI → master HEAD 커밋의 실행 → Re-run all jobs. CI가 통과하면 새 CD 실행이 두 이미지를 다시 빌드해 같은 SHA 태그에 올리고(digest가 바뀝니다) 배포합니다. 다음 머지를 기다려도 됩니다.
3. 끝나면 `CD_FORCE_BUILD`를 지웁니다. 그대로 두면 머지마다 두 이미지를 모두 빌드합니다.

CD의 수동 실행(Run workflow)은 롤백 전용(`image_tag` 입력)이라 빌드하지 않습니다. 강제 빌드를 위한 별도 입력은 두지 않았습니다. 수동 실행은 지금 build-push를 건너뛰는 구조라, 빌드 경로를 더하면 master HEAD 확인·롤백 입력과의 분리를 새로 짜야 합니다. 14일 상한과 위 절차로 충분하다고 봤습니다.

retag의 영향:

- 이미지 라벨 `org.opencontainers.image.revision`은 **실제로 빌드한 커밋**을 가리킵니다. 배포 커밋 SHA와 다를 수 있습니다.
- retag된 SHA 태그들은 GHCR 패키지 버전 하나를 함께 씁니다. 패키지 버전을 지울 때 주의할 점은 위 [롤백](#cd-자동-배포)의 "GHCR 정리는 태그 단위로"에 있습니다.
- 빌드 설정을 바꿀 때는 `plan-images.sh`의 `APP_INPUTS`·`WEB_INPUTS`도 같이 맞춥니다. 입력에 `cd.yml`이 있으므로 설정을 바꾼 머지는 두 이미지를 다시 빌드합니다.
- 서버의 compose는 이미지 태그(`${IMAGE_TAG}`)가 바뀌므로 retag여도 app·nginx 컨테이너를 다시 만듭니다. 지금까지의 배포와 같은 동작입니다.
- 판단 결과(이미지별 build/retag/keep, 기준 커밋, 이유)는 CD 실행의 `Plan image builds` 단계 로그와 실행 요약(Summary)의 표에 남습니다. 레지스트리 조회 경고도 이 단계에 붙습니다.

### 최초 1회 설정

CD 워크플로가 master에 들어가는 순간부터 머지마다 배포가 실행되므로, 아래 설정은 CD를 머지하기 전에 끝내 둡니다.

| 위치 | 이름 | 값 |
|------|------|----|
| GitHub Environment `production` secret | `DEPLOY_HOST` | EC2 Elastic IP 또는 호스트명. 주소만 넣는다(`ec2-user@`, `https://`, 앞뒤 공백 없이) |
| | `DEPLOY_USER` | SSH 접속 사용자 |
| | `DEPLOY_SSH_KEY` | 배포 전용 SSH 개인키(이 용도로만 새로 만든 키) |
| | `DEPLOY_KNOWN_HOSTS` | 서버 호스트 키. **`DEPLOY_HOST`와 같은 주소로** `ssh-keyscan -t ed25519 <DEPLOY_HOST>`를 실행하고, 서버의 `ssh-keygen -lf /etc/ssh/ssh_host_ed25519_key.pub` 지문과 대조한 뒤 등록. IP로 스캔하고 도메인으로 접속하면 `Host key verification failed`가 난다 |
| GitHub Environment `production` variable | `DEPLOY_PATH` | 서버의 저장소 절대 경로(서버의 저장소 폴더에서 `pwd` 결과) |
| | `DEPLOY_HEALTHCHECK_URL` | 스모크 테스트 URL: `https://<도메인>/api/auth/csrf`. nginx 를 거쳐 Spring 까지 가고(204), 외부 API·DB 를 부르지 않는 공개 GET 이다. 홈 `/`는 SPA 전환 뒤 nginx 의 정적 파일이라 Spring 이 죽어도 200 이므로 쓰지 않는다 |

- 서버: 배포 전용 공개키를 `DEPLOY_USER`의 `~/.ssh/authorized_keys`에 추가합니다. 이 사용자는 `docker` 명령을 쓸 수 있어야 합니다.
- 보안 그룹: GitHub 호스티드 러너는 IP가 고정되지 않아 22번 포트를 러너에 열어야 합니다. 키 인증만 허용하고(`PasswordAuthentication no`) 배포 키는 이 용도로만 씁니다.
- GHCR: 처음 올린 패키지는 비공개입니다. 패키지 설정에서 Public으로 바꾸거나, 서버에서 `read:packages` 권한 토큰으로 `docker login ghcr.io`를 한 번 실행합니다. 웹 이미지 `movierecord-web`은 앱 이미지와 별개 패키지라서 처음 CD가 올린 뒤 같은 설정이 한 번 더 필요합니다. 서버가 받을 수 없으면 그 배포는 웹 이미지 pull 단계에서 서버를 건드리지 않고 멈추므로, 설정 후 같은 SHA로 Run workflow를 다시 실행합니다.
- 서버 저장소에서 직접 고친 추적 파일이 배포 커밋 사이에 바뀌었다면 checkout이 실패해 배포가 멈춥니다. 서버 전용 값은 `.env`처럼 추적하지 않는 파일에 둡니다.
- 서버 저장소는 배포할 때마다 해당 커밋으로 detached checkout됩니다. 서버에서 `git pull`로 배포하던 방식은 더 쓰지 않습니다.

## 수동 배포

`.env` 파일에 환경 변수를 작성한 뒤 실행합니다. Nginx가 80 포트를 받아 443으로 리다이렉트하고 앱 서버로 프록시합니다. `DEMO_PASSWORD`를 `.env`에 넣으면 기동 시 체험용 `demo` 계정(ROLE_USER, ACTIVE)이 생성되고, 없으면 건너뜁니다.

선택 값 `GOOGLE_OAUTH_SCOPE`는 Google 로그인에 요청하는 범위입니다. 없으면 `openid`만 요청합니다(회원 식별자 `sub`만 받습니다). Google 문서는 `openid`와 함께 `profile`·`email` 중 하나를 요구한다고 적고 있어, `openid`만으로 로그인이 안 되면 `.env`에 `GOOGLE_OAUTH_SCOPE=openid,email`을 넣고 앱을 다시 띄웁니다. 그때도 서버는 이메일을 읽거나 저장하지 않습니다([인증 설계](auth.md)).

**V4 마이그레이션(실명 파기, 이용 정지 상태값)**: `V4__drop_real_name_and_rename_suspended.sql`은 `users.full_name`을 모두 NULL 로 지우고(되돌릴 수 없음, 백업으로만 복구) 상태값 `WITHDRAWN`을 `SUSPENDED`로 바꿉니다. 이 버전을 배포한 뒤 그 이전 커밋으로 롤백할 때는 이전 앱이 `SUSPENDED`를 읽지 못하므로, 롤백 전에 DB 에서 `UPDATE users SET status = 'WITHDRAWN' WHERE status = 'SUSPENDED';`를 먼저 실행합니다. 지운 실명은 롤백해도 돌아오지 않습니다(이전 앱도 뜨지만 관리자 목록의 이름 칸이 빕니다).

CD를 거치지 않고 서버에서 직접 배포할 때도 CD와 같은 스크립트를 씁니다. GHCR에 올라간 이미지를 받으므로 서버에서 빌드하지 않습니다. 서버 저장소는 마지막 배포 커밋으로 checkout되어 있어서, 롤백한 상태라면 디스크의 `scripts/deploy.sh`가 옛 버전(예: 웹 이미지를 모르는 버전)일 수 있습니다. CD처럼 master의 최신 스크립트를 실행합니다.

```bash
git fetch origin && git show origin/master:scripts/deploy.sh | bash -s -- <40자 커밋 SHA> "$(pwd)"
```

GHCR을 쓸 수 없을 때는 서버에서 직접 빌드할 수 있습니다. 빌드 설정은 수동 빌드 전용 override인 `docker-compose.build.yml`에 있으므로 저장소 루트에서 두 파일을 함께 지정합니다.

```bash
docker compose -f docker-compose.yml -f docker-compose.build.yml up -d --build
```

compose가 앱 이미지는 `backend/`, 웹 이미지는 `frontend/`를 빌드 컨텍스트로, 둘 다 `api/`를 named context `api`로 씁니다(`additional_contexts`). 웹 이미지만 다시 빌드하려면 `docker compose -f docker-compose.yml -f docker-compose.build.yml build nginx`를 씁니다. 이 기능은 Docker Compose v2.17.0 이상에서 동작합니다([v2.17.0 릴리스 노트](https://github.com/docker/compose/releases/tag/v2.17.0), [docker/compose#10369](https://github.com/docker/compose/pull/10369)). 기본 `docker-compose.yml`에는 `image:`만 있어 CD(`scripts/deploy.sh`의 `docker compose up -d --no-build`)는 서버의 Compose 버전과 관계없이 그대로 동작합니다. 빌드 중 운영 앱과 메모리를 나눠 쓰므로 swap이 늘 수 있습니다.

마이그레이션이 포함된 배포는 다음 순서로 진행합니다.

1. 배포 직전 전체 백업: 정기 백업이 있어도 그 뒤의 변경까지 남도록 따로 실행합니다. 서버의 저장소 디렉터리에서, 백업 디렉터리를 소유한 배포 계정(Docker를 쓸 수 있는 계정)으로 실행하고 출력이 `done`으로 끝나는지 확인합니다.

   ```bash
   BACKUP_KEEP=1000 bash scripts/mysql-backup.sh /srv/movierecord-backup
   ```

   회원 데이터가 든 파일이므로 저장소 디렉터리가 아니라 백업 디렉터리에 권한 600으로 남깁니다. `BACKUP_KEEP`를 크게 주는 것은 이 실행이 기존 백업을 지우지 않게 하기 위해서입니다. 이 파일도 다음 정기 백업의 보관 개수 정리 대상이므로, 오래 두려면 다른 이름으로 옮겨 둡니다. `BACKUP_S3_BUCKET`을 주지 않으면 로컬에만 남습니다. 백업 디렉터리 준비는 [backup.md의 설치 절차](backup.md#1-백업-디렉터리), 복구는 [장애 복구](backup.md#장애-복구)를 따릅니다.
2. CD 또는 `scripts/deploy.sh`로 기동. Flyway가 새 버전을 적용한 뒤 Hibernate가 검증합니다.
3. 적용 결과 확인: `docker compose exec mysql sh -c 'mysql -uroot -p"$MYSQL_ROOT_PASSWORD" "$MYSQL_DATABASE" -e "SELECT version, description, type, success FROM flyway_schema_history"'`
4. 홈, 로그인, 감상 기록 페이지 스모크 테스트

기동 로그에 "Using MySQL 8.4 which is newer than the version Flyway has been verified with" 경고가 한 줄 남는 것은 정상입니다. Flyway 11.14는 MySQL 8.0 이상을 지원하며 8.1보다 새 버전에는 경고만 남깁니다.

## 웹 이미지 (nginx + SPA)

운영 nginx 컨테이너는 `nginx:stable`에 React SPA 빌드 결과(`frontend/dist`)를 넣은 웹 이미지(`frontend/Dockerfile`)를 씁니다. nginx는 마스터 프로세스까지 root가 아닌 사용자로 돌고, 컨테이너 안에서는 8080·8443으로 들어 호스트 80·443에서 매핑됩니다([아래](#웹-컨테이너-실행-사용자와-인증서-권한)). nginx가 TLS 종료와 함께 다음처럼 나눠 받습니다([`nginx/default.conf`](../nginx/default.conf)).

| 경로 | 처리 |
|------|------|
| `/`(정확히), `/person/*`, `/movie/*`, `/tv/*`, `/search`(정확히), `/auth/login`, `/auth/signup`, `/records`·`/records/{숫자}`·`/records/new`·`/records/{숫자}/edit`, `/my-page`·`/my-page/records`·`/my-page/profile`, `/admin/members`(정확히)의 GET·HEAD | SPA `index.html`(이미지 안 정적 파일, `Cache-Control: no-cache`) |
| 위 SPA 화면 경로의 POST 등 나머지 메서드 | nginx가 405로 끝낸다(Spring으로 보내지 않는다). `/auth/login`·`/auth/signup`의 POST만 같은 화면으로 303 |
| `/spa-assets/*` | 빌드 자산(해시 파일명, 1년 `immutable` 캐시, JS·CSS gzip) |
| `/images/*` | 헤더·푸터 로고(`frontend/public/images/`, 이미지 안 정적 파일, `Cache-Control: no-cache` + ETag·Last-Modified 재검증). 없는 파일은 404이고 Spring으로 보내지 않는다 |
| `/api/**`(정확히 `/api` 포함), `/oauth2/*`, `/login/oauth2/*`, `POST /auth/logout` | Spring(app:8080)으로 프록시. 응답(404 포함)을 그대로 넘긴다. 로그인·회원가입 POST 레이트리밋도 그대로 |
| 그 밖의 모든 경로 | Spring으로 프록시. Spring이 404를 주면 SPA `index.html`을 **404 상태**로 준다(SPA의 "페이지를 찾을 수 없어요" 화면, 보안 헤더·`Cache-Control: no-cache`). 404가 아닌 응답은 그대로 넘긴다 |

nginx가 직접 주는 SPA 응답에는 [`nginx/snippets/spa-security-headers.conf`](../nginx/snippets/spa-security-headers.conf)의 보안 헤더가 붙습니다. Spring Security가 HTML 응답에 붙이는 것과 같은 값(`X-Content-Type-Options`, `X-Frame-Options: SAMEORIGIN`, `X-XSS-Protection: 0`, HSTS)에 `Referrer-Policy`와 CSP를 더했습니다. 자세한 규칙은 [frontend/README.md](../frontend/README.md#nginx-전환-체크리스트-적용됨)에 있습니다.

**Spring으로 보내는 전달 헤더**는 네 프록시 location이 함께 include하는 [`nginx/snippets/proxy-to-app.conf`](../nginx/snippets/proxy-to-app.conf)에 모았습니다. 운영 Spring은 `server.forward-headers-strategy=framework`라 이 헤더로 요청 URL(스킴·호스트·포트·접두사)과 클라이언트 주소를 정하고, 리다이렉트 주소와 OAuth2 `redirect-uri`(`{baseUrl}`)를 만듭니다. 그래서 클라이언트가 보낸 값은 넘기지 않고 nginx가 정합니다.

| 헤더 | 값 |
|------|----|
| `Host` | 요청의 Host 그대로 |
| `X-Real-IP` | nginx가 본 클라이언트 주소(`$remote_addr`) |
| `X-Forwarded-Proto` | `$scheme`(https) |
| `X-Forwarded-Host` | `www.mu-ra-bel.com`이면 그대로, 그 밖의 Host(IP 직접 접속 등)는 `mu-ra-bel.com` |
| `X-Forwarded-For` | nginx가 본 클라이언트 주소 하나(`$remote_addr`). 클라이언트가 보낸 목록을 이어 붙이지 않는다 |
| `X-Forwarded-Port`, `X-Forwarded-Prefix`, `X-Forwarded-Ssl`, `Forwarded` | 보내지 않음(포트는 Host와 Proto로 정해져 https 기본 443. `Forwarded`는 있으면 `X-Forwarded-*`보다 우선한다) |

nginx가 맨 앞에서 TLS를 종단한다는 전제입니다. 앞에 로드밸런서나 CDN을 두면 `X-Forwarded-For`·`X-Forwarded-Proto`를 다시 정해야 합니다.

**nginx가 직접 만드는 리다이렉트**: 80·443 server 모두 `absolute_redirect off`라 끝 `/` 301, 예전 폼 POST의 303 같은 리다이렉트의 `Location`이 상대 경로(`/auth/login` 등)입니다. 80 → 443 리다이렉트는 `X-Forwarded-Host`와 같은 `$app_forwarded_host`(두 도메인만 그대로, 그 밖은 `mu-ra-bel.com`)로 만들고, ACME 확인 경로(`/.well-known/acme-challenge/`)는 https로 리다이렉트하지 않습니다(디렉터리를 끝 `/` 없이 요청할 때만 상대 경로 301). 웹 스모크가 임의 Host를 보내도 `Location`에 그 Host가 나오지 않는지 확인합니다.

**Spring은 정적 파일을 내주지 않습니다**: 서버 렌더링 화면을 지우며 `static/`도 지웠고 리소스 핸들러를 껐습니다(`spring.web.resources.add-mappings=false`). Spring 응답은 API·리다이렉트·오류뿐이고 Spring Security 기본값(`Cache-Control: no-store`)을 그대로 씁니다. 화면·빌드 자산·로고는 위 표대로 nginx가 웹 이미지에서 줍니다. 처리기가 없는 경로에 Spring이 주는 404는 `Problem` JSON이고, nginx가 이를 SPA 404 화면으로 바꿉니다(로그인 여부와 관계없이 404이며 로그인 화면으로 302를 보내지 않습니다).

**운영 설정은 이미지에 굽지 않고 마운트합니다.** `docker-compose.yml`이 `nginx/default.conf`와 `nginx/snippets/`를 서버 저장소에서 마운트합니다(certbot webroot·인증서 마운트도 그대로입니다). 이유는 다음과 같습니다.

- 설정이 배포 커밋의 checkout과 함께 바뀌는 지금 운영 방식이 그대로 유지됩니다. 롤백하면 설정도 그 커밋으로 돌아갑니다.
- CI `nginx-config` 잡이 검증하는 파일과 운영이 읽는 파일이 같습니다.
- 운영 설정은 인증서·`app` 호스트가 있어야 뜨므로, 굽게 되면 이미지를 단독으로 띄워 볼 수 없습니다. 이미지 안에는 단독 확인용 최소 설정(`frontend/nginx.conf`)만 두고 운영에서는 마운트로 덮습니다.
- 웹 이미지 빌드 컨텍스트(`frontend/`) 밖의 파일을 이미지에 넣으려면 named context가 하나 더 필요합니다.

nginx 서비스의 이미지 태그(`${IMAGE_TAG}`)가 커밋마다 바뀌므로 **배포할 때마다 nginx 컨테이너도 새로 만들어지고, 그동안 80·443 연결이 수 초 끊깁니다**(이전 컨테이너 정지부터 새 컨테이너 기동까지). 같은 배포에서 app 재시작 동안 Spring 경로가 502를 내는 시간보다는 짧습니다. 새 컨테이너가 설정 오류로 뜨지 못하는 일을 막기 위해 배포 스크립트가 checkout 전에 배포 커밋의 설정과 이미지로 `nginx -t`를 먼저 돌립니다.

배포 후 확인(읽기 전용):

```bash
curl -sI https://<도메인>/person/<인물 ID>        # 200, content-type text/html, CSP·X-Frame-Options 등 보안 헤더, cache-control: no-cache
curl -sI https://<도메인>/records                 # 위와 같음(SPA 목록)
curl -sI https://<도메인>/records/new             # 위와 같음(SPA 작성 화면. 로그인 확인은 화면이 한다)
curl -sI https://<도메인>/my-page                 # 위와 같음(SPA 마이페이지. 로그인 확인은 화면이 한다)
curl -sI https://<도메인>/admin/members           # 위와 같음(SPA 회원 관리. 관리자 확인은 화면과 API 가 한다)
curl -sI https://<도메인>/admin/users             # 404 + text/html(SPA 404 화면. 예전 서버 화면의 리다이렉트는 없앴다)
curl -sI https://<도메인>/spa-assets/<파일명>     # cache-control: public, max-age=31536000, immutable
curl -sI https://<도메인>/                         # 200, text/html, cache-control: no-cache(SPA 홈)
curl -sI https://<도메인>/images/murabel_logo.png  # 200, content-type image/png, cache-control: no-cache, etag(nginx. 푸터의 tmdb-logo.svg 도 같다)
curl -sI https://<도메인>/images/no-such-file.png  # 404(nginx)
curl -s -o /dev/null -w '%{http_code}\n' -X POST https://<도메인>/records   # 405(nginx. Spring 으로 가지 않는다)
curl -sI https://<도메인>/no-such-page            # 404 + text/html + cache-control: no-cache(SPA 404 화면). 로그인 여부와 관계없다
curl -s https://<도메인>/api/no-such-api          # Problem JSON(Spring 응답 그대로. 비로그인이면 401)
curl -sI https://<도메인>/css/style.css           # 404 + text/html(SPA 404 화면. 서버 렌더링 정적 파일은 지웠다)
curl -sI http://<도메인>/records                  # 301, location: https://<도메인>/records
docker logs movierecord-nginx 2>&1 | grep -E 'emerg|alert|crit'   # 출력이 없어야 한다
docker compose exec -T nginx id                    # uid=10002(movierecord-web) gid=10002(movierecord-web) (서버 저장소에서)
docker compose exec -T nginx grep -E '^(Name|Uid|Gid):' /proc/1/status   # Name: nginx, Uid·Gid 네 값 모두 10002(마스터)
docker compose ps nginx                            # 포트: 80->8080/tcp, 443->8443/tcp
```

nginx 로그는 awslogs 드라이버로 CloudWatch(`/movierecord/nginx`)에 갑니다. 서버의 Docker가 `docker logs`로 읽지 못하면 CloudWatch 로그 그룹에서 확인합니다.

### 웹 컨테이너 실행 사용자와 인증서 권한

웹 컨테이너는 nginx 마스터 프로세스까지 root가 아닌 전용 사용자 `movierecord-web`(UID/GID **10002** 고정, `USER 10002:10002`)로 실행합니다. 요청을 처리하는 worker도 같은 사용자입니다. 앱 이미지(10001)와 다른 번호이고, 베이스 이미지의 `nginx` 사용자(101)는 쓰지 않습니다. 호스트의 인증서에 이 GID로 읽기 권한을 주므로, 호스트의 시스템 그룹과 겹치기 쉬운 낮은 번호를 피했습니다.

| 항목 | 내용 |
|------|------|
| 컨테이너 안 포트 | 1024 미만 포트에 바인드할 수 없어 `8080`(http)·`8443`(https)으로 듣습니다(`nginx/default.conf`의 `listen`). 호스트 쪽은 compose 포트 매핑(`80:8080`, `443:8443`)으로 80·443 그대로라 외부 주소와 `DEPLOY_HEALTHCHECK_URL`은 바뀌지 않습니다. 이미지 단독 확인용 설정(`frontend/nginx.conf`)도 8080입니다 |
| pid 파일 | root만 쓸 수 있는 `/run` 대신 `/tmp/nginx.pid`. 이미지가 `nginx.conf`의 `pid`를 바꾸고, root 마스터에서만 의미가 있는 `user` 지시어를 지웁니다. 배포 스크립트의 기동 확인은 롤백 대상 이미지에 따라 `/tmp/nginx.pid`와 `/run/nginx.pid` 중 있는 쪽을 봅니다 |
| 쓰는 곳 | 요청 본문·프록시 임시 파일(`/var/cache/nginx/*_temp`, 이미지에서 이 사용자 소유)과 `/tmp`. 로그는 표준 출력·오류(awslogs)로만 나갑니다. 설정·정적 파일은 root 소유라 읽기만 합니다 |
| 읽는 마운트 | `nginx/default.conf`, `nginx/snippets/`, certbot webroot(`docker/certbot/www`), 인증서(`docker/certbot/conf` → `/etc/letsencrypt`). 모두 UID 또는 GID 10002가 읽을 수 있어야 합니다 |

컨테이너 안 포트를 바꾸는 대신 검토한 방법은 다음과 같습니다.

- `net.ipv4.ip_unprivileged_port_start` sysctl(compose `sysctls`)로 컨테이너 안에서도 80·443에 바인드하게 하기: 이미지만으로는 동작이 정해지지 않고 실행 설정에 기댑니다. 웹 스모크, 배포 전 `nginx -t` 검증처럼 이미지를 띄우는 곳마다 같은 설정을 맞춰야 합니다.
- nginx 실행 파일에 `cap_net_bind_service` 파일 capability 주기: 이미지에 `setcap`(libcap 도구)을 더 설치해야 하고, 특권 하나가 계속 남으며, `no-new-privileges` 실행 옵션과 함께 쓰면 capability가 붙지 않습니다.
- 비root용 별도 베이스 이미지(`nginxinc/nginx-unprivileged` 등): 새 의존성이 생기므로 쓰지 않고, 공식 `nginx:stable`에 같은 조정(포트·pid·임시 경로·`USER`)을 직접 했습니다.

**인증서 권한(운영 서버, 1회)**: certbot이 만드는 Let's Encrypt 디렉터리는 보통 root만 읽을 수 있습니다(`live/`·`archive/` 0700, 개인 키 0600). 소유자는 root로 두고 GID 10002에 읽기 권한만 줍니다. `live/<도메인>/*.pem`은 `archive/<도메인>/`의 파일을 가리키는 심볼릭 링크라 두 쪽 디렉터리 모두 들어갈 수 있어야 합니다. 서버 저장소 루트에서:

```bash
# 지금 값 확인(숫자 ID로)
sudo ls -lnd docker/certbot/conf docker/certbot/conf/live docker/certbot/conf/archive \
  docker/certbot/conf/live/mu-ra-bel.com docker/certbot/conf/archive/mu-ra-bel.com docker/certbot/www
sudo ls -ln docker/certbot/conf/archive/mu-ra-bel.com
getent group 10002                                 # 호스트에 같은 GID 그룹이 있으면 그 그룹 사용자도 키를 읽게 된다

# GID 10002 에 읽기 권한. archive 디렉터리를 일반 사용자가 못 읽으면 * 가 펼쳐지지 않으므로 glob 은 sudo sh 안에서 쓴다.
sudo chgrp 10002 docker/certbot/conf/live docker/certbot/conf/archive \
  docker/certbot/conf/live/mu-ra-bel.com docker/certbot/conf/archive/mu-ra-bel.com
sudo chmod 0750 docker/certbot/conf/live docker/certbot/conf/archive \
  docker/certbot/conf/live/mu-ra-bel.com docker/certbot/conf/archive/mu-ra-bel.com
sudo sh -c 'cd docker/certbot/conf/archive/mu-ra-bel.com && chgrp 10002 ./*.pem && chmod 0640 ./privkey*.pem'

# UID/GID 10002 로 읽히는지(키 내용은 출력하지 않는다). 지금 서버에 있는 웹 이미지의 sh 를 빌려 쓴다.
docker run --rm --network none --user 10002:10002 --entrypoint sh \
  -v "$PWD/docker/certbot/conf:/etc/letsencrypt:ro" -v "$PWD/docker/certbot/www:/var/www/certbot:ro" \
  ghcr.io/potatocompletion/movierecord-web:latest -c \
  'test -r /etc/letsencrypt/live/mu-ra-bel.com/fullchain.pem && test -r /etc/letsencrypt/live/mu-ra-bel.com/privkey.pem && test -x /var/www/certbot && echo OK'
```

- `docker/certbot/conf` 자체와 `docker/certbot/www`는 다른 사용자도 들어갈 수 있어야 합니다(보통 0755). `nginx/default.conf`와 `nginx/snippets/`도 다른 사용자가 읽을 수 있어야 합니다(git checkout의 기본 0644·0755).
- 권한을 맞추지 않은 채 배포되면 배포 스크립트의 checkout 전 `nginx -t`(새 웹 이미지, UID 10002)가 키를 읽지 못해 실패하고, 서버를 건드리지 않고 멈춥니다. 권한을 맞춘 뒤 같은 SHA로 다시 배포합니다.
- **갱신**: certbot은 갱신으로 새 개인 키(`privkeyN.pem`)를 만들 때 이전 키의 그룹과 그룹 권한을 이어받으므로 한 번 맞추면 유지됩니다. 서버의 certbot 버전과 갱신 방식(cron·systemd timer·컨테이너)에 따라 다를 수 있으니 첫 갱신 뒤 `sudo ls -ln docker/certbot/conf/archive/mu-ra-bel.com`으로 최신 키가 GID 10002·0640인지 확인합니다. 갱신 훅이 키 권한을 다시 바꾸거나(`chmod 600` 등) 인증서를 다른 곳에 복사한다면 같이 고칩니다. 훅의 `docker exec movierecord-nginx nginx -s reload`·`docker compose restart nginx`는 그대로 동작합니다(exec는 이미지의 사용자 10002로 돌고, 마스터와 같은 사용자라 신호를 보낼 수 있습니다).
- 컨테이너 안에서 root 권한이 필요하면(디버깅) `docker compose exec -u root nginx ...`를 씁니다.

## 스키마 마이그레이션 (Flyway)

스키마는 `backend/src/main/resources/db/migration/V{n}__{설명}.sql` 로만 변경합니다. 앱이 기동할 때 Flyway가 미적용 버전을 순서대로 실행하고 `flyway_schema_history`에 기록하며, 그다음 Hibernate가 엔티티와 스키마를 검증합니다(`spring.jpa.hibernate.ddl-auto=validate`, 공통 설정). 로컬 H2(`MODE=MySQL`)와 테스트도 같은 파일로 스키마를 만들므로 문법 오류와 엔티티 불일치는 로컬에서 바로 드러납니다. 다만 H2는 MySQL 고유 동작(FK 보조 인덱스 자동 생성, 콜레이션 등)까지 재현하지 않으므로 MySQL 전용 구문은 따로 확인합니다.

- 엔티티를 바꾸면 같은 커밋에 `V{n+1}__*.sql`을 추가합니다. 기동 시 마이그레이션이 검증보다 먼저 실행되므로 컬럼 추가는 순서 문제가 없습니다. 컬럼 삭제는 앱 롤백 시 복구할 수 없으므로 한 배포 뒤로 미룹니다.
- 이미 배포된 버전 파일은 수정하지 않습니다. 체크섬이 달라져 기동에 실패합니다.
- 테스트는 컨텍스트마다 다른 이름의 인메모리 H2에 Flyway로 스키마를 만듭니다(`application-test.properties`). `@DataJpaTest`가 MODE 없는 임베디드 DB로 바꾸지 않도록 `spring.test.database.replace=none`을 둡니다.

**도입 이력**

| 버전 | 내용 |
|------|------|
| V1 | 초기 스키마. 운영 MySQL 8.4 덤프 기준. 운영 DB는 Flyway 이전에 만들어졌으므로 2026-09-17 첫 배포에서 V1을 실행하지 않고 baseline(version 1)으로 등록했습니다(`baseline-on-migrate`, 이후 제거) |
| V2 | 엔티티 없이 운영에만 남아 있던 잔재 테이블 `daily_box_office` 삭제. 이후 운영 스키마와 새 설치 스키마가 동일해졌습니다 |
| V3 | `refresh_tokens.user_id` 인덱스 `idx_refresh_token_user` 추가. 사용자 단위 리프레시 토큰 폐기(회원 탈퇴 처리)가 전체 스캔을 하지 않게 합니다. 단일 컬럼으로 두어 재발급·로그아웃마다 바뀌는 `revoked_at` 은 인덱스에 넣지 않았습니다. MySQL 8.4 에서는 online DDL(테이블 읽기·쓰기를 막지 않음)로 적용됩니다 |

## 이미지 빌드

멀티스테이지 `backend/Dockerfile`로 `eclipse-temurin:21-jdk`에서 빌드하고, 최종 이미지는 `eclipse-temurin:21-jre`만 포함합니다. JDK·소스코드·Gradle 캐시가 배포 이미지에 포함되지 않아 이미지 크기를 줄입니다.

```dockerfile
FROM eclipse-temurin:21-jdk AS builder
COPY gradlew settings.gradle build.gradle gradle.properties ./
COPY gradle gradle
RUN chmod +x ./gradlew && ./gradlew resolveDependencies   # 의존성 레이어
COPY . .
RUN ./gradlew clean bootJar -x test

FROM eclipse-temurin:21-jre   # 런타임 이미지만 배포
COPY --from=builder /app/build/libs/*.jar app.jar
```

빌더 스테이지는 의존성 레이어와 소스 레이어로 나뉩니다. `resolveDependencies`(`build.gradle`)는 Gradle 배포판·플러그인과 bootJar가 읽는 구성(컴파일·애너테이션 처리·런타임, bootJar가 빼는 `developmentOnly` 등)의 라이브러리를 받아 둡니다. 테스트 구성은 받지 않습니다. 빌드 스크립트가 바뀌지 않으면 이 레이어는 빌드 캐시에서 재사용되고, 소스만 바뀐 빌드는 소스 레이어부터 다시 돕니다. 최종 이미지에는 빌더 스테이지가 들어가지 않으므로 결과물(jar, 베이스 이미지, 실행 명령)은 레이어를 나누기 전과 같습니다. `build.gradle`에 의존성을 추가했는데 bootJar 단계가 의존성을 내려받는다면 그 구성이 `resolveDependencies` 목록에 빠진 것입니다.

JVM 옵션은 `JAVA_TOOL_OPTIONS` 환경 변수로 주입합니다. Dockerfile을 수정하지 않고 Compose 설정만으로 힙 크기를 조정할 수 있어, 인스턴스 사양이 바뀌어도 이미지 재빌드가 필요 없습니다.

### 실행 사용자

앱 컨테이너는 root가 아닌 전용 사용자 `movierecord`(UID/GID **10001** 고정, `USER 10001:10001`)로 실행합니다. `app.jar`는 root 소유라 앱은 읽기만 합니다. 앱이 쓰는 곳은 컨테이너 안 `/tmp`(`JAVA_TOOL_OPTIONS`의 GC 로그 `/tmp/gc.log`와 OOM 힙 덤프, 내장 Tomcat 임시 디렉터리)뿐이고, 로그는 표준 출력(awslogs)으로만 나갑니다. `/tmp`는 베이스 이미지에서 누구나 쓸 수 있고(1777), app 서비스에는 볼륨·바인드 마운트가 없으므로 호스트 쪽 소유권을 맞출 것이 없습니다. 앞으로 app에 호스트 디렉터리나 볼륨을 마운트해 쓰게 하면 그 경로를 `10001:10001`로 `chown`해야 합니다. 서버에 `docker-compose.override.yml`을 두면 compose가 자동으로 함께 읽으므로, 거기서 app에 마운트를 더할 때도 마찬가지입니다.

- 컨테이너 안에서 root 권한이 필요한 작업(디버깅용 패키지 설치 등)은 `docker compose exec -u root app ...`로 합니다. 힙 덤프는 지금처럼 `docker cp movierecord-app:/tmp/<파일> .`로 꺼냅니다.
- [monitoring.md](monitoring.md)의 헬스 체크(`docker exec movierecord-app curl ...`)는 사용자와 관계없이 그대로 동작합니다.
- 웹 이미지(nginx)는 마스터 프로세스까지 별도 사용자(UID/GID 10002)로 돕니다. 포트·pid 파일·인증서 권한은 [웹 컨테이너 실행 사용자와 인증서 권한](#웹-컨테이너-실행-사용자와-인증서-권한)을 봅니다.

## 컨테이너 시작 순서

`depends_on` + `healthcheck`로 MySQL과 Redis가 완전히 기동한 뒤에만 Spring Boot 컨테이너가 시작됩니다. `mysqladmin ping`을 10초 간격·최대 10회 재시도해 초기화 중 연결 실패를 방지합니다.

Spring Boot 컨테이너(app)에도 healthcheck가 있습니다. 컨테이너 안에서 관리 포트의 readiness 프로브(`curl http://127.0.0.1:9090/actuator/health/readiness`, Spring Boot 4가 기본으로 켜는 health 그룹)를 부릅니다.

| 항목 | 값 | 근거 |
|------|----|------|
| `interval` | 10s | 앱이 준비되면 늦어도 10초 안에 `healthy`로 바뀝니다. MySQL·Redis healthcheck와 같은 주기 |
| `timeout` | 5s | curl은 4초(`--max-time`)에 먼저 끊습니다 |
| `retries` | 3 | 기동 뒤 연속 3회(약 30초) 응답하지 못하면 `unhealthy` |
| `start_period` | 90s | 운영에서 새 앱 컨테이너가 요청을 받기까지 약 25초(CD 스모크 테스트 로그)라 3배 넘게 둡니다. 이 동안의 실패는 retries에 세지 않고, 성공하면 바로 `healthy`가 됩니다 |

- readiness 그룹은 앱의 기동 상태(`readinessState`)만 보고 DB·Redis·외부 API·서킷 상태는 보지 않습니다. 의존 대상이 잠시 흔들려도 `unhealthy`로 뒤집히지 않게 하려는 것이고, 전체 상태(`/actuator/health`)는 [monitoring.md](monitoring.md)의 1분 주기 체크가 지표로 남깁니다.
- 상태는 `docker compose ps`의 `(healthy)`/`(unhealthy)`로 보입니다. `unhealthy`가 돼도 Docker는 컨테이너를 재시작하지 않습니다(`restart: always`는 프로세스가 끝났을 때만 동작).
- nginx는 `depends_on: app`으로 **시작 순서만** 따르고 `condition: service_healthy`는 쓰지 않습니다. nginx는 기동할 때 `app` 이름만 풀리면 되고, healthy를 조건으로 걸면 앱이 healthy가 되지 못할 때 nginx를 새로 만드는 배포에서 SPA 정적 화면까지 뜨지 않으며, `scripts/deploy.sh`의 `docker compose up -d`도 매 배포 앱 기동을 기다리게 됩니다(compose는 의존 조건을 서비스를 시작할 때마다 확인합니다). 지금은 healthcheck를 기다리는 서비스가 없어 배포 시간과 배포 스크립트 동작은 그대로이고, 배포 뒤 앱 응답은 전과 같이 CD 스모크 테스트가 nginx를 거쳐 확인합니다.
