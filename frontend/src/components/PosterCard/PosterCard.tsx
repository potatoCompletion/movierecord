import type { ContentMediaType } from '../../api/generated/model';
import { safeImageUrl } from '../../lib/imageUrl';
import { MediaTypeBadge } from '../MediaTypeBadge/MediaTypeBadge';
import styles from './PosterCard.module.css';

interface PosterCardProps {
  /** 지금은 인물 상세의 필모그래피만 있다. 다른 변형(boxoffice, search 등)은 화면을 옮길 때 추가한다. */
  variant: 'filmography';
  tmdbId: number;
  mediaType: ContentMediaType;
  title: string | null | undefined;
  year: string | null | undefined;
  posterUrl: string | null | undefined;
}

const UNTITLED = '제목 정보 없음';

/** 작품 상세 경로. API 가 준 숫자 ID 와 enum 으로만 만든다. */
function contentHref(mediaType: ContentMediaType, tmdbId: number): string {
  return mediaType === 'movie' ? `/movie/${tmdbId}` : `/tv/${tmdbId}`;
}

export function PosterCard({ variant, tmdbId, mediaType, title, year, posterUrl }: PosterCardProps) {
  const displayTitle = title?.trim() || UNTITLED;
  const src = safeImageUrl(posterUrl);

  return (
    // 영화·TV 상세는 아직 서버 렌더링 화면이라 라우터 Link 가 아닌 일반 링크로 이동한다.
    <a className={styles.card} data-variant={variant} href={contentHref(mediaType, tmdbId)}>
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
    </a>
  );
}
