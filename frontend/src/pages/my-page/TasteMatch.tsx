import { formatCount } from '../../lib/format';
import { matchedCount } from './statsModel';
import styles from './StatsPage.module.css';

/** 내 취향과 맞았다고 적은 작품의 편수. 막대와 퍼센트는 문장의 보조다. */
export function TasteMatch({ rate, totalCount }: { rate: number; totalCount: number }) {
  const matched = matchedCount(rate, totalCount);
  const total = formatCount(totalCount);
  return (
    <section className={styles.section} aria-labelledby="taste-title">
      <h2 id="taste-title" className={styles.sectionTitle}>
        취향 적중률
      </h2>
      <p className={styles.tasteText}>
        {matched === 0
          ? `${total}편 중 내 취향과 맞은 작품은 아직 없어요`
          : `${total}편 중 ${formatCount(matched)}편이 내 취향이었어요`}
      </p>
      <div className={styles.tasteMeter}>
        <span className={styles.tasteTrack} aria-hidden="true">
          <span className={styles.tasteFill} style={{ width: `${String(rate * 100)}%` }} />
        </span>
        <span className={styles.tastePercent}>{`${String(Math.round(rate * 100))}%`}</span>
      </div>
    </section>
  );
}
