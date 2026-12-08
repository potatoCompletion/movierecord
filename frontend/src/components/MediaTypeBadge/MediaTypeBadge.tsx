import type { ContentMediaType } from '../../api/generated/model';
import styles from './MediaTypeBadge.module.css';

const LABELS: Readonly<Record<ContentMediaType, string>> = {
  movie: '영화',
  tv: 'TV',
};

export function MediaTypeBadge({ mediaType }: { mediaType: ContentMediaType }) {
  return <span className={styles.badge}>{LABELS[mediaType]}</span>;
}
