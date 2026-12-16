import { safeImageUrl } from '../../lib/imageUrl';
import paper from './stubPaper.module.css';

interface StubPosterProps {
  url: string | null | undefined;
  /** 첫 화면에 바로 보이는 이미지면 eager(기록 상세). */
  loading?: 'lazy' | 'eager';
}

/** 티켓에 인쇄된 포스터. 바로 옆에 제목이 있어 장식 이미지로 둔다. */
export function StubPoster({ url, loading = 'lazy' }: StubPosterProps) {
  const src = safeImageUrl(url);
  return (
    <span className={paper.poster}>
      {src ? (
        <img src={src} alt="" loading={loading} decoding="async" width={342} height={513} />
      ) : (
        <span className={paper.noPoster} aria-hidden="true" />
      )}
    </span>
  );
}
