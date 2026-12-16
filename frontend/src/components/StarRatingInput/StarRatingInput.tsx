import { useId, useRef, useState, type KeyboardEvent, type PointerEvent } from 'react';
import { formatRating } from '../../lib/format';
import { FieldErrors } from '../FormField/FieldErrors';
import styles from './StarRatingInput.module.css';

interface StarRatingInputProps {
  /** 보이는 제목(질문)의 id */
  labelledBy: string;
  name: string;
  /** 고르지 않았으면 null */
  value: number | null;
  max: number;
  step: number;
  errors?: readonly string[] | undefined;
  onChange: (value: number) => void;
}

const KEY_DIRECTIONS: Readonly<Record<string, 1 | -1>> = { ArrowRight: 1, ArrowUp: 1, ArrowLeft: -1, ArrowDown: -1 };

/**
 * 별점. 네이티브 range 가 키보드와 보조 기술(모바일 스크린리더의 조절 동작 포함)을, 별 위의 클릭·탭이 마우스와 터치를 맡는다.
 * range 는 빈 값을 가질 수 없으므로 0 을 "선택 안 함"으로 쓰고, 한 번 고른 뒤에는 0 으로 돌아가지 않는다.
 */
export function StarRatingInput({ labelledBy, name, value, max, step, errors, onChange }: StarRatingInputProps) {
  const errorId = useId();
  const rangeRef = useRef<HTMLInputElement>(null);
  const [hovered, setHovered] = useState<number | null>(null);
  const hasErrors = errors !== undefined && errors.length > 0;
  const shown = hovered ?? value ?? 0;

  function choose(next: number) {
    onChange(Math.min(Math.max(next, step), max));
  }

  /** 누른 자리까지 채운다(별 왼쪽 반이면 0.5). */
  function valueAt(clientX: number, stars: HTMLElement): number {
    const { left, width } = stars.getBoundingClientRect();
    const ratio = width > 0 ? (clientX - left) / width : 0;
    return Math.min(Math.max(Math.ceil((ratio * max) / step) * step, step), max);
  }

  function handleKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    const direction = KEY_DIRECTIONS[event.key];
    if (direction === undefined) return;
    // 브라우저마다 다른 기본 동작 대신 한 칸(0.5)씩만 움직인다.
    event.preventDefault();
    if (value === null && direction < 0) return;
    choose((value ?? 0) + direction * step);
  }

  function handlePointerMove(event: PointerEvent<HTMLDivElement>) {
    if (event.pointerType === 'mouse') setHovered(valueAt(event.clientX, event.currentTarget));
  }

  return (
    <div className={styles.root}>
      <div className={styles.row}>
        <div
          className={styles.stars}
          data-invalid={hasErrors || undefined}
          onClick={(event) => {
            choose(valueAt(event.clientX, event.currentTarget));
            rangeRef.current?.focus({ preventScroll: true });
          }}
          onPointerMove={handlePointerMove}
          onPointerLeave={() => {
            setHovered(null);
          }}
        >
          <input
            ref={rangeRef}
            type="range"
            className={styles.range}
            name={name}
            data-field={name}
            min={0}
            max={max}
            step={step}
            value={value ?? 0}
            aria-labelledby={labelledBy}
            aria-valuetext={value === null ? '선택 안 함' : `${formatRating(value)}점`}
            aria-invalid={hasErrors || undefined}
            aria-describedby={hasErrors ? errorId : undefined}
            onKeyDown={handleKeyDown}
            onChange={(event) => {
              choose(Number(event.target.value));
            }}
          />
          {Array.from({ length: max }, (_, index) => (
            <Star key={index} fill={Math.min(Math.max(shown - index, 0), 1)} />
          ))}
        </div>
        <p className={styles.value} data-empty={shown === 0 || undefined} aria-hidden="true">
          {shown === 0 ? '선택 안 함' : `${formatRating(shown)}점`}
        </p>
      </div>
      <FieldErrors id={errorId} errors={errors} />
    </div>
  );
}

const STAR_PATH = 'M12 2.6l2.9 5.9 6.5.9-4.7 4.6 1.1 6.5L12 17.4l-5.8 3.1 1.1-6.5L2.6 9.4l6.5-.9z';

function Star({ fill }: { fill: number }) {
  return (
    <span className={styles.star} aria-hidden="true">
      <svg className={styles.empty} viewBox="0 0 24 24">
        <path d={STAR_PATH} />
      </svg>
      <span className={styles.fill} style={{ width: `${String(fill * 100)}%` }}>
        <svg viewBox="0 0 24 24">
          <path d={STAR_PATH} />
        </svg>
      </span>
    </span>
  );
}
