/** TMDB known_for_department 값을 화면 문구로. 모르는 값은 그대로 보여 준다. */
const DEPARTMENT_LABELS: Readonly<Record<string, string>> = {
  Acting: '배우',
  Directing: '감독',
  Writing: '각본',
  Production: '제작',
  Sound: '음악',
  Camera: '촬영',
  Editing: '편집',
  Art: '미술',
  'Costume & Make-Up': '의상·분장',
  'Visual Effects': '시각효과',
  Lighting: '조명',
  Crew: '스태프',
};

export function departmentLabel(department: string): string {
  return DEPARTMENT_LABELS[department] ?? department;
}

const ISO_DATE = /^(\d{4})-(\d{2})-(\d{2})$/;

/** "1974-11-11" → "1974년 11월 11일". 형식이 다르면 받은 문자열을 그대로 돌려준다. */
export function formatKoreanDate(value: string): string {
  const match = ISO_DATE.exec(value);
  if (!match) return value;
  const [, year, month, day] = match;
  return `${year}년 ${String(Number(month))}월 ${String(Number(day))}일`;
}

/** 인물 생년월일. {@link formatKoreanDate} 와 같다. */
export const formatBirthday = formatKoreanDate;

/** "2024-06-01" → "2024.06.01"(감상 기록 날짜, 서버 렌더링 화면과 같은 표기). 형식이 다르면 그대로. */
export function formatDotDate(value: string): string {
  return ISO_DATE.test(value) ? value.replaceAll('-', '.') : value;
}

/** "2010-07-15" → "2010". yyyy 로 시작하지 않으면 null. */
export function yearOf(value: string | null | undefined): string | null {
  const match = value ? /^(\d{4})/.exec(value) : null;
  return match?.[1] ?? null;
}

/** 37000 → "37,000". */
export function formatCount(value: number): string {
  return value.toLocaleString('ko-KR');
}

/** 평점을 소수 한 자리로(4.25 → "4.3", 4 → "4.0"). */
export function formatRating(value: number): string {
  return value.toFixed(1);
}

/** TMDB 는 ID 를 int32 로 정의한다. API 도 이보다 큰 ID 는 400 으로 거절한다(api/openapi.yaml). */
export const MAX_TMDB_ID = 2_147_483_647;

/**
 * 라우트 파라미터를 TMDB ID 로 해석한다. 숫자 1~10자리이고 1 이상 {@link MAX_TMDB_ID} 이하가 아니면 null.
 * 서버 렌더링 경로(`[0-9]{1,10}`)처럼 앞자리 0 은 받는다(`/movie/027205` → 27205).
 * 생성 클라이언트가 이 숫자로 요청 경로를 만들므로, 문자열을 경로에 그대로 넣지 않게 여기서 막는다.
 */
export function parseTmdbId(raw: string | undefined): number | null {
  if (raw === undefined || !/^\d{1,10}$/.test(raw)) return null;
  const id = Number(raw);
  return id >= 1 && id <= MAX_TMDB_ID ? id : null;
}

/**
 * 라우트 파라미터를 감상 기록 ID 로 해석한다. 1 이상의 정수가 아니면 null. API 는 int64 를 받지만 JS 가 정확히 나타낼 수 있는
 * 범위까지만 받는다(넘으면 다른 ID 로 바뀌어 요청될 수 있다).
 */
export function parseRecordId(raw: string | undefined): number | null {
  if (raw === undefined || !/^\d{1,16}$/.test(raw)) return null;
  const id = Number(raw);
  return id >= 1 && Number.isSafeInteger(id) ? id : null;
}

/** "2026-12-10" → "12월 10일"(박스오피스 기준일, 서버 렌더링 홈과 같은 표기). 형식이 다르면 그대로. */
export function formatMonthDay(value: string): string {
  const match = ISO_DATE.exec(value);
  if (!match) return value;
  const [, , month, day] = match;
  return `${String(Number(month))}월 ${String(Number(day))}일`;
}

/**
 * 날짜(yyyy-MM-dd)의 월·일을 "MM.dd" 로(개봉일, 감상평 작성일. 서버 렌더링 홈과 같은 표기).
 * 서버가 준 한국 날짜를 그대로 쓴다(브라우저 시간대로 바꾸지 않는다). 형식이 다르면 null.
 */
export function formatDotMonthDay(value: string): string | null {
  const match = ISO_DATE.exec(value);
  return match ? `${match[2] ?? ''}.${match[3] ?? ''}` : null;
}

/** 개봉까지 남은 날 → "D-DAY", "D-3". 재개봉이면 앞에 "재개봉 · " 를 붙인다(서버 렌더링 홈과 같은 문구). */
export function ddayLabel(ddays: number, reRelease: boolean): string {
  const dday = ddays === 0 ? 'D-DAY' : `D-${String(ddays)}`;
  return reRelease ? `재개봉 · ${dday}` : dday;
}

const ISO_DATE_TIME = /^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})/;

/**
 * 서버 일시("2026-12-09T21:30:05+09:00") → "2026.12.09 21:30". 서버가 준 서울 시각을 그대로 쓴다(브라우저 시간대로 바꾸지 않는다).
 * 형식이 다르면 그대로.
 */
export function formatDotDateTime(value: string): string {
  const match = ISO_DATE_TIME.exec(value);
  return match ? `${formatDotDate(match[1] ?? '')} ${match[2] ?? ''}` : value;
}

/** 서버 일시의 날짜만 "2026.12.09" 로. 나머지는 {@link formatDotDateTime} 과 같다. */
export function formatDotDateOf(value: string): string {
  const match = ISO_DATE_TIME.exec(value);
  return match ? formatDotDate(match[1] ?? '') : value;
}
