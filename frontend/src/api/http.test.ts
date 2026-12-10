import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  ApiError,
  customFetch,
  logoutViaServerFallback,
  onSessionExpired,
  readCsrfCookie,
  resetHttpStateForTests,
  timeoutSignal,
} from './http';

type Handler = (url: string, init: RequestInit) => Response | Promise<Response>;

function problem(status: number, code: string, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify({ type: 'about:blank', title: 'x', status, code }), {
    status,
    headers: { 'content-type': 'application/problem+json', ...headers },
  });
}

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json' } });
}

function noContent(): Response {
  return new Response(null, { status: 204 });
}

/** URL·메서드로 응답을 고르는 fetch 목. 호출 기록은 calls 로 본다. */
function stubFetch(handler: Handler) {
  const calls: { url: string; method: string; headers: Headers }[] = [];
  const fetchMock = vi.fn((input: RequestInfo | URL, init: RequestInit = {}) => {
    const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
    calls.push({ url, method: (init.method ?? 'GET').toUpperCase(), headers: new Headers(init.headers) });
    return Promise.resolve(handler(url, init));
  });
  vi.stubGlobal('fetch', fetchMock);
  return { fetchMock, calls };
}

function setCookie(value: string) {
  document.cookie = `XSRF-TOKEN=${value}; path=/`;
}

function clearCookie() {
  document.cookie = 'XSRF-TOKEN=; path=/; max-age=0';
}

const refreshCalls = (calls: { url: string }[]) => calls.filter((c) => c.url === '/api/auth/refresh').length;

beforeEach(() => {
  resetHttpStateForTests();
  localStorage.clear();
  clearCookie();
});

afterEach(() => {
  clearCookie();
});

describe('customFetch 기본 동작', () => {
  it('2xx 면 JSON 본문을 돌려주고 같은 오리진 쿠키만 보낸다', async () => {
    const { fetchMock } = stubFetch(() => json({ ok: true }));
    await expect(customFetch('/api/x', { method: 'GET' })).resolves.toEqual({ ok: true });
    expect(fetchMock).toHaveBeenCalledWith('/api/x', { credentials: 'same-origin', method: 'GET' });
  });

  it('problem+json 오류는 Problem 과 Retry-After 를 담은 ApiError 가 된다', async () => {
    stubFetch(() => problem(503, 'EXTERNAL_UNAVAILABLE', { 'retry-after': '7' }));
    const error = (await customFetch('/api/x').catch((e: unknown) => e)) as ApiError;
    expect(error).toBeInstanceOf(ApiError);
    expect(error.status).toBe(503);
    expect(error.problem?.code).toBe('EXTERNAL_UNAVAILABLE');
    expect(error.retryAfterSeconds).toBe(7);
  });

  it('2xx 인데 JSON 이 아니면 SyntaxError 대신 ApiError 를 던진다', async () => {
    stubFetch(() => new Response('<!doctype html><title>무라벨</title>', { status: 200, headers: { 'content-type': 'text/html' } }));
    const error = (await customFetch('/api/x').catch((e: unknown) => e)) as ApiError;
    expect(error).toBeInstanceOf(ApiError);
    expect(error.status).toBe(200);
    expect(error.problem).toBeUndefined();
  });

  it('JSON 으로 표시됐지만 본문이 깨졌으면 ApiError 를 던진다', async () => {
    stubFetch(() => new Response('{"broken"', { status: 200, headers: { 'content-type': 'application/json; charset=utf-8' } }));
    const error = (await customFetch('/api/x').catch((e: unknown) => e)) as ApiError;
    expect(error).toBeInstanceOf(ApiError);
    expect(error.cause).toBeInstanceOf(SyntaxError);
  });

  it('Problem 이 아닌 오류 본문(nginx 의 HTML 502)은 버리고 상태만 남긴다', async () => {
    stubFetch(() => new Response('<html>bad gateway</html>', { status: 502, headers: { 'content-type': 'text/html' } }));
    const error = (await customFetch('/api/x').catch((e: unknown) => e)) as ApiError;
    expect(error.status).toBe(502);
    expect(error.problem).toBeUndefined();
  });

  it('nginx 의 429 Problem(RATE_LIMITED)은 코드를 그대로 담는다', async () => {
    setCookie('tok');
    stubFetch(() => problem(429, 'RATE_LIMITED'));
    const error = (await customFetch('/api/auth/login', { method: 'POST', body: '{}' }).catch((e: unknown) => e)) as ApiError;
    expect(error.status).toBe(429);
    expect(error.problem?.code).toBe('RATE_LIMITED');
  });

  it('네트워크 오류는 status 0 인 ApiError 다', async () => {
    vi.stubGlobal('fetch', vi.fn(() => Promise.reject(new TypeError('Failed to fetch'))));
    const error = (await customFetch('/api/x').catch((e: unknown) => e)) as ApiError;
    expect(error).toBeInstanceOf(ApiError);
    expect(error.status).toBe(0);
  });
});

describe('CSRF', () => {
  it('상태를 바꾸는 요청에 XSRF-TOKEN 쿠키 값을 원문 그대로 X-XSRF-TOKEN 헤더로 보낸다', async () => {
    setCookie('abc%2Fdef');
    const { calls } = stubFetch(() => noContent());
    await customFetch('/api/auth/logout', { method: 'POST' });
    expect(calls).toHaveLength(1);
    expect(calls[0]?.headers.get('X-XSRF-TOKEN')).toBe('abc/def');
    expect(readCsrfCookie()).toBe('abc/def');
  });

  it('운영의 __Host-XSRF-TOKEN 쿠키가 있으면 예전 이름(XSRF-TOKEN)보다 먼저 쓴다', async () => {
    // jsdom 은 http 오리진이라 __Host- 쿠키를 받지 않으므로 document.cookie 읽기만 흉내 낸다.
    const spy = vi
      .spyOn(document, 'cookie', 'get')
      .mockReturnValue('XSRF-TOKEN=legacy; __Host-XSRF-TOKEN=host%2Ftok; other=1');
    try {
      expect(readCsrfCookie()).toBe('host/tok');
      const { calls } = stubFetch(() => noContent());
      await customFetch('/api/auth/logout', { method: 'POST' });
      expect(calls[0]?.headers.get('X-XSRF-TOKEN')).toBe('host/tok');
    } finally {
      spy.mockRestore();
    }
  });

  it('두 이름의 쿠키가 다를 때 CSRF_INVALID 면 다른 이름의 쿠키 값으로 한 번 다시 보낸다(롤백 등으로 한쪽이 남은 경우)', async () => {
    const spy = vi
      .spyOn(document, 'cookie', 'get')
      .mockReturnValue('__Host-XSRF-TOKEN=stale; XSRF-TOKEN=current');
    try {
      const { calls } = stubFetch((url, init) => {
        if (url === '/api/auth/csrf') return noContent();
        return new Headers(init.headers).get('X-XSRF-TOKEN') === 'current'
          ? noContent()
          : problem(403, 'CSRF_INVALID');
      });
      await customFetch('/api/x', { method: 'POST' });
      const sent = calls.filter((c) => c.url === '/api/x').map((c) => c.headers.get('X-XSRF-TOKEN'));
      expect(sent).toEqual(['stale', 'current']);
    } finally {
      spy.mockRestore();
    }
  });

  it('__Host- 쿠키가 비어 있으면 XSRF-TOKEN 을 쓴다(로컬 http)', () => {
    const spy = vi.spyOn(document, 'cookie', 'get').mockReturnValue('__Host-XSRF-TOKEN=; XSRF-TOKEN=local');
    try {
      expect(readCsrfCookie()).toBe('local');
    } finally {
      spy.mockRestore();
    }
  });

  it('다른 출처로 가는 요청에는 CSRF 헤더를 붙이지 않는다', async () => {
    setCookie('tok');
    const { calls } = stubFetch(() => noContent());
    await customFetch('https://other.example/api/x', { method: 'POST' });
    expect(calls[0]?.headers.has('X-XSRF-TOKEN')).toBe(false);
  });

  it('GET 에는 CSRF 헤더를 붙이지 않는다', async () => {
    setCookie('tok');
    const { calls } = stubFetch(() => json({}));
    await customFetch('/api/x');
    expect(calls[0]?.headers.has('X-XSRF-TOKEN')).toBe(false);
  });

  it('쿠키가 없으면 GET /api/auth/csrf 로 먼저 받아 온다', async () => {
    const { calls } = stubFetch((url) => {
      if (url === '/api/auth/csrf') {
        setCookie('fresh');
        return noContent();
      }
      return noContent();
    });
    await customFetch('/api/auth/logout', { method: 'POST' });
    expect(calls.map((c) => `${c.method} ${c.url}`)).toEqual(['GET /api/auth/csrf', 'POST /api/auth/logout']);
    expect(calls[1]?.headers.get('X-XSRF-TOKEN')).toBe('fresh');
  });

  it('동시에 여러 요청이 쿠키 없이 시작해도 CSRF 토큰은 한 번만 받는다', async () => {
    const { calls } = stubFetch((url) => {
      if (url === '/api/auth/csrf') setCookie('fresh');
      return noContent();
    });
    await Promise.all([1, 2, 3].map(() => customFetch('/api/auth/logout', { method: 'POST' })));
    expect(calls.filter((c) => c.url === '/api/auth/csrf')).toHaveLength(1);
  });

  it('403 CSRF_INVALID 면 토큰을 다시 받아 한 번만 다시 보낸다', async () => {
    setCookie('stale');
    let posts = 0;
    const { calls } = stubFetch((url) => {
      if (url === '/api/auth/csrf') {
        setCookie('renewed');
        return noContent();
      }
      posts += 1;
      return posts === 1 ? problem(403, 'CSRF_INVALID') : json({ id: 1 });
    });
    await expect(customFetch('/api/auth/login', { method: 'POST', body: '{}' })).resolves.toEqual({ id: 1 });
    expect(calls.map((c) => `${c.method} ${c.url}`)).toEqual([
      'POST /api/auth/login',
      'GET /api/auth/csrf',
      'POST /api/auth/login',
    ]);
    expect(calls[2]?.headers.get('X-XSRF-TOKEN')).toBe('renewed');
  });

  it('다시 보내도 CSRF_INVALID 면 더 시도하지 않고 오류를 던진다', async () => {
    setCookie('stale');
    const { calls } = stubFetch((url) => (url === '/api/auth/csrf' ? noContent() : problem(403, 'CSRF_INVALID')));
    const error = (await customFetch('/api/auth/login', { method: 'POST', body: '{}' }).catch((e: unknown) => e)) as ApiError;
    expect(error.status).toBe(403);
    expect(error.problem?.code).toBe('CSRF_INVALID');
    expect(calls.filter((c) => c.url === '/api/auth/login')).toHaveLength(2);
  });

  it('CSRF 가 아닌 403(FORBIDDEN, ACCOUNT_PENDING)은 다시 보내지 않는다', async () => {
    setCookie('tok');
    const { calls } = stubFetch(() => problem(403, 'ACCOUNT_PENDING'));
    const error = (await customFetch('/api/auth/login', { method: 'POST', body: '{}' }).catch((e: unknown) => e)) as ApiError;
    expect(error.problem?.code).toBe('ACCOUNT_PENDING');
    expect(calls).toHaveLength(1);
  });
});

describe('silent refresh', () => {
  it('동시 401 N개는 토큰 재발급을 한 번만 하고 각 요청을 한 번씩 다시 보낸다', async () => {
    setCookie('tok');
    let rotated = false;
    const { calls } = stubFetch((url) => {
      if (url === '/api/auth/refresh') {
        rotated = true;
        return noContent();
      }
      return rotated ? json({ url }) : problem(401, 'UNAUTHENTICATED');
    });

    const results = await Promise.all(['/api/a', '/api/b', '/api/c', '/api/d', '/api/e'].map((u) => customFetch(u)));

    expect(results).toEqual(['/api/a', '/api/b', '/api/c', '/api/d', '/api/e'].map((url) => ({ url })));
    expect(refreshCalls(calls)).toBe(1);
    for (const u of ['/api/a', '/api/b', '/api/c', '/api/d', '/api/e']) {
      expect(calls.filter((c) => c.url === u)).toHaveLength(2);
    }
    expect(calls.find((c) => c.url === '/api/auth/refresh')?.headers.get('X-XSRF-TOKEN')).toBe('tok');
  });

  it('재발급이 끝난 뒤 도착한, 재발급 전에 보낸 요청의 401 은 다시 재발급하지 않고 재시도만 한다', async () => {
    setCookie('tok');
    let rotated = false;
    let releaseLate: (() => void) | undefined;
    const late = new Promise<void>((resolve) => {
      releaseLate = resolve;
    });
    const { calls } = stubFetch(async (url) => {
      if (url === '/api/auth/refresh') {
        rotated = true;
        return noContent();
      }
      if (url === '/api/late' && !rotated) {
        await late;
        return problem(401, 'UNAUTHENTICATED');
      }
      return rotated ? json({ url }) : problem(401, 'UNAUTHENTICATED');
    });

    const latePromise = customFetch('/api/late');
    await customFetch('/api/early');
    releaseLate?.();
    await expect(latePromise).resolves.toEqual({ url: '/api/late' });
    expect(refreshCalls(calls)).toBe(1);
  });

  it('재발급이 401(REFRESH_INVALID)이면 비로그인으로 확정하고 원래 401 을 던진다', async () => {
    setCookie('tok');
    const expired = vi.fn();
    onSessionExpired(expired);
    const { calls } = stubFetch((url) =>
      url === '/api/auth/refresh' ? problem(401, 'REFRESH_INVALID') : problem(401, 'UNAUTHENTICATED'),
    );

    const errors = await Promise.all(
      ['/api/me', '/api/x'].map((u) => customFetch(u).then(() => null, (e: unknown) => e as ApiError)),
    );

    expect(errors.map((e) => [e?.status, e?.problem?.code])).toEqual([
      [401, 'UNAUTHENTICATED'],
      [401, 'UNAUTHENTICATED'],
    ]);
    expect(refreshCalls(calls)).toBe(1);
    expect(expired).toHaveBeenCalled();
    // 원 요청은 다시 보내지 않는다.
    expect(calls.filter((c) => c.url === '/api/me')).toHaveLength(1);
  });

  it('다시 보낸 요청도 401 이면 더 재발급하지 않는다(루프 없음)', async () => {
    setCookie('tok');
    const { calls } = stubFetch((url) => (url === '/api/auth/refresh' ? noContent() : problem(401, 'UNAUTHENTICATED')));
    const error = (await customFetch('/api/me').catch((e: unknown) => e)) as ApiError;
    expect(error.status).toBe(401);
    expect(refreshCalls(calls)).toBe(1);
    expect(calls.filter((c) => c.url === '/api/me')).toHaveLength(2);
  });

  it.each(['/api/auth/login', '/api/auth/signup', '/api/auth/refresh', '/api/auth/logout'])(
    '인증 API(%s)의 401 은 재발급하지 않는다',
    async (path) => {
      setCookie('tok');
      const { calls } = stubFetch(() => problem(401, 'INVALID_CREDENTIALS'));
      const error = (await customFetch(path, { method: 'POST', body: '{}' }).catch((e: unknown) => e)) as ApiError;
      expect(error.status).toBe(401);
      expect(calls).toHaveLength(1);
    },
  );

  it('재발급이 429·5xx 면 로그인 상태를 바꾸지 않고 그 오류를 던진다', async () => {
    setCookie('tok');
    const expired = vi.fn();
    onSessionExpired(expired);
    stubFetch((url) => (url === '/api/auth/refresh' ? problem(429, 'RATE_LIMITED') : problem(401, 'UNAUTHENTICATED')));
    const error = (await customFetch('/api/me').catch((e: unknown) => e)) as ApiError;
    expect(error.status).toBe(429);
    expect(error.problem?.code).toBe('RATE_LIMITED');
    expect(expired).not.toHaveBeenCalled();
  });

  it('재발급 요청이 CSRF_INVALID 면 토큰을 다시 받아 한 번 더 재발급한다', async () => {
    setCookie('stale');
    let refreshes = 0;
    stubFetch((url) => {
      if (url === '/api/auth/csrf') return noContent();
      if (url === '/api/auth/refresh') {
        refreshes += 1;
        return refreshes === 1 ? problem(403, 'CSRF_INVALID') : noContent();
      }
      return refreshes >= 2 ? json({ ok: true }) : problem(401, 'UNAUTHENTICATED');
    });
    await expect(customFetch('/api/me')).resolves.toEqual({ ok: true });
    expect(refreshes).toBe(2);
  });

  it('Web Locks 가 있으면 재발급을 탭 사이 락 안에서 하고, 다른 탭이 먼저 재발급했으면 재발급하지 않는다', async () => {
    setCookie('tok');
    const lockNames: string[] = [];
    // http.ts 는 navigator.locks 만 읽는다.
    vi.stubGlobal('navigator', {
      locks: {
        request: (name: string, _options: LockOptions, task: () => Promise<unknown>) => {
          lockNames.push(name);
          // 락을 기다리는 동안 다른 탭이 재발급을 마친 상황.
          localStorage.setItem('auth:lastRefreshAt', String(Date.now() + 1000));
          return task();
        },
      },
    });
    let retried = false;
    const { calls } = stubFetch((url) => {
      if (url === '/api/me' && retried) return json({ ok: true });
      if (url === '/api/me') {
        retried = true;
        return problem(401, 'UNAUTHENTICATED');
      }
      return noContent();
    });

    await expect(customFetch('/api/me')).resolves.toEqual({ ok: true });
    expect(lockNames).toEqual(['movierecord-auth-refresh']);
    expect(refreshCalls(calls)).toBe(0);
  });

  it('재발급 요청에는 시간 제한 signal 을 달고, 시간 초과(TimeoutError)는 비로그인으로 확정하지 않고 실패로 낸다', async () => {
    setCookie('tok');
    const expired = vi.fn();
    onSessionExpired(expired);
    let refreshSignal: AbortSignal | null | undefined;
    vi.stubGlobal(
      'fetch',
      vi.fn((input: RequestInfo | URL, init: RequestInit = {}) => {
        const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
        if (url === '/api/auth/refresh') {
          refreshSignal = init.signal;
          return Promise.reject(new DOMException('signal timed out', 'TimeoutError'));
        }
        return Promise.resolve(problem(401, 'UNAUTHENTICATED'));
      }),
    );
    const error = (await customFetch('/api/me').catch((e: unknown) => e)) as ApiError;
    expect(refreshSignal).toBeInstanceOf(AbortSignal);
    expect(error).toBeInstanceOf(ApiError);
    expect(error.status).toBe(0);
    expect(expired).not.toHaveBeenCalled();
  });

  it('재발급 응답이 기다리는 한도(10초)보다 늦어도 재발급 요청은 끊지 않고, 늦게 온 응답(새 쿠키)으로 재발급을 마친다', async () => {
    // 끊으면 서버는 재발급을 마쳤는데 브라우저는 새 쿠키를 받지 못해, 다음 재발급에서 이미 쓴 토큰을 다시 내게 된다.
    const restore = withoutNativeTimeout();
    vi.useFakeTimers();
    try {
      setCookie('tok');
      let rotated = false;
      let refreshAborted = false;
      const { calls } = stubFetch((url, init) => {
        if (url === '/api/auth/refresh') {
          return new Promise<Response>((resolve, reject) => {
            init.signal?.addEventListener('abort', () => {
              refreshAborted = true;
              reject(init.signal?.reason as Error);
            });
            setTimeout(() => {
              rotated = true;
              resolve(noContent());
            }, 12_000);
          });
        }
        return rotated ? json({ ok: true }) : problem(401, 'UNAUTHENTICATED');
      });

      const first = customFetch('/api/a').catch((e: unknown) => e);
      await vi.advanceTimersByTimeAsync(10_000);
      const error = (await first) as ApiError;
      expect(error).toBeInstanceOf(ApiError);
      expect(error.status).toBe(0);
      expect((error.cause as DOMException).name).toBe('TimeoutError');

      // 재발급이 아직 진행 중일 때 온 401 은 새 재발급을 보내지 않고 진행 중인 재발급에 합류한다.
      const second = customFetch('/api/b');
      await vi.advanceTimersByTimeAsync(2_000);
      await expect(second).resolves.toEqual({ ok: true });
      expect(refreshAborted).toBe(false);
      expect(refreshCalls(calls)).toBe(1);

      await expect(customFetch('/api/c')).resolves.toEqual({ ok: true });
      expect(refreshCalls(calls)).toBe(1);
    } finally {
      restore();
      vi.useRealTimers();
    }
  });

  it('재발급 응답이 끝내 오지 않으면 상한(120초)에서 재발급 요청을 끊고 다음 401 에서 다시 재발급한다', async () => {
    const restore = withoutNativeTimeout();
    vi.useFakeTimers();
    try {
      setCookie('tok');
      let refreshes = 0;
      const { calls } = stubFetch((url, init) => {
        if (url === '/api/auth/refresh') {
          refreshes += 1;
          if (refreshes >= 2) return noContent();
          return new Promise<Response>((_resolve, reject) => {
            init.signal?.addEventListener('abort', () => {
              reject(init.signal?.reason as Error);
            });
          });
        }
        return refreshes >= 2 ? json({ ok: true }) : problem(401, 'UNAUTHENTICATED');
      });

      const first = customFetch('/api/a').catch((e: unknown) => e);
      await vi.advanceTimersByTimeAsync(10_000);
      expect(await first).toBeInstanceOf(ApiError);

      // 상한 전에는 진행 중인 재발급에 합류한다(새 재발급 없음).
      const joined = customFetch('/api/b').catch((e: unknown) => e);
      await vi.advanceTimersByTimeAsync(10_000);
      expect(await joined).toBeInstanceOf(ApiError);
      expect(refreshCalls(calls)).toBe(1);

      await vi.advanceTimersByTimeAsync(100_000);
      await expect(customFetch('/api/c')).resolves.toEqual({ ok: true });
      expect(refreshCalls(calls)).toBe(2);
    } finally {
      restore();
      vi.useRealTimers();
    }
  });

  it('재발급 요청이 취소(AbortError)돼도 실패로 낸다', async () => {
    setCookie('tok');
    vi.stubGlobal(
      'fetch',
      vi.fn((input: RequestInfo | URL) => {
        const url = typeof input === 'string' ? input : input instanceof URL ? input.href : input.url;
        if (url === '/api/auth/refresh') return Promise.reject(new DOMException('aborted', 'AbortError'));
        return Promise.resolve(problem(401, 'UNAUTHENTICATED'));
      }),
    );
    const error = (await customFetch('/api/me').catch((e: unknown) => e)) as ApiError;
    expect(error).toBeInstanceOf(ApiError);
    expect(error.status).toBe(0);
  });

  it('재발급에 성공하면 다른 탭이 볼 수 있게 시각을 남긴다', async () => {
    setCookie('tok');
    let rotated = false;
    stubFetch((url) => {
      if (url === '/api/auth/refresh') {
        rotated = true;
        return noContent();
      }
      return rotated ? json({}) : problem(401, 'UNAUTHENTICATED');
    });
    await customFetch('/api/me');
    expect(Number(localStorage.getItem('auth:lastRefreshAt'))).toBeGreaterThan(0);
  });
});

const logoutCalls = (calls: { url: string }[]) =>
  calls.filter((c) => c.url === '/api/auth/logout' || c.url === '/auth/logout').length;

describe('로그아웃과 토큰 재발급의 순서', () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  it('탭 안에서 재발급이 진행 중이면 로그아웃은 재발급이 끝난 뒤에 보낸다', async () => {
    setCookie('tok');
    let releaseRefresh: (() => void) | undefined;
    const refreshGate = new Promise<void>((resolve) => {
      releaseRefresh = resolve;
    });
    let rotated = false;
    const { calls } = stubFetch(async (url) => {
      if (url === '/api/auth/refresh') {
        await refreshGate;
        rotated = true;
        return noContent();
      }
      if (url === '/api/auth/logout') return noContent();
      return rotated ? json({ ok: true }) : problem(401, 'UNAUTHENTICATED');
    });

    const request = customFetch('/api/a');
    await vi.waitFor(() => {
      expect(refreshCalls(calls)).toBe(1);
    });
    const logout = customFetch('/api/auth/logout', { method: 'POST' });
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(logoutCalls(calls)).toBe(0);

    releaseRefresh?.();
    await expect(request).resolves.toEqual({ ok: true });
    await expect(logout).resolves.toBeUndefined();
    const urls = calls.map((c) => c.url);
    expect(urls.indexOf('/api/auth/logout')).toBeGreaterThan(urls.indexOf('/api/auth/refresh'));
    expect(logoutCalls(calls)).toBe(1);
  });

  it('Web Locks 가 있으면 로그아웃을 재발급과 같은 락 안에서 보낸다(대체 경로도)', async () => {
    setCookie('tok');
    const lockNames: string[] = [];
    vi.stubGlobal('navigator', {
      locks: {
        request: (name: string, _options: LockOptions, task: () => Promise<unknown>) => {
          lockNames.push(name);
          return task();
        },
      },
    });
    const { calls } = stubFetch((url) => (url === '/auth/logout' ? new Response(null, { status: 302 }) : noContent()));

    await customFetch('/api/auth/logout', { method: 'POST' });
    await expect(logoutViaServerFallback()).resolves.toBe(true);

    expect(lockNames).toEqual(['movierecord-auth-refresh', 'movierecord-auth-refresh']);
    expect(logoutCalls(calls)).toBe(2);
  });

  it('락을 시간 안에 얻지 못하면(다른 탭이 쥐고 있음) 기다리지 않고 그대로 로그아웃한다', async () => {
    const restore = withoutNativeTimeout();
    vi.useFakeTimers();
    try {
      setCookie('tok');
      vi.stubGlobal('navigator', {
        locks: {
          // 다른 탭이 락을 쥐고 있어 task 를 실행하지 않는다. signal 이 끊기면 그 이유로 실패한다.
          request: (_name: string, options: LockOptions) =>
            new Promise((_resolve, reject) => {
              options.signal?.addEventListener('abort', () => {
                reject(options.signal?.reason as Error);
              });
            }),
        },
      });
      const { calls } = stubFetch(() => noContent());

      const logout = customFetch('/api/auth/logout', { method: 'POST' });
      await vi.advanceTimersByTimeAsync(4_999);
      expect(logoutCalls(calls)).toBe(0);
      await vi.advanceTimersByTimeAsync(1);
      await expect(logout).resolves.toBeUndefined();
      expect(logoutCalls(calls)).toBe(1);
    } finally {
      restore();
    }
  });

  it('로그아웃을 보낸 뒤에 끝난 재발급(새 쿠키)은 로그아웃을 한 번 더 보내 되살리지 않는다', async () => {
    const restore = withoutNativeTimeout();
    vi.useFakeTimers();
    try {
      setCookie('tok');
      const expired = vi.fn();
      onSessionExpired(expired);
      const { calls } = stubFetch((url) => {
        if (url === '/api/auth/refresh') {
          return new Promise<Response>((resolve) => {
            setTimeout(() => {
              resolve(noContent());
            }, 8_000);
          });
        }
        if (url === '/api/auth/logout') return noContent();
        return problem(401, 'UNAUTHENTICATED');
      });

      const request = customFetch('/api/a').catch((e: unknown) => e);
      await vi.advanceTimersByTimeAsync(0);
      expect(refreshCalls(calls)).toBe(1);

      // 재발급을 기다리는 한도(5초)를 넘겨 로그아웃은 먼저 나간다.
      const logout = customFetch('/api/auth/logout', { method: 'POST' });
      await vi.advanceTimersByTimeAsync(5_000);
      await expect(logout).resolves.toBeUndefined();
      expect(logoutCalls(calls)).toBe(1);

      // 재발급 응답이 그 뒤에 오면 로그아웃을 한 번 더 보내고, 재발급은 비로그인으로 끝낸다.
      await vi.advanceTimersByTimeAsync(3_000);
      expect(logoutCalls(calls)).toBe(2);
      const error = (await request) as ApiError;
      expect(error.status).toBe(401);
      expect(expired).toHaveBeenCalled();
    } finally {
      restore();
    }
  });

  it('되살린 재발급은 재발급 시각을 남기지 않는다(다른 탭이 새 쿠키로 착각하지 않게)', async () => {
    setCookie('tok');
    let releaseRefresh: (() => void) | undefined;
    const refreshGate = new Promise<void>((resolve) => {
      releaseRefresh = resolve;
    });
    const { calls } = stubFetch(async (url) => {
      if (url === '/api/auth/refresh') {
        await refreshGate;
        return noContent();
      }
      if (url === '/api/auth/logout') return noContent();
      return problem(401, 'UNAUTHENTICATED');
    });

    const request = customFetch('/api/a').catch((e: unknown) => e);
    await vi.waitFor(() => {
      expect(refreshCalls(calls)).toBe(1);
    });
    localStorage.setItem('auth:logoutAt', String(Date.now()));
    releaseRefresh?.();

    expect(((await request) as ApiError).status).toBe(401);
    expect(localStorage.getItem('auth:lastRefreshAt')).toBeNull();
  });

  it('미래 시각의 로그아웃 기록(기기 시계가 앞서 있던 때)이 남아 있어도 새 재발급은 로그아웃하지 않는다', async () => {
    setCookie('tok');
    localStorage.setItem('auth:logoutAt', String(Date.now() + 60 * 60 * 1000));
    let rotated = false;
    const { calls } = stubFetch((url) => {
      if (url === '/api/auth/refresh') {
        rotated = true;
        return noContent();
      }
      return rotated ? json({ ok: true }) : problem(401, 'UNAUTHENTICATED');
    });

    await expect(customFetch('/api/a')).resolves.toEqual({ ok: true });
    expect(logoutCalls(calls)).toBe(0);
  });

  it('재발급 상한(120초)보다 오래된 로그아웃 기록은 무시한다', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    setCookie('tok');
    let releaseRefresh: (() => void) | undefined;
    const refreshGate = new Promise<void>((resolve) => {
      releaseRefresh = resolve;
    });
    let rotated = false;
    const { calls } = stubFetch(async (url) => {
      if (url === '/api/auth/refresh') {
        await refreshGate;
        rotated = true;
        return noContent();
      }
      return rotated ? json({ ok: true }) : problem(401, 'UNAUTHENTICATED');
    });

    const request = customFetch('/api/a');
    await vi.waitFor(() => {
      expect(refreshCalls(calls)).toBe(1);
    });
    // 재발급을 시작한 뒤의 기록이지만, 재발급이 끝날 때는 이미 상한보다 오래됐다(시계가 크게 바뀐 경우).
    localStorage.setItem('auth:logoutAt', String(Date.now() + 1));
    vi.setSystemTime(Date.now() + 200_000);
    releaseRefresh?.();

    await expect(request).resolves.toEqual({ ok: true });
    expect(logoutCalls(calls)).toBe(0);
  });

  it('로그인에 성공하면 로그아웃 기록을 지운다', async () => {
    localStorage.setItem('auth:logoutAt', String(Date.now()));
    setCookie('tok');
    stubFetch(() => json({ id: 1 }));

    await customFetch('/api/auth/login', { method: 'POST' });

    expect(localStorage.getItem('auth:logoutAt')).toBeNull();
  });

  it('로그아웃 요청은 상한(30초)에서 끊고 실패로 낸다(대체 경로도)', async () => {
    const restore = withoutNativeTimeout();
    vi.useFakeTimers();
    try {
      setCookie('tok');
      stubFetch(
        (_url, init) =>
          new Promise<Response>((_resolve, reject) => {
            init.signal?.addEventListener('abort', () => {
              reject(init.signal?.reason as Error);
            });
          }),
      );

      const logout = customFetch('/api/auth/logout', { method: 'POST' }).catch((e: unknown) => e);
      await vi.advanceTimersByTimeAsync(30_000);
      const error = (await logout) as ApiError;
      expect(error).toBeInstanceOf(ApiError);
      expect(error.status).toBe(0);

      const fallback = logoutViaServerFallback();
      await vi.advanceTimersByTimeAsync(30_000);
      await expect(fallback).resolves.toBe(false);
    } finally {
      restore();
    }
  });

  it('다른 탭이 로그아웃한 뒤에 끝난 재발급도 로그아웃을 한 번 더 보낸다', async () => {
    setCookie('tok');
    let releaseRefresh: (() => void) | undefined;
    const refreshGate = new Promise<void>((resolve) => {
      releaseRefresh = resolve;
    });
    const { calls } = stubFetch(async (url) => {
      if (url === '/api/auth/refresh') {
        await refreshGate;
        return noContent();
      }
      if (url === '/api/auth/logout') return noContent();
      return problem(401, 'UNAUTHENTICATED');
    });

    const request = customFetch('/api/a').catch((e: unknown) => e);
    await vi.waitFor(() => {
      expect(refreshCalls(calls)).toBe(1);
    });
    localStorage.setItem('auth:logoutAt', String(Date.now()));
    releaseRefresh?.();

    expect(((await request) as ApiError).status).toBe(401);
    expect(logoutCalls(calls)).toBe(1);
  });
});

/** AbortSignal.timeout 이 없는 브라우저(Safari 16 미만 등)를 흉내 낸다. 테스트가 끝나면 되돌린다. */
function withoutNativeTimeout() {
  const original = Object.getOwnPropertyDescriptor(AbortSignal, 'timeout');
  Object.defineProperty(AbortSignal, 'timeout', { value: undefined, configurable: true, writable: true });
  return () => {
    if (original) Object.defineProperty(AbortSignal, 'timeout', original);
  };
}

describe('timeoutSignal', () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  it('AbortSignal.timeout 이 없으면 타이머로 같은 시간 뒤 TimeoutError 로 끊는다', () => {
    const restore = withoutNativeTimeout();
    vi.useFakeTimers();
    try {
      const { signal } = timeoutSignal(1000);
      vi.advanceTimersByTime(999);
      expect(signal.aborted).toBe(false);
      vi.advanceTimersByTime(1);
      expect(signal.aborted).toBe(true);
      expect((signal.reason as DOMException).name).toBe('TimeoutError');
    } finally {
      restore();
    }
  });

  it('clear() 하면 타이머를 정리해 끊지 않는다', () => {
    const restore = withoutNativeTimeout();
    vi.useFakeTimers();
    try {
      const { signal, clear } = timeoutSignal(1000);
      clear();
      vi.advanceTimersByTime(5000);
      expect(signal.aborted).toBe(false);
      expect(vi.getTimerCount()).toBe(0);
    } finally {
      restore();
    }
  });

  it('AbortSignal.timeout 이 없어도 토큰 재발급이 동작한다', async () => {
    const restore = withoutNativeTimeout();
    try {
      setCookie('tok');
      let rotated = false;
      const { calls } = stubFetch((url) => {
        if (url === '/api/auth/refresh') {
          rotated = true;
          return noContent();
        }
        return rotated ? json({ ok: true }) : problem(401, 'UNAUTHENTICATED');
      });
      await expect(customFetch('/api/me')).resolves.toEqual({ ok: true });
      expect(refreshCalls(calls)).toBe(1);
      expect(calls.find((c) => c.url === '/api/auth/refresh')).toBeTruthy();
    } finally {
      restore();
    }
  });

  it('락 안에서 CSRF 쿠키 확보가 시간 제한을 넘기면 재발급 실패로 끝낸다(비로그인 확정 아님)', async () => {
    const restore = withoutNativeTimeout();
    vi.useFakeTimers();
    try {
      const expired = vi.fn();
      onSessionExpired(expired);
      // 락을 잡고 놓는 시각을 남긴다.
      const holds: { acquiredAt: number; releasedAt?: number }[] = [];
      vi.stubGlobal('navigator', {
        locks: {
          request: (_name: string, _options: LockOptions, task: () => Promise<unknown>) => {
            const hold: { acquiredAt: number; releasedAt?: number } = { acquiredAt: Date.now() };
            holds.push(hold);
            return task().finally(() => {
              hold.releasedAt = Date.now();
            });
          },
        },
      });
      // 쿠키가 없어 재발급 전에 GET /api/auth/csrf 를 부르는데, 그 응답이 오지 않는다.
      const { calls } = stubFetch((url) =>
        url === '/api/auth/csrf' ? new Promise<Response>(() => undefined) : problem(401, 'UNAUTHENTICATED'),
      );
      const startedAt = Date.now();
      const result = customFetch('/api/me').catch((e: unknown) => e);
      await vi.advanceTimersByTimeAsync(10_000);
      const error = (await result) as ApiError;

      expect(error).toBeInstanceOf(ApiError);
      expect(error.status).toBe(0);
      expect((error.cause as DOMException).name).toBe('TimeoutError');
      expect(expired).not.toHaveBeenCalled();
      expect(refreshCalls(calls)).toBe(0);
      // 기다리기만 끊었다. 재발급(CSRF 확보 포함)은 상한(120초)까지 락을 쥔다.
      expect(holds).toHaveLength(1);
      expect(holds[0]?.releasedAt).toBeUndefined();

      await vi.advanceTimersByTimeAsync(110_000);
      expect(holds[0]?.releasedAt).toBe(startedAt + 120_000);

      // 상한이 지나면 다음 401 은 새 재발급을 시작한다(락을 다시 잡는다).
      const next = customFetch('/api/me').catch((e: unknown) => e);
      await vi.advanceTimersByTimeAsync(10_000);
      expect(await next).toBeInstanceOf(ApiError);
      expect(holds).toHaveLength(2);
    } finally {
      restore();
    }
  });
});
