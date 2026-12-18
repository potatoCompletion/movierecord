-- V4: 실명 파기와 상태값 이름 변경.
--
-- 1) users.full_name: 실명을 더 받지 않는다(가입 폼·소셜 가입 모두). NULL 을 허용하고 남아 있는 값을 모두 지운다.
--    되돌릴 수 없다. 지운 값은 백업으로만 되살릴 수 있다.
--    컬럼 자체는 이번에 지우지 않는다. 지우면 이전 이미지로 롤백했을 때 Hibernate validate(ddl-auto=validate)가 컬럼이 없다며
--    앱이 뜨지 않는다. NULL 이면 이전 앱도 뜬다. 컬럼 DROP 은 이 버전이 운영에 자리 잡은 뒤 후속 마이그레이션에서 한다.
--    NOT NULL → NULL 변경은 MySQL 8.4 online DDL(ALGORITHM=INPLACE)로 테이블을 다시 쓰지만 동시 읽기·쓰기를 막지 않는다.
--    users 는 회원 수만큼의 작은 테이블이다. H2 는 MODE=MySQL 로 같은 문법(MODIFY)을 받는다.
--
-- 2) users.status: 관리자 처리 'WITHDRAWN'(데이터 유지, 복구 가능)을 'SUSPENDED'(이용 정지)로 바꾼다. 회원이 스스로 하는 탈퇴는
--    상태가 아니라 행 삭제다(AccountWithdrawalService). 기존 'WITHDRAWN' 회원은 정지로 본다(2026-12-18 사용자 결정). 지우는 데이터는 없다.
--    롤백할 때는 이전 앱을 띄우기 전에 반대 UPDATE(status 'SUSPENDED' → 'WITHDRAWN')를 먼저 실행한다. 이전 앱의 enum 에는
--    SUSPENDED 가 없다. status 는 VARCHAR(10)이고 'SUSPENDED' 는 9자다.
ALTER TABLE users MODIFY full_name VARCHAR(50) NULL;
UPDATE users SET full_name = NULL WHERE full_name IS NOT NULL;
UPDATE users SET status = 'SUSPENDED' WHERE status = 'WITHDRAWN';
