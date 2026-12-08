import { vi } from 'vitest';
import type { PersonDetail, Problem } from '../api/generated/model';

type MockReply =
  | { status: 200; body: PersonDetail }
  | { status: number; body: Problem; headers?: Record<string, string> }
  | { networkError: true };

/** 전역 fetch 를 응답 순서대로 돌려주는 목으로 바꾼다. 본문은 생성된 모델 타입으로 검사된다. */
export function mockFetch(...replies: MockReply[]) {
  const queue = [...replies];
  // 호출 인자(URL)는 테스트가 fetchMock.mock.calls 로 확인한다.
  const fetchMock = vi.fn<(input: RequestInfo | URL) => Promise<Response>>(() => {
    const reply = queue.length > 1 ? queue.shift() : queue[0];
    if (!reply) return Promise.reject(new Error('mockFetch: 응답이 없습니다'));
    if ('networkError' in reply) return Promise.reject(new TypeError('Failed to fetch'));
    const contentType = reply.status === 200 ? 'application/json' : 'application/problem+json';
    const headers = { 'content-type': contentType, ...('headers' in reply ? reply.headers : {}) };
    return Promise.resolve(new Response(JSON.stringify(reply.body), { status: reply.status, headers }));
  });
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}
