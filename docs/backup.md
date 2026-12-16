# MySQL 백업과 복구

> [← README](../README.md)

## 개요

운영 MySQL(`movierecord-mysql` 컨테이너, 볼륨 `mysql_data`)의 앱 DB 하나를 매일 덤프해 서버 로컬 디렉터리와 S3 에 둡니다.

| 항목 | 값 |
|------|----|
| 스크립트 | [`scripts/mysql-backup.sh`](../scripts/mysql-backup.sh) (백업), [`scripts/mysql-restore-rehearsal.sh`](../scripts/mysql-restore-rehearsal.sh) (복구 리허설) |
| 방식 | 컨테이너 안의 `mysqldump --single-transaction` → gzip. 앱 읽기·쓰기를 막지 않고 InnoDB 스냅샷 하나로 일관되게 읽습니다 |
| 주기 | 매일 04:30 KST (systemd timer) |
| 로컬 보관 | 백업 디렉터리(예: `/srv/movierecord-backup`)에 최근 14개. 스크립트가 정리합니다 |
| 외부 보관 | `BACKUP_S3_BUCKET` 을 설정하면 S3 에 복사합니다. S3 쪽 보관 기간은 버킷 수명주기 규칙이 정합니다(스크립트는 S3 객체를 지우지 않습니다) |
| 파일 | `movierecord-<UTC 시각>.sql.gz` (예: `movierecord-20261215T193000Z.sql.gz`), 권한 600 |
| 복구 시점 | 마지막 백업 시각. 그 뒤의 변경은 복구되지 않습니다(binlog 시점 복구는 다루지 않습니다) |

덤프에 들어가는 것: 앱 DB 의 테이블·데이터(`flyway_schema_history` 포함)·루틴·트리거·이벤트. 들어가지 않는 것: MySQL 계정과 권한. 새 볼륨에서는 mysql 이미지 초기화가 `.env` 의 값으로 DB 와 앱 계정을 다시 만듭니다.

### 스크립트 동작

- 인증정보는 스크립트에도 명령줄에도 없습니다. 컨테이너에 `.env` 로 이미 주입된 `MYSQL_ROOT_PASSWORD`·`MYSQL_DATABASE` 를 컨테이너 안에서 읽어 `MYSQL_PWD` 로 넘기므로 `ps` 에 비밀번호가 보이지 않습니다.
- 숨김 임시 파일(`.movierecord-….sql.gz.partial`)에 쓰고, gzip 무결성과 mysqldump 의 끝 표시(`-- Dump completed`)를 확인한 뒤에만 최종 이름으로 옮깁니다. 실패하면 임시 파일을 지우고 원인을 출력한 뒤 0 이 아닌 코드로 끝납니다.
- 로컬 정리는 로컬 백업이 성공했을 때만, `movierecord-<UTC 시각>.sql.gz` 형식의 파일에만 적용합니다. 이름이 다른 파일(수동 백업)은 건드리지 않습니다.
- S3 복사가 실패하거나 aws cli 가 없으면 로컬 백업은 남기고 0 이 아닌 코드로 끝납니다. `BACKUP_S3_BUCKET` 이 비어 있으면 S3 단계를 건너뜁니다.
- 같은 디렉터리에 두 번 겹쳐 실행되지 않도록 `flock` 으로 잠급니다.

환경변수(모두 선택):

| 변수 | 기본값 | 설명 |
|------|--------|------|
| `BACKUP_KEEP` | `14` | 남길 로컬 백업 개수 |
| `BACKUP_S3_BUCKET` | (비어 있음) | S3 버킷 이름. 비어 있으면 로컬만 |
| `BACKUP_S3_PREFIX` | `mysql/` | 버킷 안의 키 접두사 |
| `MYSQL_CONTAINER` | `movierecord-mysql` | 덤프할 컨테이너 |
| `AWS_CLI` | `aws` | aws cli 실행 파일 |

CI 의 `mysql-backup` 잡이 일회용 mysql:8.4 컨테이너로 덤프→복원 왕복, 권한, 보관 정리, S3 호출, 실패 경로를 확인합니다([`scripts/ci/mysql-backup.test.sh`](../scripts/ci/mysql-backup.test.sh)).

## 설치 (최초 1회, 운영 서버)

아래 `<…>` 는 자리표시자입니다. 실제 값은 저장소에 쓰지 않습니다. 스크립트는 서버의 저장소 작업 트리에 있으므로 배포 때마다 함께 갱신됩니다.

### 1. 백업 디렉터리

배포 계정(Docker 를 쓸 수 있는 계정)이 소유하고 그 계정만 읽을 수 있게 만듭니다.

```bash
sudo install -d -m 700 -o <배포 계정> -g <배포 계정> /srv/movierecord-backup
df -h /srv/movierecord-backup   # 백업 1개 크기 × 14 이상 여유가 있는지
```

### 2. S3 (외부 복사)

1. 버킷을 준비합니다: 퍼블릭 액세스 차단 켬, 기본 암호화(SSE-S3) 켬. 버전 관리를 켜 두면 서버가 침해돼 같은 키를 덮어써도 이전 버전이 남습니다.
2. 수명주기 규칙(접두사 `mysql/`): 현재 버전 만료(예: 30일, 보관 정책에 맞게), 버전 관리를 켰다면 이전 버전 만료(예: 7일), 완료되지 않은 멀티파트 업로드 중단(1일).
3. EC2 인스턴스 역할에 그 접두사에만 쓰기 권한을 줍니다. 읽기·삭제·목록 권한은 주지 않습니다(서버가 침해돼도 백업을 읽거나 지울 수 없게). 복구 때 내려받기는 별도의 관리자 자격 증명으로 합니다.

   ```json
   {
     "Version": "2012-10-17",
     "Statement": [
       {
         "Effect": "Allow",
         "Action": ["s3:PutObject", "s3:AbortMultipartUpload"],
         "Resource": "arn:aws:s3:::<버킷>/mysql/*"
       }
     ]
   }
   ```

   버킷 기본 암호화를 SSE-KMS 로 했다면 해당 KMS 키의 `kms:GenerateDataKey` 도 필요합니다.
4. 서버에 aws cli 가 있는지 확인합니다: `aws --version`. 없으면 설치합니다(Amazon Linux 2023 은 `sudo dnf install -y awscli-2` — 확인 필요). 없는 채로 `BACKUP_S3_BUCKET` 을 설정하면 백업은 로컬에만 남고 실행은 실패로 기록됩니다.

### 3. 설정 파일

비밀이 아닌 설정만 둡니다(DB 비밀번호는 넣지 않습니다. 컨테이너가 이미 갖고 있습니다).

```bash
sudo tee /etc/movierecord-backup.env > /dev/null <<'EOF'
BACKUP_KEEP=14
BACKUP_S3_BUCKET=<버킷>
BACKUP_S3_PREFIX=mysql/
AWS_REGION=<리전>
EOF
sudo chmod 644 /etc/movierecord-backup.env
```

### 4. 매일 04:30 KST 실행 — systemd timer

Amazon Linux 2023 은 cron 이 기본 설치되어 있지 않아, [헬스 체크](monitoring.md#애플리케이션-헬스-체크)처럼 systemd timer 를 씁니다. 실행 결과가 journald 에 남습니다. 앱의 04:00 리프레시 토큰 정리와 겹치지 않는 시각입니다.

```bash
sudo tee /etc/systemd/system/movierecord-mysql-backup.service > /dev/null <<'EOF'
[Unit]
Description=movierecord MySQL backup
After=docker.service
Requires=docker.service

[Service]
Type=oneshot
User=<배포 계정>
EnvironmentFile=/etc/movierecord-backup.env
ExecStart=/usr/bin/bash <저장소 경로>/scripts/mysql-backup.sh /srv/movierecord-backup
EOF

sudo tee /etc/systemd/system/movierecord-mysql-backup.timer > /dev/null <<'EOF'
[Unit]
Description=Daily movierecord MySQL backup

[Timer]
OnCalendar=*-*-* 04:30:00 Asia/Seoul
Persistent=true

[Install]
WantedBy=timers.target
EOF

sudo systemctl daemon-reload
sudo systemctl enable --now movierecord-mysql-backup.timer
systemctl list-timers movierecord-mysql-backup.timer   # 다음 실행 시각 확인
sudo systemctl start movierecord-mysql-backup.service  # 첫 백업을 지금 한 번 실행해 확인
```

`Persistent=true` 는 서버가 꺼져 있어 놓친 실행을 다음 부팅 때 한 번 실행합니다.

### (대안) crontab

cron 을 쓰는 서버라면(예: `cronie` 설치 후) 배포 계정의 crontab 에 등록합니다. `CRON_TZ` 는 cronie 기준입니다.

```cron
CRON_TZ=Asia/Seoul
30 4 * * * set -a; . /etc/movierecord-backup.env; set +a; /usr/bin/bash <저장소 경로>/scripts/mysql-backup.sh /srv/movierecord-backup >> /srv/movierecord-backup/backup.log 2>&1
```

## 백업 확인

```bash
# 마지막 실행 결과(성공이면 "done" 으로 끝나고, 실패면 ERROR 줄에 원인이 있습니다)
systemctl status movierecord-mysql-backup.service
journalctl -u movierecord-mysql-backup.service --since "2 days ago"

# 로컬 파일: 최근 것이 있는지, 권한이 -rw------- 인지, 크기가 갑자기 줄지 않았는지
ls -l /srv/movierecord-backup/

# 파일 하나 점검: 압축이 온전한지, 덤프가 끝까지 쓰였는지
f=$(ls -1 /srv/movierecord-backup/movierecord-*Z.sql.gz | tail -n 1)
gzip -t "$f" && gzip -dc "$f" | tail -n 1      # "-- Dump completed on …"
```

S3 에 올라갔는지는 인스턴스 역할에 목록 권한이 없으므로 콘솔이나 관리자 자격 증명으로 봅니다(`aws s3 ls s3://<버킷>/mysql/`).

파일이 있다는 것만으로는 복원된다는 보장이 없습니다. 아래 복구 리허설을 정기적으로(예: 월 1회, MySQL 버전을 바꾼 뒤) 합니다.

## 복구 리허설

운영 컨테이너·볼륨은 건드리지 않고 **일회용 mysql 컨테이너**에 백업을 복원해 확인한 뒤 지웁니다. `mysql-restore-rehearsal.sh` 가 이 과정을 합니다.

- 임시 컨테이너는 네트워크 없이(`--network none`) 뜨고, 끝나면(실패·중단 포함) 컨테이너와 익명 볼륨을 지웁니다.
- 운영 서버에서 돌리면 메모리를 더 씁니다(기본 한도 512m, `REHEARSAL_MEMORY` 로 조정). 트래픽이 적은 시간에 `free -m` 으로 여유를 보고 실행합니다. 다른 호스트에서 한다면 백업 파일을 관리 권한이 있는 격리된 호스트(예: 같은 계정의 임시 인스턴스)로 S3 에서 내려받아 쓰고, 끝나면 지웁니다. 회원 데이터가 들어 있으므로 개인 PC 로 복사하지 않습니다.

1. 복원 리허설 실행

   ```bash
   cd <저장소 경로>
   f=$(ls -1 /srv/movierecord-backup/movierecord-*Z.sql.gz | tail -n 1)
   bash scripts/mysql-restore-rehearsal.sh "$f"
   ```

   테이블별 정확한 행 수(`table<TAB>rows`)와 Flyway 의 마지막 성공 마이그레이션이 출력되고 `rehearsal OK` 로 끝나야 합니다. 테이블이 없거나 복원이 실패하면 0 이 아닌 코드로 끝납니다.

2. 운영 값과 비교 (읽기 전용 조회)

   ```bash
   docker exec -i movierecord-mysql sh -s <<'EOF'
   export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"
   q() { mysql -h 127.0.0.1 -uroot -N -B "$MYSQL_DATABASE" -e "$1"; }
   for t in $(q "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE' ORDER BY table_name"); do
     printf '%s\t%s\n' "$t" "$(q "SELECT COUNT(*) FROM \`$t\`")"
   done
   q "SELECT version, description FROM flyway_schema_history WHERE success = 1 AND version IS NOT NULL ORDER BY installed_rank DESC LIMIT 1"
   EOF
   ```

   - 테이블 목록과 Flyway 버전이 같아야 합니다(백업 뒤 마이그레이션이 든 배포가 있었다면 그만큼 다릅니다).
   - 행 수는 백업 시각 이후의 변경만큼 다를 수 있습니다. 비어 있으면 안 되는 테이블이 0 이거나, 차이가 하루치 변경으로 설명되지 않으면 실패로 보고 원인을 찾습니다.

3. 결과 기록: 날짜, 백업 파일 이름, 복원 시간(출력의 `restore finished in …s`), 확인 결과.

4. 정리: 스크립트가 임시 컨테이너를 지웠는지 `docker ps -a --filter name=movierecord-restore-rehearsal` 로 봅니다. 다른 호스트로 옮긴 백업 파일은 지웁니다.

## 장애 복구

**되돌릴 수 없는 단계(`DROP DATABASE`, 볼륨 삭제)가 있습니다.** 실행 전에 대상 컨테이너·볼륨 이름과 복원할 백업 파일을 다시 확인하고, 복원할 파일로 리허설(위 1단계)을 먼저 통과시킵니다. 마지막 백업 이후의 데이터는 잃습니다.

아래 명령은 서버의 저장소 디렉터리(`<저장소 경로>`)에서 실행합니다.

### 공통 준비

1. 복원할 파일을 고릅니다(`ls -l /srv/movierecord-backup/`). 로컬에 없으면 관리자 자격 증명으로 S3 에서 내려받아 권한 600 으로 둡니다.
2. 쓰기를 멈춥니다: `docker compose stop app`. 그동안 nginx 는 SPA 정적 화면만 응답하고 API 는 실패합니다.
3. MySQL 이 떠 있다면 지금 상태도 남깁니다. 보관 정리로 복원할 파일이 지워지지 않도록 `BACKUP_KEEP` 를 크게 줍니다.

   ```bash
   BACKUP_KEEP=1000 bash scripts/mysql-backup.sh /srv/movierecord-backup
   ```

### A. MySQL 은 떠 있고 데이터만 잘못된 경우 (잘못된 삭제·마이그레이션 등)

```bash
# 1) DB 를 비우고 다시 만든다 — 되돌릴 수 없음. DB 단위 권한은 DROP 뒤에도 남으므로 앱 계정은 그대로 쓴다.
docker exec movierecord-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -h 127.0.0.1 -uroot -e "DROP DATABASE \`$MYSQL_DATABASE\`; CREATE DATABASE \`$MYSQL_DATABASE\` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci"'

# 2) 복원
gzip -dc /srv/movierecord-backup/<백업 파일> \
  | docker exec -i movierecord-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -h 127.0.0.1 -uroot --default-character-set=utf8mb4 "$MYSQL_DATABASE"'
```

이어서 [마무리](#마무리)로 갑니다.

### B. MySQL 이 뜨지 않거나 볼륨이 망가진 경우

1. 망가진 볼륨의 원본을 먼저 보존합니다(원인 분석과 만일을 위해). 볼륨 이름은 `docker volume ls` 에서 `<compose 프로젝트>_mysql_data` 입니다.

   ```bash
   docker compose stop mysql
   sudo tar -C /var/lib/docker/volumes/<볼륨 이름>/_data -czf /srv/movierecord-backup/mysql_data-broken-$(date -u +%Y%m%dT%H%M%SZ).tar.gz .
   sudo chmod 600 /srv/movierecord-backup/mysql_data-broken-*.tar.gz
   ```

2. 컨테이너와 볼륨을 지우고 새로 띄웁니다 — **되돌릴 수 없음**(1번의 보존본만 남습니다). 새 볼륨에서는 이미지 초기화가 `.env` 값으로 빈 DB 와 앱 계정을 만듭니다.

   ```bash
   docker compose rm -sf mysql
   docker volume rm <볼륨 이름>
   docker compose up -d mysql
   docker compose ps mysql      # healthy 가 될 때까지 기다린다
   ```

3. A 의 2) 복원 명령을 실행합니다(새 볼륨의 DB 는 비어 있으므로 1) 은 건너뜁니다).

서버 자체를 잃었다면 [운영 배포](deploy.md)의 최초 설정으로 새 서버를 만든 뒤, S3 의 백업을 내려받아 B 의 3 부터 진행합니다.

### 마무리

1. 확인: 복구 리허설 2단계의 조회를 실행해 테이블·행 수·Flyway 버전을 봅니다.
2. 캐시 비우기: Redis 는 영속성이 없는 캐시이므로 재시작하면 비워집니다. 복원 전 데이터로 만든 값이 남지 않게 합니다: `docker compose restart redis`.
3. 앱 시작: `docker compose up -d app`. 백업이 현재 앱보다 이전 스키마면 Flyway 가 기동 때 남은 마이그레이션을 적용합니다. 백업이 현재 앱보다 새 스키마면(앱을 롤백한 상태) 검증에 실패하므로 백업 시점의 앱 버전을 배포합니다.
4. `docker compose ps` 에서 app 이 healthy 가 되는지, 화면에서 로그인·기록 조회가 되는지 확인합니다.
5. 백업 시각 이후에 생긴 로그인 세션은 무효가 되고, 그 뒤에 한 로그아웃·토큰 폐기는 복원 전 상태로 돌아갑니다. 필요하면 복구 직후 리프레시 토큰 전체 폐기를 검토합니다.
6. 다음 정기 백업이 정상인지 확인하고, 사용한 임시 파일(S3 에서 내려받은 파일, 볼륨 보존본)의 보관·삭제를 정합니다.

## 주의점

- **백업 파일에는 회원 데이터가 들어 있습니다.** 권한 600 을 유지하고, 공유 위치·개인 PC·이슈·채팅에 올리지 않습니다. 리허설·복구에 쓴 사본은 끝나면 지웁니다.
- 로컬 백업은 같은 서버 디스크에 있어 인스턴스·디스크 장애에는 쓸모가 없습니다. S3 복사가 실패하는 날이 이어지지 않는지 실행 결과를 봅니다.
- 보관 정리는 수동 실행에도 적용됩니다. 수동 백업을 오래 두려면 `BACKUP_KEEP` 를 크게 주거나 다른 이름으로 옮겨 둡니다(`movierecord-<UTC 시각>.sql.gz` 형식이 아니면 정리 대상이 아닙니다).
- `--single-transaction` 은 덤프 중 DDL(테이블 변경)에 대해 일관성을 보장하지 않습니다. 04:30 전후에는 마이그레이션이 든 배포를 하지 않습니다.
- 마이그레이션이 든 배포 전에는 지금처럼 수동 백업을 합니다([운영 배포](deploy.md)). 이 스크립트를 쓰면 같은 방식으로 남습니다: `BACKUP_KEEP=1000 bash scripts/mysql-backup.sh /srv/movierecord-backup`.
- 운영 DB 에 대한 `DROP`·볼륨 삭제는 대상 이름을 두 번 확인하고, 복원할 파일의 리허설을 통과한 뒤에만 합니다.
- MySQL 이미지 버전을 올리면 그 뒤 첫 백업으로 복구 리허설을 다시 합니다.
