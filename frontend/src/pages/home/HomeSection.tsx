import type { ReactNode } from 'react';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import styles from './HomePage.module.css';

interface HomeSectionProps {
  /** 제목 요소 id 접두사(페이지 안에서 고유) */
  id: string;
  title: string;
  /** 제목 아래 한 줄 설명 */
  subtitle?: ReactNode;
  /** 제목 오른쪽 링크(예: 더 보기) */
  action?: ReactNode;
  /** 불러오는 중이면 true. 스크린리더에 영역이 바뀌는 중임을 알린다. */
  busy?: boolean;
  children: ReactNode;
}

/**
 * 홈 섹션 틀. 섹션마다 따로 불러오므로 각 섹션이 자기 불러오는 중·빈 상태를 갖는다.
 * 제목은 한국어 하나만 둔다(영문 eyebrow 없음, design-direction 2-2).
 */
export function HomeSection({ id, title, subtitle, action, busy = false, children }: HomeSectionProps) {
  const titleId = `${id}-title`;
  return (
    <section className={styles.section} aria-labelledby={titleId} aria-busy={busy || undefined}>
      <div className={styles.sectionHeader}>
        <div className={styles.sectionHeading}>
          <h2 id={titleId} className={styles.sectionTitle}>
            {title}
          </h2>
          {subtitle && <p className={styles.sectionSubtitle}>{subtitle}</p>}
        </div>
        {action}
      </div>
      {children}
    </section>
  );
}

/** 섹션 안 짧은 안내(빈 상태, 불러오지 못함). */
export function SectionNote({ children }: { children: ReactNode }) {
  return <div className={styles.note}>{children}</div>;
}

/** 레일 자리 예약. 포스터 비율 그대로 둬서 불러온 뒤 높이가 바뀌지 않게 한다. */
export function RailSkeleton({ count = 6 }: { count?: number }) {
  return (
    <div className={styles.railSkeleton} aria-hidden="true">
      {Array.from({ length: count }, (_, index) => (
        <div key={index} className={styles.railSkeletonItem}>
          <Skeleton className={styles.posterSkeleton} />
          <Skeleton shape="text" style={{ width: '70%' }} />
        </div>
      ))}
    </div>
  );
}
