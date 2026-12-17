import type { MonthlyRecordCount } from '../../api/generated/model';
import { formatCount } from '../../lib/format';
import { monthlyColumns } from './statsModel';
import styles from './StatsPage.module.css';

/**
 * 최근 12개월의 기록 수. 0건인 달은 막대도 숫자도 그리지 않고 흐린 월 이름만 둔다(얇은 막대가 1건처럼 보이지 않게).
 * 그림은 스크린리더에 숨기고, 달마다 "2026년 3월 5편" 문장을 읽게 한다.
 */
export function MonthlyChart({ counts }: { counts: readonly MonthlyRecordCount[] }) {
  const { months, years } = monthlyColumns(counts);
  return (
    <section className={styles.section} aria-labelledby="monthly-title">
      <h2 id="monthly-title" className={styles.sectionTitle}>
        월별 기록
      </h2>
      <ol className={styles.months}>
        {months.map(({ key, year, month, count, ratio }) => (
          <li key={key} className={styles.month} data-empty={count === 0 || undefined}>
            <span className="visually-hidden">
              {year}년 {month}월 {formatCount(count)}편
            </span>
            <span className={styles.plot} aria-hidden="true">
              {count > 0 && (
                <>
                  <span className={styles.barCount} data-count>
                    {formatCount(count)}
                  </span>
                  <span className={styles.bar} data-bar style={{ height: `${String(ratio * 100)}%` }} />
                </>
              )}
            </span>
            <span className={styles.monthLabel} aria-hidden="true">
              {month}
              <span className={styles.monthUnit}>월</span>
            </span>
          </li>
        ))}
      </ol>
      <div className={styles.years} aria-hidden="true">
        {years.map(({ year, months: span }) => (
          <span key={year} className={styles.year} style={{ gridColumn: `span ${String(span)}` }}>
            {`${String(year)}년`}
          </span>
        ))}
      </div>
    </section>
  );
}
