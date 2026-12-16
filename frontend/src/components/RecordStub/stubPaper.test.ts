import { describe, expect, it } from 'vitest';
import tokens from '../../styles/tokens.css?raw';

function token(name: string): string {
  const value = new RegExp(`--${name}:\\s*(#[0-9a-f]{6})`).exec(tokens)?.[1];
  if (!value) throw new Error(`tokens.css 에 --${name} 가 없습니다`);
  return value;
}

function luminance(hex: string): number {
  const [r = 0, g = 0, b = 0] = [1, 3, 5]
    .map((start) => parseInt(hex.slice(start, start + 2), 16) / 255)
    .map((channel) => (channel <= 0.04045 ? channel / 12.92 : ((channel + 0.055) / 1.055) ** 2.4));
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

function contrast(a: string, b: string): number {
  const [light = 0, dark = 0] = [luminance(a), luminance(b)].sort((x, y) => y - x);
  return (light + 0.05) / (dark + 0.05);
}

const PAPERS = ['paper', 'stub-paper-funny', 'stub-paper-tense', 'stub-paper-sad', 'stub-paper-linger', 'stub-paper-scary', 'stub-paper-none'];

describe('스텁 종이 위 글자 대비(WCAG AA 4.5:1)', () => {
  it.each(PAPERS)('%s', (paper) => {
    for (const ink of ['paper-ink', 'paper-ink-soft', 'paper-rating']) {
      expect(contrast(token(paper), token(ink)), ink).toBeGreaterThanOrEqual(4.5);
    }
  });
});
