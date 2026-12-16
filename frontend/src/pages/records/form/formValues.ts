import {
  ContentMediaType,
  RecordEmotion,
  type RecordImmersion,
  type RecordRequest,
  type RecordResponse,
  type RecordStory,
  type RecordTaste,
} from '../../../api/generated/model';
import { parseTmdbId } from '../../../lib/format';
import { safePosterPath } from '../../../lib/imageUrl';

/** 고른 작품. title 은 고를 때의 제목이다. 제목을 바꾸면 더 이상 이 작품이 아니다({@link linkedContent}). */
export interface SelectedContent {
  tmdbId: number;
  mediaType: ContentMediaType;
  posterPath: string | null;
  title: string;
}

/** 폼이 들고 있는 값. 고르지 않은 선택지는 null, 비운 글은 '' 이다. */
export interface RecordFormValues {
  title: string;
  content: SelectedContent | null;
  rating: number | null;
  /** enum 순서를 지킨다. 첫 감정이 종이색을 정한다(저장한 뒤의 목록·상세와 같은 기준). */
  emotions: readonly RecordEmotion[];
  immersion: RecordImmersion | null;
  story: RecordStory | null;
  taste: RecordTaste | null;
  oneLiner: string;
  goodPoints: string;
  badPoints: string;
  /** yyyy-MM-dd. 비어 있으면 '' */
  watchedDate: string;
}

export type RecordField = keyof RecordRequest;
export type RecordFormErrors = Partial<Record<RecordField, string[]>>;

/** 화면에 놓인 순서. 첫 오류로 포커스를 옮길 때 쓴다. */
export const RECORD_FIELDS: readonly RecordField[] = [
  'title',
  'tmdbId',
  'mediaType',
  'posterPath',
  'rating',
  'emotions',
  'immersion',
  'story',
  'taste',
  'oneLiner',
  'goodPoints',
  'badPoints',
  'watchedDate',
];

/** 작품 고르기 한 곳에서 보이는 필드들. */
export const CONTENT_FIELDS = ['title', 'tmdbId', 'mediaType', 'posterPath'] as const satisfies readonly RecordField[];

export const EMOTION_ORDER: readonly RecordEmotion[] = Object.values(RecordEmotion);

/** 서버(RecordForm)의 @Size 와 같은 값. Java 와 JS 의 문자열 길이는 둘 다 UTF-16 단위라 length 로 센다. */
export const TITLE_MAX = 200;
export const TEXT_MAX = 1000;

export const RATING_STEP = 0.5;
export const RATING_MAX = 5;

/** 저장할 수 있는 별점(0.5~5.0, 0.5 단위)인지. */
export function isValidRating(value: number): boolean {
  return value >= RATING_STEP && value <= RATING_MAX && Number.isInteger(value / RATING_STEP);
}

/** 사용자 기기의 오늘(yyyy-MM-dd). toISOString 은 UTC 날짜라 쓰지 않는다. */
export function todayOnDevice(now = new Date()): string {
  const pad = (value: number, length: number) => String(value).padStart(length, '0');
  return `${pad(now.getFullYear(), 4)}-${pad(now.getMonth() + 1, 2)}-${pad(now.getDate(), 2)}`;
}

export function isContentMediaType(value: unknown): value is ContentMediaType {
  return Object.values(ContentMediaType).some((type) => type === value);
}

/**
 * 작성 화면의 처음 값. 쿼리(tmdbId, mediaType, title, posterPath)는 서버 렌더링 화면과 같은 이름이고, 믿을 수 없는 값이라 형식을
 * 검사한다. 작품 ID·종류·제목이 모두 맞아야 작품을 고른 것으로 보고, 아니면 제목만 채운다.
 */
export function newRecordValues(params: URLSearchParams, today = todayOnDevice()): RecordFormValues {
  const title = (params.get('title') ?? '').slice(0, TITLE_MAX);
  const tmdbId = parseTmdbId(params.get('tmdbId') ?? undefined);
  const mediaType = params.get('mediaType');
  const content =
    tmdbId !== null && isContentMediaType(mediaType) && title.trim() !== ''
      ? { tmdbId, mediaType, posterPath: safePosterPath(params.get('posterPath')), title }
      : null;
  return {
    title,
    content,
    rating: null,
    emotions: [],
    immersion: null,
    story: null,
    taste: null,
    oneLiner: '',
    goodPoints: '',
    badPoints: '',
    watchedDate: today,
  };
}

/** 수정 화면의 처음 값. 지금 규칙으로 저장할 수 없는 예전 별점은 고르지 않은 것으로 두고 다시 고르게 한다. */
export function valuesFromRecord(record: RecordResponse): RecordFormValues {
  const { content } = record;
  return {
    title: record.title,
    content: content
      ? {
          tmdbId: content.tmdbId,
          mediaType: content.mediaType,
          posterPath: content.posterPath ?? null,
          title: record.title,
        }
      : null,
    rating: isValidRating(record.rating) ? record.rating : null,
    emotions: record.emotions,
    immersion: record.immersion,
    story: record.story,
    taste: record.taste,
    oneLiner: record.oneLiner ?? '',
    goodPoints: record.goodPoints ?? '',
    badPoints: record.badPoints ?? '',
    watchedDate: record.watchedDate,
  };
}

/** 저장할 때 연결할 작품. 고른 뒤 제목을 바꿨으면 다른 작품일 수 있으므로 연결하지 않는다. */
export function linkedContent({ title, content }: Pick<RecordFormValues, 'title' | 'content'>): SelectedContent | null {
  return content?.title === title ? content : null;
}

/**
 * 감정 고르기·빼기. "없음"은 다른 감정과 함께 고를 수 없다: 없음을 고르면 나머지를, 다른 감정을 고르면 없음을 뺀다.
 * 서버는 함께 저장하는 것을 막지 않으므로 예전 기록에는 둘 다 있을 수 있다. 사용자가 새로 고를 때만 정리한다.
 */
export function toggleEmotion(emotions: readonly RecordEmotion[], target: RecordEmotion): RecordEmotion[] {
  if (emotions.includes(target)) return emotions.filter((emotion) => emotion !== target);
  if (target === 'NONE') return ['NONE'];
  return EMOTION_ORDER.filter((emotion) => emotion === target || (emotion !== 'NONE' && emotions.includes(emotion)));
}

export function sameValues(a: RecordFormValues, b: RecordFormValues): boolean {
  return (Object.keys(a) as (keyof RecordFormValues)[]).every((key) => JSON.stringify(a[key]) === JSON.stringify(b[key]));
}

export const FIELD_MESSAGES = {
  title: '작품을 고르거나 제목을 적어 주세요.',
  titleTooLong: `제목은 ${String(TITLE_MAX)}자까지 적을 수 있어요.`,
  rating: '별점을 골라 주세요.',
  emotions: '감정을 하나 이상 골라 주세요.',
  immersion: '몰입감을 골라 주세요.',
  story: '스토리가 어땠는지 골라 주세요.',
  taste: '내 취향이었는지 골라 주세요.',
  textTooLong: `${String(TEXT_MAX)}자까지 적을 수 있어요. 조금만 줄여 주세요.`,
  watchedDate: '감상일을 골라 주세요.',
} as const;

/** 바로 알려 주기 위한 최소 검사. 최종 판단은 서버의 400 errors[] 다. */
export function validateRecord(values: RecordFormValues): RecordFormErrors {
  const tooLong = (text: string) => text.length > TEXT_MAX && FIELD_MESSAGES.textTooLong;
  const found: Partial<Record<RecordField, string | false>> = {
    title:
      (values.title.trim() === '' && FIELD_MESSAGES.title) ||
      (values.title.length > TITLE_MAX && FIELD_MESSAGES.titleTooLong),
    rating: values.rating === null && FIELD_MESSAGES.rating,
    emotions: values.emotions.length === 0 && FIELD_MESSAGES.emotions,
    immersion: values.immersion === null && FIELD_MESSAGES.immersion,
    story: values.story === null && FIELD_MESSAGES.story,
    taste: values.taste === null && FIELD_MESSAGES.taste,
    oneLiner: tooLong(values.oneLiner),
    goodPoints: tooLong(values.goodPoints),
    badPoints: tooLong(values.badPoints),
    watchedDate: values.watchedDate === '' && FIELD_MESSAGES.watchedDate,
  };
  return Object.fromEntries(
    Object.entries(found).flatMap(([field, message]) => (message ? [[field, [message]]] : [])),
  );
}

/**
 * 저장 요청. 수정(PUT)은 전체 교체라 폼의 값을 빠짐없이 싣는다. 작품이 없으면 작품 필드 셋을 모두 뺀다(mediaType 은 null 을
 * 받지 않는다). 필수 값이 비어 있으면 null(validateRecord 를 먼저 부른다).
 */
export function toRecordRequest(values: RecordFormValues): RecordRequest | null {
  const { rating, immersion, story, taste } = values;
  if (rating === null || immersion === null || story === null || taste === null) return null;
  const content = linkedContent(values);
  const textOrNull = (text: string) => (text.trim() === '' ? null : text);
  return {
    title: values.title,
    watchedDate: values.watchedDate,
    ...(content && { tmdbId: content.tmdbId, mediaType: content.mediaType, posterPath: content.posterPath }),
    oneLiner: textOrNull(values.oneLiner),
    immersion,
    story,
    emotions: [...values.emotions],
    goodPoints: textOrNull(values.goodPoints),
    badPoints: textOrNull(values.badPoints),
    taste,
    rating,
  };
}
