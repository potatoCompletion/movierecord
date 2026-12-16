import { describe, expect, it } from 'vitest';
import type { RecordResponse } from '../../../api/generated/model';
import { recordFixture } from '../../../test/fixtures';
import { parseDraftValues } from './draftValues';
import {
  linkedContent,
  newRecordValues,
  toggleEmotion,
  todayOnDevice,
  toRecordRequest,
  validateRecord,
  valuesFromRecord,
} from './formValues';

const TODAY = '2026-12-16';

function fromQuery(query: string) {
  return newRecordValues(new URLSearchParams(query), TODAY);
}

describe('newRecordValues: 쿼리로 미리 채우기', () => {
  it('작품 정보가 모두 맞으면 작품을 고른 상태다', () => {
    expect(fromQuery('tmdbId=12&mediaType=tv&title=등대지기들&posterPath=/a.jpg')).toMatchObject({
      title: '등대지기들',
      content: { tmdbId: 12, mediaType: 'tv', posterPath: '/a.jpg', title: '등대지기들' },
      watchedDate: TODAY,
      rating: null,
    });
  });

  it.each(['mediaType=person&tmdbId=1', 'mediaType=MOVIE&tmdbId=1', 'tmdbId=1', 'mediaType=movie', 'mediaType=movie&tmdbId=1e3', 'mediaType=movie&tmdbId=0'])(
    '작품 정보가 맞지 않으면 제목만 채운다: %s',
    (query) => {
      expect(fromQuery(`${query}&title=제목&posterPath=/a.jpg`)).toMatchObject({ title: '제목', content: null });
    },
  );

  it('포스터 경로 형식이 틀리면 포스터만 버리고, 긴 제목은 자른다', () => {
    expect(fromQuery('tmdbId=1&mediaType=movie&title=a&posterPath=https://evil.example/a.jpg').content?.posterPath).toBeNull();
    expect(fromQuery(`title=${'가'.repeat(300)}`).title).toHaveLength(200);
  });
});

describe('저장 요청', () => {
  it('받은 기록을 그대로 저장하면 모든 값이 같다(선택 필드 null 포함)', () => {
    const records: RecordResponse[] = [
      recordFixture,
      { ...recordFixture, oneLiner: null, goodPoints: null, badPoints: null, content: null },
      { ...recordFixture, content: { tmdbId: 3_000_000_000, mediaType: 'tv', posterPath: null } },
      // 서버 렌더링 폼이 저장한 줄바꿈과 앞뒤 공백, 함께 저장된 "없음"도 손대지 않는다.
      { ...recordFixture, title: ' 제목 ', goodPoints: ' 첫 줄\r\n둘째 줄 ', emotions: ['SAD', 'NONE'] },
    ];
    for (const record of records) {
      const request = toRecordRequest(valuesFromRecord(record));
      const { title, watchedDate, rating, oneLiner, goodPoints, badPoints, immersion, story, emotions, taste, content } = record;
      expect(request).toEqual({
        title, watchedDate, rating, oneLiner, goodPoints, badPoints, immersion, story, emotions, taste, ...content,
      });
    }
  });

  it('작품이 없으면 mediaType 을 null 로 보내지 않고 뺀다', () => {
    const request = toRecordRequest(valuesFromRecord({ ...recordFixture, content: null }));
    expect(Object.keys(request ?? {})).not.toContain('mediaType');
    expect(Object.keys(request ?? {})).not.toContain('tmdbId');
  });

  it('고른 뒤 제목을 바꾸면 작품을 연결하지 않고, 되돌리면 다시 연결한다', () => {
    const values = valuesFromRecord(recordFixture);
    const renamed = { ...values, title: `${values.title} 2` };
    expect(linkedContent(renamed)).toBeNull();
    expect(toRecordRequest(renamed)).not.toHaveProperty('tmdbId');
    expect(linkedContent({ ...renamed, title: values.title })).toEqual(values.content);
  });

  it('지금 규칙으로 저장할 수 없는 예전 별점은 다시 고르게 한다', () => {
    for (const rating of [0, 3.7, 5.5]) {
      const values = valuesFromRecord({ ...recordFixture, rating });
      expect(values.rating).toBeNull();
      expect(validateRecord(values).rating).toHaveLength(1);
    }
  });
});

describe('toggleEmotion', () => {
  it('없음은 다른 감정과 함께 고를 수 없다', () => {
    expect(toggleEmotion(['FUNNY', 'SAD'], 'NONE')).toEqual(['NONE']);
    expect(toggleEmotion(['NONE'], 'SAD')).toEqual(['SAD']);
    expect(toggleEmotion(['NONE'], 'NONE')).toEqual([]);
  });

  it('고른 순서와 관계없이 enum 순서를 지킨다(종이색 기준)', () => {
    expect(toggleEmotion(['SCARY'], 'FUNNY')).toEqual(['FUNNY', 'SCARY']);
  });

  it('함께 저장된 예전 값은 빼기만 하면 나머지를 그대로 둔다', () => {
    expect(toggleEmotion(['FUNNY', 'SAD', 'NONE'], 'FUNNY')).toEqual(['SAD', 'NONE']);
    expect(toggleEmotion(['SAD', 'NONE'], 'FUNNY')).toEqual(['FUNNY', 'SAD']);
  });
});

describe('검사와 날짜', () => {
  it('글자 수는 서버(Java 문자열 길이)처럼 UTF-16 단위로 센다', () => {
    const values = valuesFromRecord(recordFixture);
    expect(validateRecord({ ...values, oneLiner: '🎬'.repeat(500) })).toEqual({});
    expect(Object.keys(validateRecord({ ...values, oneLiner: `${'🎬'.repeat(500)}a` }))).toEqual(['oneLiner']);
  });

  it('오늘은 기기의 날짜다(UTC 가 아니다)', () => {
    expect(todayOnDevice(new Date(2026, 0, 5, 0, 30))).toBe('2026-01-05');
    expect(todayOnDevice(new Date(2026, 11, 31, 23, 59))).toBe('2026-12-31');
  });
});

describe('parseDraftValues', () => {
  const values = valuesFromRecord(recordFixture);

  it('폼의 값은 JSON 을 거쳐도 그대로 읽는다', () => {
    for (const original of [values, fromQuery(''), { ...values, emotions: ['SAD', 'NONE'] as const }]) {
      expect(parseDraftValues(JSON.parse(JSON.stringify(original)))).toEqual(original);
    }
  });

  it.each([
    null,
    'text',
    [],
    {},
    { ...values, title: 1 },
    { ...values, rating: 4.2 },
    { ...values, rating: '4' },
    { ...values, emotions: ['ANGRY'] },
    { ...values, emotions: ['SAD', 'SAD'] },
    { ...values, emotions: 'SAD' },
    { ...values, immersion: 'GREAT' },
    { ...values, taste: undefined },
    { ...values, watchedDate: '어제' },
    { ...values, content: { ...values.content, posterPath: '//evil.example/a.jpg' } },
    { ...values, content: { ...values.content, mediaType: 'person' } },
    { ...values, content: { ...values.content, tmdbId: -1 } },
  ])('모양이 깨졌으면 버린다: %j', (raw) => {
    expect(parseDraftValues(raw)).toBeNull();
  });
});
