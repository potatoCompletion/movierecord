import { useGetMovieBookingLinks } from '../../api/generated/content/content';
import type { BookingLink, BookingLinkKind } from '../../api/generated/model';
import { useDisclosure } from '../../lib/useDisclosure';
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
 * - 링크: 새 탭, `rel="noopener noreferrer"`. 여닫는 동작은 useDisclosure 가 맡고, 링크를 골라도 닫는다.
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
  const { open, rootRef, triggerRef, panelId, onBlur, toggle, close } = useDisclosure<HTMLDivElement>();

  return (
    <div ref={rootRef} className={styles.root} data-open={open || undefined} onBlur={onBlur}>
      <button
        ref={triggerRef}
        type="button"
        className={styles.trigger}
        aria-expanded={open}
        aria-controls={panelId}
        onClick={toggle}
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
                onClick={close}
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
