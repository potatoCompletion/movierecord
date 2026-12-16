import { vi } from 'vitest';
import type { CurrentUser, PersonDetail, Problem } from '../api/generated/model';

type MockReply =
  | { status: 200; body: PersonDetail }
  | { status: number; body: Problem; headers?: Record<string, string> }
  /** 스펙 밖의 응답(프록시가 돌려준 HTML 등). */
  | { status: number; rawBody: string; contentType: string }
  | { networkError: true };

function toResponse(reply: Exclude<MockReply, { networkError: true }>): Response {
  if ('rawBody' in reply) {
    return new Response(reply.rawBody, { status: reply.status, headers: { 'content-type': reply.contentType } });
  }
  const contentType = reply.status === 200 ? 'application/json' : 'application/problem+json';
  const headers = { 'content-type': contentType, ...('headers' in reply ? reply.headers : {}) };
  return new Response(JSON.stringify(reply.body), { status: reply.status, headers });
}

export function problemResponse(status: number, code: string, extra: Partial<Problem> = {}): Response {
  const body: Problem = { type: 'about:blank', title: 'Error', status, code, ...extra };
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/problem+json' } });
}

export function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });
}

export function noContentResponse(): Response {
  return new Response(null, { status: 204 });
}

function urlOf(input: RequestInfo | URL): string {
  return typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
}

/** "METHOD /path" (쿼리 제외). */
export function routeKey(input: RequestInfo | URL, init?: RequestInit): string {
  const path = new URL(urlOf(input), 'http://localhost').pathname;
  return `${(init?.method ?? 'GET').toUpperCase()} ${path}`;
}

export type Route = (init: RequestInit, url: URL) => Response | Promise<Response>;

/**
 * 모든 화면의 헤더가 부르는 인증 API 기본 응답. 기본은 비로그인(GET /api/me 401 → 재발급 401).
 * CSRF 쿠키 발급도 흉내 낸다.
 */
function sessionRoutes(user: CurrentUser | null): Record<string, Route> {
  return {
    'GET /api/auth/csrf': () => {
      document.cookie = 'XSRF-TOKEN=test-csrf; path=/';
      return noContentResponse();
    },
    'GET /api/me': () => (user ? jsonResponse(user) : problemResponse(401, 'UNAUTHENTICATED')),
    'POST /api/auth/refresh': () => problemResponse(401, 'REFRESH_INVALID'),
  };
}

/**
 * 전역 fetch 를 응답 순서대로 돌려주는 목으로 바꾼다. 마지막 응답은 이후 호출에도 반복한다.
 * 본문은 생성된 모델 타입으로 검사된다.
 *
 * 헤더의 로그인 상태 확인(GET /api/me 등 인증 API)은 비로그인 응답으로 따로 답하고, 돌려주는 목의 호출 기록에 넣지 않는다.
 */
export function mockFetch(...replies: MockReply[]) {
  const queue = [...replies];
  // 호출 인자(URL)는 테스트가 fetchMock.mock.calls 로 확인한다.
  const fetchMock = vi.fn<(input: RequestInfo | URL) => Promise<Response>>(() => {
    const reply = queue.length > 1 ? queue.shift() : queue[0];
    if (!reply) return Promise.reject(new Error('mockFetch: 응답이 없습니다'));
    if ('networkError' in reply) return Promise.reject(new TypeError('Failed to fetch'));
    return Promise.resolve(toResponse(reply));
  });
  const auth = sessionRoutes(null);
  vi.stubGlobal(
    'fetch',
    vi.fn((input: RequestInfo | URL, init?: RequestInit) => {
      const route = auth[routeKey(input, init)];
      return route ? Promise.resolve(route(init ?? {}, new URL(urlOf(input), 'http://localhost'))) : fetchMock(input);
    }),
  );
  return fetchMock;
}

interface AuthApiOptions {
  /** GET /api/me 가 돌려줄 사용자. null 이면 비로그인. */
  user?: CurrentUser | null;
  /** "METHOD /path" → 응답. 기본 인증 응답을 덮어쓴다. */
  routes?: Record<string, Route>;
}

/** 인증 화면 테스트용. 경로별로 답하고, 모든 호출을 "METHOD /path" 와 요청 정보로 기록한다. */
export function mockAuthApi({ user = null, routes = {} }: AuthApiOptions = {}) {
  const table: Record<string, Route> = { ...sessionRoutes(user), ...routes };
  const calls: { key: string; init: RequestInit; search: string }[] = [];
  const fetchMock = vi.fn((input: RequestInfo | URL, init: RequestInit = {}) => {
    const key = routeKey(input, init);
    const url = new URL(urlOf(input), 'http://localhost');
    calls.push({ key, init, search: url.search });
    const route = table[key];
    if (!route) return Promise.reject(new Error(`mockAuthApi: ${key} 응답이 없습니다`));
    return Promise.resolve(route(init, url));
  });
  vi.stubGlobal('fetch', fetchMock);
  return { fetchMock, calls, keys: () => calls.map((call) => call.key) };
}

export const userFixture: CurrentUser = {
  id: 9_200_001,
  username: 'reel_keeper',
  nickname: '영사기사',
  role: 'USER',
  provider: null,
};

export const adminFixture: CurrentUser = { ...userFixture, id: 9_200_002, username: 'booth_admin', nickname: '관리인', role: 'ADMIN' };
