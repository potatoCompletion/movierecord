import { ViewTransition, type ReactNode } from 'react';
import { safeImageUrl } from '../../lib/imageUrl';
import { POSTER_TRANSITION_CLASS } from '../../lib/posterTransition';
import styles from './DetailHero.module.css';

export interface DetailHeroMeta {
  term: string;
  detail: string;
}

interface DetailHeroProps {
  /** person: 인물 사진, movie/tv: 포스터와 배경 이미지. */
  variant: 'person' | 'movie' | 'tv';
  title: string;
  subtitle?: string | null;
  imageUrl: string | null | undefined;
  imageAlt: string;
  /**
   * 홈 포스터가 이 이미지 자리로 이어질 때의 `<ViewTransition>` 이름(lib/posterTransition). 없으면 감싸지 않는다(지금과 같음).
   * 같은 이름의 홈 포스터와 짝일 때만 움직이고, 나타남·사라짐·바뀜은 움직이지 않는다.
   */
  imageTransitionName?: string | null;
  /** 배경 이미지(movie/tv). 흐리게 깔고 그 위에 ambient 감쇠를 덮는다. 없으면 ambient 색만. */
  backdropUrl?: string | null;
  /** 제목 위 작은 표시(작품 종류 배지 등). */
  eyebrow?: ReactNode;
  /** 부제 아래 한 줄(태그라인 등). */
  tagline?: string | null;
  meta: readonly DetailHeroMeta[];
  /** 메타 아래(평점, 행동 버튼). */
  footer?: ReactNode;
  /** 히어로 아래, 이미지 오른쪽 열에 이어지는 본문(소개 등). */
  children?: ReactNode;
}

export function DetailHero({
  variant,
  title,
  subtitle,
  imageUrl,
  imageAlt,
  imageTransitionName,
  backdropUrl,
  eyebrow,
  tagline,
  meta,
  footer,
  children,
}: DetailHeroProps) {
  const src = safeImageUrl(imageUrl);
  const backdrop = safeImageUrl(backdropUrl);
  const missingImageLabel = variant === 'person' ? `${title} 사진 없음` : `${title} 포스터 없음`;

  return (
    <section className={styles.hero} data-variant={variant} aria-labelledby="detail-title">
      <div className={styles.stage}>
        {backdrop && (
          // 장식 이미지. 같은 작품의 포스터와 제목이 바로 옆에 있다.
          <img className={styles.backdrop} src={backdrop} alt="" width={1280} height={720} decoding="async" />
        )}
        <div className={styles.stageInner}>
          <div className={styles.portrait}>
            {src ? (
              <PortraitImage src={src} alt={imageAlt} transitionName={imageTransitionName ?? null} />
            ) : (
              <span className={styles.portraitFallback} role="img" aria-label={missingImageLabel}>
                {title.slice(0, 1)}
              </span>
            )}
          </div>
          <div className={styles.heading}>
            <div className={styles.titleBlock}>
              {eyebrow}
              <h1 id="detail-title" className={styles.title}>
                {title}
              </h1>
              {subtitle && <p className={styles.subtitle}>{subtitle}</p>}
              {tagline && <p className={styles.tagline}>{tagline}</p>}
            </div>
            {meta.length > 0 && (
              <dl className={styles.meta}>
                {meta.map(({ term, detail }) => (
                  <div key={term} className={styles.metaItem}>
                    <dt className={styles.metaTerm}>{term}</dt>
                    <dd className={styles.metaDetail}>{detail}</dd>
                  </div>
                ))}
              </dl>
            )}
            {footer}
          </div>
        </div>
      </div>
      {/* 본문이 없어도 자리를 둔다. 걸친 이미지가 다음 섹션을 덮지 않게 한다. */}
      <div className={styles.below}>
        <div className={styles.belowInner}>
          <div className={styles.belowContent}>{children}</div>
        </div>
      </div>
    </section>
  );
}

function PortraitImage({ src, alt, transitionName }: { src: string; alt: string; transitionName: string | null }) {
  const image = <img className={styles.portraitImage} src={src} alt={alt} width={342} height={513} fetchPriority="high" />;
  if (transitionName === null) return image;
  return (
    <ViewTransition name={transitionName} default="none" share={POSTER_TRANSITION_CLASS}>
      {image}
    </ViewTransition>
  );
}
