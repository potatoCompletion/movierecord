import type { EmotionShare } from '../../api/generated/model';
import { formatCount } from '../../lib/format';
import { emotionShares } from './statsModel';
import styles from './StatsPage.module.css';

/** 이보다 좁은 조각에는 이름을 적지 않는다(가장 좁은 화면에서 두 글자가 들어가는 너비). 바로 아래 목록에는 항상 있다. */
const MIN_SHARE_FOR_NAME = 0.14;

/**
 * 감정 분포. 100% 누적 가로 막대와, 같은 순서의 이름·건수 목록. 색만으로는 구분되지 않는 감정 쌍이 있어(색각 이상에서 슬픔과 여운)
 * 들어갈 자리가 있는 조각에는 이름도 적는다.
 */
export function EmotionSpectrum({ distribution }: { distribution: readonly EmotionShare[] }) {
  const segments = emotionShares(distribution);
  if (segments.length === 0) return null;
  return (
    <section className={styles.section} aria-labelledby="emotion-title">
      <h2 id="emotion-title" className={styles.sectionTitle}>
        감정 분포
      </h2>
      <div className={styles.spectrum} aria-hidden="true">
        {segments.map(({ emotion, label, count, share }) => (
          <span key={emotion} className={styles.segment} data-segment data-emotion={emotion} style={{ flexGrow: count }}>
            {share >= MIN_SHARE_FOR_NAME && label}
          </span>
        ))}
      </div>
      <ul className={styles.emotions}>
        {segments.map(({ emotion, label, count, percent }) => (
          <li key={emotion} className={styles.emotion} data-emotion={emotion}>
            <span className={styles.emotionName}>{label}</span> {formatCount(count)}건{' '}
            <span className={styles.emotionPercent}>{percent}</span>
          </li>
        ))}
      </ul>
      <p className={styles.note}>한 감상평에 감정이 여러 개면 감정마다 한 건으로 세요.</p>
    </section>
  );
}
