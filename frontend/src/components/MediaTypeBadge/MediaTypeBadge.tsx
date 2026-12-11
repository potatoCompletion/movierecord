import type { SearchMediaType } from '../../api/generated/model';
import styles from './MediaTypeBadge.module.css';

const LABELS: Readonly<Record<SearchMediaType, string>> = {
  movie: '영화',
  tv: 'TV',
  person: '인물',
};

/** 작품 종류(영화·TV)와 검색 결과의 인물까지 받는다. ContentMediaType 은 SearchMediaType 의 부분 집합이다. */
export function MediaTypeBadge({ mediaType }: { mediaType: SearchMediaType }) {
  return <span className={styles.badge}>{LABELS[mediaType]}</span>;
}
