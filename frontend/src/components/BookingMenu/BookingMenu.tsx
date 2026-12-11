import { useEffect, useId, useRef, useState, type FocusEvent } from 'react';
import { useGetMovieBookingLinks } from '../../api/generated/content/content';
import type { BookingLink, BookingLinkKind } from '../../api/generated/model';
import { Skeleton } from '../Skeleton/Skeleton';
import styles from './BookingMenu.module.css';

/** 링크 종류별 안내. 서버(BookingLink.Kind)가 쓰던 문구와 같다. */
const KIND_HINTS: Readonly<Record<BookingLinkKind, string>> = {
  DIRECT: '이 영화로 바로 예매',
  MAIN: '예매 페이지에서 선택',
  SEARCH: '네이버에서 상영관 찾기',
};

/** 서버가 만든 외부 주소라도 https 가 아니면 그리지 않는다(api-inventory 3.6). */
function isHttpsUrl(value: string): boolean {
  try {
    return new URL(value).protocol === 'https:';
  } catch {
    return false;
  }
}

/**
 * 영화 상세의 "예매하기" 메뉴(design-direction 3-5). 상세 본문과 따로 불러와, 응답이 오면 버튼이 나타난다.
 *
 * - 불러오는 중: 버튼 자리만 잡아 둔다(비활성 버튼을 보이지 않는다).
 * - 빈 목록(예매 불가 또는 서버가 영화관 목록을 못 읽음)·요청 실패: 아무것도 그리지 않는다(부가 기능, 재시도 없음).
 * - 링크: 새 탭, `rel="noopener noreferrer"`. 링크 4개라 메뉴(role=menu)가 아니라 펼침(disclosure)이다.
 *   Esc 는 닫고 버튼으로 포커스를 돌린다. 바깥 클릭·포커스 이탈·링크 선택도 닫는다.
 */
export function BookingMenu({ movieId }: { movieId: number }) {
  // 서버가 항상 200 이라 실패는 네트워크·프록시 문제다. 다시 보내지 않고 숨긴다.
  const query = useGetMovieBookingLinks(movieId, { query: { retry: false } });

  if (query.isPending) {
    return (
      <span className={styles.placeholder} aria-busy="true">
        <span className="visually-hidden">예매 정보를 확인하는 중이에요</span>
        <Skeleton className={styles.placeholderSkeleton} />
      </span>
    );
  }
  const links = query.isError ? [] : query.data.filter((link) => isHttpsUrl(link.url));
  if (links.length === 0) return null;
  return <BookingDisclosure links={links} />;
}

function BookingDisclosure({ links }: { links: readonly BookingLink[] }) {
  const [open, setOpen] = useState(false);
  const rootRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const panelId = useId();

  useEffect(() => {
    if (!open) return;
    function onPointerDown(event: PointerEvent) {
      if (event.target instanceof Node && rootRef.current?.contains(event.target)) return;
      setOpen(false);
    }
    function onKeyDown(event: KeyboardEvent) {
      if (event.key !== 'Escape') return;
      setOpen(false);
      triggerRef.current?.focus();
    }
    document.addEventListener('pointerdown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('pointerdown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [open]);

  /**
   * 포커스가 메뉴 밖의 요소로 옮겨 가면(Tab 등) 닫는다. relatedTarget 이 null 이면 무시한다: Safari 는 링크·버튼을 눌러도
   * 포커스를 주지 않아 null 이 오므로, 여기서 닫으면 링크를 누르기 전에 메뉴가 사라진다. 그때 닫기는 바깥 pointerdown·Esc 가 맡는다.
   */
  function handleBlur(event: FocusEvent<HTMLDivElement>) {
    const next = event.relatedTarget;
    if (next === null) return;
    if (next instanceof Node && event.currentTarget.contains(next)) return;
    setOpen(false);
  }

  return (
    <div ref={rootRef} className={styles.root} data-open={open || undefined} onBlur={handleBlur}>
      <button
        ref={triggerRef}
        type="button"
        className={styles.trigger}
        aria-expanded={open}
        aria-controls={panelId}
        onClick={() => {
          setOpen((value) => !value);
        }}
      >
        예매하기
        <span className={styles.caret} aria-hidden="true">
          ▾
        </span>
      </button>
      <div className={styles.panel} id={panelId} hidden={!open}>
        <ul className={styles.list} aria-label="예매할 영화관">
          {links.map((link) => (
            <li key={link.cinema}>
              <a
                className={styles.item}
                data-kind={link.kind}
                href={link.url}
                target="_blank"
                rel="noopener noreferrer"
                onClick={() => {
                  setOpen(false);
                }}
              >
                <span className={styles.cinema}>{link.cinema}</span>
                <span className={styles.hint}>{KIND_HINTS[link.kind]}</span>
                <span className="visually-hidden">(새 탭에서 열림)</span>
                <span className={styles.external} aria-hidden="true">
                  ↗
                </span>
              </a>
            </li>
          ))}
        </ul>
      </div>
    </div>
  );
}
