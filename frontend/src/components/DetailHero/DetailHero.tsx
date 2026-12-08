import type { ReactNode } from 'react';
import { safeImageUrl } from '../../lib/imageUrl';
import styles from './DetailHero.module.css';

export interface DetailHeroMeta {
  term: string;
  detail: string;
}

interface DetailHeroProps {
  /** movie/tv 변형은 해당 화면을 옮길 때 추가한다. */
  variant: 'person';
  title: string;
  subtitle?: string | null;
  imageUrl: string | null | undefined;
  imageAlt: string;
  meta: readonly DetailHeroMeta[];
  /** 히어로 아래, 이미지 오른쪽 열에 이어지는 본문(소개 등). */
  children?: ReactNode;
}

export function DetailHero({ variant, title, subtitle, imageUrl, imageAlt, meta, children }: DetailHeroProps) {
  const src = safeImageUrl(imageUrl);

  return (
    <section className={styles.hero} data-variant={variant} aria-labelledby="detail-title">
      <div className={styles.stage}>
        <div className={styles.stageInner}>
          <div className={styles.portrait}>
            {src ? (
              <img className={styles.portraitImage} src={src} alt={imageAlt} width={342} height={513} fetchPriority="high" />
            ) : (
              <span className={styles.portraitFallback} role="img" aria-label={`${title} 사진 없음`}>
                {title.slice(0, 1)}
              </span>
            )}
          </div>
          <div className={styles.heading}>
            <div>
              <h1 id="detail-title" className={styles.title}>
                {title}
              </h1>
              {subtitle && <p className={styles.subtitle}>{subtitle}</p>}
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
