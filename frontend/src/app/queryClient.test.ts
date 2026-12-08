import { describe, expect, it } from 'vitest';
import { ApiError } from '../api/http';
import { shouldRetry } from './queryClient';

describe('shouldRetry', () => {
  it('네트워크 오류와 503 이 아닌 5xx 만 한 번 다시 시도한다', () => {
    expect(shouldRetry(0, new ApiError(0, undefined))).toBe(true);
    expect(shouldRetry(0, new ApiError(500, undefined))).toBe(true);
    expect(shouldRetry(1, new ApiError(500, undefined))).toBe(false);
    expect(shouldRetry(0, new ApiError(503, undefined))).toBe(false);
    expect(shouldRetry(0, new ApiError(404, undefined))).toBe(false);
    expect(shouldRetry(0, new Error('boom'))).toBe(false);
  });
});
