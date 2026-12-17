import type { ListRecordsFilter, ListRecordsSort, RecordSummary } from '../../api/generated/model';

/** 한 페이지의 기록 수. 서버 렌더링 목록과 같아 기존 `?page=` 링크가 같은 기록을 가리킨다. */
export const PAGE_SIZE = 20;
/** API 가 받는 페이지 번호의 상한(api/openapi.yaml). */
const MAX_PAGE = 1_000_000;

/** 정렬 선택지와 문구. 서버 렌더링 목록(SortOption)과 같은 순서·이름이다. */
export const SORT_OPTIONS = [
  { value: 'latest', label: '최신순' },
  { value: 'rating', label: '별점순' },
  { value: 'title', label: '제목순' },
] as const satisfies readonly { value: ListRecordsSort; label: string }[];

/** 목록 조건. 전부 URL 쿼리에 둔다(새로고침·뒤로 가기·링크 공유로 같은 목록이 열린다). */
export interface ListState {
  /** 0부터 */
  page: number;
  sort: ListRecordsSort;
  filter: ListRecordsFilter;
}

/** 두 목록 화면(감상평, 마이페이지의 내 기록)에 모두 있는 조건. */
export type PageState = Pick<ListState, 'page' | 'sort'>;

/**
 * URL 쿼리를 목록 조건으로 읽는다. API 는 허용 밖 값을 400 으로 거절하므로 여기서 기본값으로 바꿔 예전 링크도 열리게 한다.
 * 정렬은 서버 렌더링 목록처럼 대소문자를 구분하지 않는다.
 */
export function parseListState(params: URLSearchParams): ListState {
  const rawPage = params.get('page') ?? '';
  const page = /^\d{1,7}$/.test(rawPage) ? Number(rawPage) : 0;
  const rawSort = params.get('sort')?.toLowerCase();
  return {
    page: page <= MAX_PAGE ? page : 0,
    sort: SORT_OPTIONS.find((option) => option.value === rawSort)?.value ?? 'latest',
    filter: params.get('filter') === 'mine' ? 'mine' : 'all',
  };
}

/** 목록 조건의 주소. 기본값은 쿼리에서 뺀다. */
export function recordsHref({ page, sort, filter }: ListState): string {
  const params = pageParams({ page, sort });
  if (filter !== 'all') params.set('filter', filter);
  return withQuery('/records', params);
}

/** 마이페이지 "내 기록"의 주소. 항상 내 기록이라 filter 가 없다. */
export function myRecordsHref(state: PageState): string {
  return withQuery('/my-page/records', pageParams(state));
}

function pageParams({ page, sort }: PageState): URLSearchParams {
  const params = new URLSearchParams();
  if (page > 0) params.set('page', String(page));
  if (sort !== 'latest') params.set('sort', sort);
  return params;
}

function withQuery(path: string, params: URLSearchParams): string {
  const query = params.toString();
  return query === '' ? path : `${path}?${query}`;
}

export interface MonthGroup {
  /** "2026-05" */
  key: string;
  /** "2026년 5월" */
  label: string;
  records: RecordSummary[];
}

/** 감상일 최신순으로 온 기록을 연·월이 같은 것끼리 묶는다. 받은 순서를 바꾸지 않는다. */
export function groupByMonth(records: readonly RecordSummary[]): MonthGroup[] {
  return records.reduce<MonthGroup[]>((groups, record) => {
    const key = record.watchedDate.slice(0, 7);
    const last = groups.at(-1);
    if (last?.key === key) return [...groups.slice(0, -1), { ...last, records: [...last.records, record] }];
    const [year = '', month = ''] = key.split('-');
    return [...groups, { key, label: `${year}년 ${String(Number(month))}월`, records: [record] }];
  }, []);
}

/** 현재 페이지 양옆으로 보일 번호의 수. */
const PAGE_NEIGHBORS = 1;

/**
 * 페이지 번호 줄. 처음·끝·현재 주변만 두고 건너뛴 자리는 'gap' 이다. 한 쪽만 건너뛰면 줄임표 대신 그 번호를 보인다.
 * 번호는 0부터다.
 */
export function pageItems(current: number, totalPages: number): (number | 'gap')[] {
  const shown = Array.from({ length: totalPages }, (_, page) => page).filter(
    (page) => page === 0 || page === totalPages - 1 || Math.abs(page - current) <= PAGE_NEIGHBORS,
  );
  return shown.flatMap((page, index) => {
    const previous = shown[index - 1];
    if (previous === undefined || page - previous === 1) return [page];
    return page - previous === 2 ? [page - 1, page] : ['gap' as const, page];
  });
}
