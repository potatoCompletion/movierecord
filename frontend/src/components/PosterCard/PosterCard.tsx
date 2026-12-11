import { Link } from 'react-router';
import type { SearchMediaType } from '../../api/generated/model';
import { detailHref } from '../../lib/contentLinks';
import { safeImageUrl } from '../../lib/imageUrl';
import { MediaTypeBadge } from '../MediaTypeBadge/MediaTypeBadge';
import styles from './PosterCard.module.css';

interface PosterCardProps {
  /** 인물 상세의 필모그래피, 검색 결과. 다른 변형(boxoffice 등)은 화면을 옮길 때 추가한다. */
  variant: 'filmography' | 'search';
  tmdbId: number;
  /** 검색 결과에는 인물도 있다(링크는 인물 상세, 이미지는 프로필 사진). */
  mediaType: SearchMediaType;
  title: string | null | undefined;
  year: string | null | undefined;
  posterUrl: string | null | undefined;
}

const UNTITLED = '제목 정보 없음';

export function PosterCard({ variant, tmdbId, mediaType, title, year, posterUrl }: PosterCardProps) {
  const displayTitle = title?.trim() || UNTITLED;
  const src = safeImageUrl(posterUrl);

  return (
    // 영화·TV·인물 상세는 모두 SPA 화면이라 라우터 Link 로 이동한다(nginx 가 세 경로를 SPA 로 서빙).
    <Link className={styles.card} data-variant={variant} to={detailHref(mediaType, tmdbId)}>
      <span className={styles.poster}>
        {src ? (
          // 같은 링크 안에 제목 텍스트가 있으므로 포스터는 장식 이미지로 둔다(링크 이름 중복 방지).
          <img className={styles.image} src={src} alt="" loading="lazy" decoding="async" width={185} height={278} />
        ) : (
          <span className={styles.fallback} aria-hidden="true">
            {displayTitle}
          </span>
        )}
      </span>
      <span className={styles.title}>{displayTitle}</span>
      <span className={styles.meta}>
        {year && <span>{year}</span>}
        <MediaTypeBadge mediaType={mediaType} />
      </span>
    </Link>
  );
}
