import type { RecordEmotion } from '../../api/generated/model';
import { EMOTION_LABELS } from '../../lib/recordLabels';
import styles from './EmotionBadges.module.css';

/** 종이 위 감정 배지. 색 점은 보조이고 이름을 항상 함께 쓴다(색만으로 구분하지 않는다). 링크 안에도 쓰므로 span 으로만 그린다. */
export function EmotionBadges({ emotions }: { emotions: readonly RecordEmotion[] }) {
  if (emotions.length === 0) return null;
  return (
    <span className={styles.badges}>
      <span className="visually-hidden">감정 </span>
      {emotions.map((emotion) => (
        <span key={emotion} className={styles.badge} data-emotion={emotion}>
          {EMOTION_LABELS[emotion]}{' '}
        </span>
      ))}
    </span>
  );
}
