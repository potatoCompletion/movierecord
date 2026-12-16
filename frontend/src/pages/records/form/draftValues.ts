import { RecordImmersion, RecordStory, RecordTaste } from '../../../api/generated/model';
import { readDraft, removeDraft, type DraftSlot } from '../../../lib/draftStorage';
import { safePosterPath } from '../../../lib/imageUrl';
import { EMOTION_ORDER, isContentMediaType, isValidRating, type RecordFormValues, type SelectedContent } from './formValues';

export interface RecordDraft {
  savedAt: number;
  values: RecordFormValues;
}

type Fields = Readonly<Record<string, unknown>>;

function isObject(value: unknown): value is Fields {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/** 고른 값이거나 아직 고르지 않은 null 인지. */
function isChoiceOrNull<T extends string>(choices: Readonly<Record<string, T>>, value: unknown): value is T | null {
  return value === null || Object.values(choices).some((choice) => choice === value);
}

function isContent(value: unknown): value is SelectedContent {
  if (!isObject(value)) return false;
  const { tmdbId, mediaType, posterPath, title } = value;
  return (
    Number.isSafeInteger(tmdbId) &&
    Number(tmdbId) >= 1 &&
    isContentMediaType(mediaType) &&
    (posterPath === null || (typeof posterPath === 'string' && safePosterPath(posterPath) !== null)) &&
    typeof title === 'string'
  );
}

/** 저장소에서 읽은 값의 모양을 검사한다. 하나라도 어긋나면 null(일부만 살리지 않는다). */
export function parseDraftValues(raw: unknown): RecordFormValues | null {
  if (!isObject(raw)) return null;
  const { title, content, rating, emotions, immersion, story, taste, oneLiner, goodPoints, badPoints, watchedDate } = raw;
  if (
    typeof title !== 'string' ||
    typeof oneLiner !== 'string' ||
    typeof goodPoints !== 'string' ||
    typeof badPoints !== 'string' ||
    typeof watchedDate !== 'string' ||
    !/^(?:\d{4}-\d{2}-\d{2})?$/.test(watchedDate) ||
    !(content === null || isContent(content)) ||
    !(rating === null || (typeof rating === 'number' && isValidRating(rating))) ||
    !Array.isArray(emotions) ||
    !isChoiceOrNull(RecordImmersion, immersion) ||
    !isChoiceOrNull(RecordStory, story) ||
    !isChoiceOrNull(RecordTaste, taste)
  ) {
    return null;
  }
  const known = EMOTION_ORDER.filter((emotion) => emotions.includes(emotion));
  if (known.length !== emotions.length) return null;
  return { title, content, rating, emotions: known, immersion, story, taste, oneLiner, goodPoints, badPoints, watchedDate };
}

/** 이어 쓸 임시 저장. 모양이 깨진 것은 지우고 없는 것으로 본다. */
export function loadRecordDraft(slot: DraftSlot): RecordDraft | null {
  const stored = readDraft(slot);
  if (!stored) return null;
  const values = parseDraftValues(stored.values);
  if (!values) {
    removeDraft(slot);
    return null;
  }
  return { savedAt: stored.savedAt, values };
}
