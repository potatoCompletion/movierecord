-- V3: refresh_tokens.user_id 인덱스.
-- user_id 에는 인덱스도 FK 도 없어(FK 가 없으니 MySQL 이 보조 인덱스를 자동으로 만들지도 않는다) 사용자 단위 폐기
-- (RefreshTokenRepository.revokeAllOfUserIfActive: WHERE user_id = ? AND revoked_at IS NULL)가 전체 스캔이 된다.
-- 단일 컬럼으로 둔다. (user_id, revoked_at) 복합 인덱스는 재발급·로그아웃마다 바뀌는 revoked_at 을 인덱스에 넣어
-- 자주 도는 경로의 쓰기 비용을 늘리고, 이득은 드문 경로(회원 탈퇴 처리)에만 돌아간다.
-- MySQL 8.4 InnoDB 의 보조 인덱스 추가는 기본으로 online DDL(ALGORITHM=INPLACE, LOCK=NONE)이라 테이블 읽기·쓰기를 막지 않는다.
-- 운영은 Flyway 이전 덤프 기반 baseline 이므로, 같은 이름의 인덱스가 이미 있으면 이 파일이 실패한다(배포 전 SHOW INDEX 로 확인).
CREATE INDEX idx_refresh_token_user ON refresh_tokens (user_id);
