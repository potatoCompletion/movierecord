import { useId, type ReactNode } from 'react';
import type { AdminUser } from '../../api/generated/model';
import { formatCount, formatDotDateOf, formatDotDateTime } from '../../lib/format';
import { nicknameOf, signInMethod } from './memberModel';
import styles from './MemberTable.module.css';

interface MemberSectionProps {
  /** "승인 대기", "활성 회원", "탈퇴 회원". 뒤에 인원을 붙여 제목과 표의 이름으로 쓴다. */
  title: string;
  members: readonly AdminUser[];
  /** 회원이 없을 때의 문구 */
  empty?: string;
  showLastLogin?: boolean;
  /** 먼저 처리할 구역으로 돋보이게 한다. */
  prominent?: boolean;
  /** 본인 행에는 부르지 않는다. */
  actionsFor: (member: AdminUser) => ReactNode;
}

/**
 * 회원 표 하나. 넓은 화면은 표, 좁은 화면(900px 미만)은 같은 값을 쌓은 목록 모양이다(MemberTable.module.css).
 * CSS 로 display 를 바꾸면 표의 의미를 잃는 브라우저가 있어 role 을 직접 적는다.
 */
export function MemberSection({ title, members, empty, showLastLogin = false, prominent = false, actionsFor }: MemberSectionProps) {
  const headingId = useId();
  return (
    <section className={styles.section} data-prominent={prominent || undefined} aria-labelledby={headingId}>
      <h2 id={headingId} className={styles.heading} tabIndex={-1}>
        {title} <span className={styles.count}>{formatCount(members.length)}명</span>
      </h2>
      {members.length === 0 ? (
        <p className={styles.empty}>{empty}</p>
      ) : (
        <table className={styles.table} role="table" aria-labelledby={headingId}>
          <thead className={styles.head} role="rowgroup">
            <tr role="row">
              <th scope="col" role="columnheader">닉네임</th>
              <th scope="col" role="columnheader">이름</th>
              <th scope="col" role="columnheader">로그인 방법</th>
              <th scope="col" role="columnheader" className={styles.dateColumn}>가입일</th>
              {showLastLogin && (
                <th scope="col" role="columnheader" className={styles.dateTimeColumn}>최근 로그인</th>
              )}
              <th scope="col" role="columnheader" className={styles.actionColumn}>관리</th>
            </tr>
          </thead>
          <tbody className={styles.body} role="rowgroup">
            {members.map((member) => (
              <MemberRow key={member.id} member={member} showLastLogin={showLastLogin}>
                {member.self ? null : actionsFor(member)}
              </MemberRow>
            ))}
          </tbody>
        </table>
      )}
    </section>
  );
}

function MemberRow({ member, showLastLogin, children }: { member: AdminUser; showLastLogin: boolean; children: ReactNode }) {
  const nickname = nicknameOf(member);
  const method = signInMethod(member);
  return (
    <tr className={styles.row} role="row">
      <th scope="row" role="rowheader" className={styles.nickname}>
        {nickname ?? <span className={styles.missing}>닉네임 없음</span>}
        {member.role === 'ADMIN' && <> <span className={styles.badge}>관리자</span></>}
        {member.self && <> <span className={`${styles.badge} ${styles.selfBadge}`}>본인</span></>}
      </th>
      <td role="cell" data-label="이름">{member.name}</td>
      <td role="cell" data-label="로그인 방법">
        {method.kind === 'social' ? (
          method.label
        ) : (
          <span>
            <span className={styles.methodLabel}>아이디 </span>
            {method.username}
          </span>
        )}
      </td>
      <td role="cell" data-label="가입일" className={styles.date}>
        <time dateTime={member.createdAt}>{formatDotDateOf(member.createdAt)}</time>
      </td>
      {showLastLogin && (
        <td role="cell" data-label="최근 로그인" className={styles.date}>
          {member.lastLoginAt === null ? (
            <span className={styles.missing}>없음</span>
          ) : (
            <time dateTime={member.lastLoginAt}>{formatDotDateTime(member.lastLoginAt)}</time>
          )}
        </td>
      )}
      <td role="cell" className={styles.actions}>
        {children && <div className={styles.controls}>{children}</div>}
      </td>
    </tr>
  );
}
