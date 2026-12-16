import type { RecordEmotion, RecordImmersion, RecordStory, RecordTaste } from '../api/generated/model';

/**
 * 감상 기록 선택지의 표시 이름. API 는 enum 이름만 주고받으므로(docs/spa-migration 결정 표) 화면 문구는 여기 한 곳에 둔다.
 * 서버 enum(backend 의 record/enums)의 displayName 과 같은 값이다. 서버 렌더링 화면과 어긋나지 않게 함께 바꾼다.
 */
export const EMOTION_LABELS: Readonly<Record<RecordEmotion, string>> = {
  FUNNY: '웃김',
  TENSE: '긴장',
  SAD: '슬픔',
  LINGERING: '여운',
  SCARY: '공포',
  NONE: '없음',
};

export const IMMERSION_LABELS: Readonly<Record<RecordImmersion, string>> = {
  GOOD: '좋음',
  NORMAL: '보통',
  BAD: '별로',
};

export const STORY_LABELS: Readonly<Record<RecordStory, string>> = {
  CONVINCING: '납득됨',
  SO_SO: '그냥저냥',
  BAD: '별로',
};

export const TASTE_LABELS: Readonly<Record<RecordTaste, string>> = {
  MATCH: '맞음',
  MISMATCH: '안맞음',
};
