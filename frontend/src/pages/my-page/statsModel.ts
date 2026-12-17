import type { EmotionShare, MonthlyRecordCount, RecordEmotion } from '../../api/generated/model';
import { EMOTION_LABELS } from '../../lib/recordLabels';

export interface MonthColumn {
  /** "2026-03" */
  key: string;
  year: number;
  month: number;
  count: number;
  /** 가장 많은 달을 1 로 한 막대 높이. 0건이면 0 이고 막대를 그리지 않는다. */
  ratio: number;
}

/** 이어진 같은 해의 달 수. 해가 바뀌는 곳을 표시하는 데 쓴다. */
export interface YearSpan {
  year: number;
  months: number;
}

/** 월별 기록 수(오래된 달부터)를 막대와 연도 구간으로 바꾼다. */
export function monthlyColumns(counts: readonly MonthlyRecordCount[]): { months: MonthColumn[]; years: YearSpan[] } {
  const max = Math.max(...counts.map(({ count }) => count), 1);
  const months = counts.map(({ yearMonth, count }) => {
    const [year = '', month = ''] = yearMonth.split('-');
    return { key: yearMonth, year: Number(year), month: Number(month), count, ratio: count / max };
  });
  const years = [...new Set(months.map(({ year }) => year))].map((year) => ({
    year,
    months: months.filter((month) => month.year === year).length,
  }));
  return { months, years };
}

export interface EmotionSegment {
  emotion: RecordEmotion;
  label: string;
  count: number;
  /** 0~1 */
  share: number;
  /** "33%" */
  percent: string;
}

/**
 * 감정별 비율. API 의 percent 는 합을 100 으로 맞추려고 나머지를 마지막 항목에 몰아줘 건수가 같아도 다를 수 있다. 그래서 쓰지 않고
 * count 로 계산한다(반올림이라 합이 100 이 아닐 수 있다).
 */
export function emotionShares(distribution: readonly EmotionShare[]): EmotionSegment[] {
  const present = distribution.filter(({ count }) => count > 0);
  const total = present.reduce((sum, { count }) => sum + count, 0);
  return present.map(({ emotion, count }) => {
    const share = count / total;
    const rounded = Math.round(share * 100);
    return { emotion, label: EMOTION_LABELS[emotion], count, share, percent: rounded === 0 ? '1% 미만' : `${String(rounded)}%` };
  });
}

/** 취향에 맞은 편수. 서버는 비율(맞은 수 / 전체 수)만 주므로 되돌려 구한다. */
export function matchedCount(tasteMatchRate: number, totalCount: number): number {
  return Math.round(tasteMatchRate * totalCount);
}
