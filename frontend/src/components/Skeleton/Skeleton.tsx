import type { CSSProperties } from 'react';
import styles from './Skeleton.module.css';

interface SkeletonProps {
  shape?: 'block' | 'text';
  className?: string;
  style?: CSSProperties;
}

/** 비동기 영역의 자리 예약. 스크린리더에는 숨기고, 상태 안내는 감싸는 쪽이 한다. */
export function Skeleton({ shape = 'block', className, style }: SkeletonProps) {
  return (
    <span
      className={className ? `${styles.skeleton} ${className}` : styles.skeleton}
      data-shape={shape}
      style={style}
      aria-hidden="true"
    />
  );
}
