import type { Problem } from './generated/model';

/**
 * 2xx 가 아닌 응답. 서버가 보낸 application/problem+json 본문이 있으면 problem 에 담는다.
 * 네트워크 오류처럼 응답 자체가 없으면 status 는 0 이다.
 */
export class ApiError<P = Problem> extends Error {
  readonly status: number;
  readonly problem: P | undefined;
  readonly retryAfterSeconds: number | undefined;

  constructor(status: number, problem: P | undefined, retryAfterSeconds?: number, options?: ErrorOptions) {
    super(`API 요청 실패 (HTTP ${status})`, options);
    this.name = 'ApiError';
    this.status = status;
    this.problem = problem;
    this.retryAfterSeconds = retryAfterSeconds;
  }
}

/** orval 이 생성한 훅의 error 타입. 스펙에 선언된 오류 본문(Problem)을 그대로 받는다. */
export type ErrorType<E> = ApiError<E>;

export function isApiError(error: unknown): error is ApiError {
  return error instanceof ApiError;
}

/** 오류의 기계 판독용 코드. Problem 본문이 없으면(HTML 502, 네트워크 오류 등) undefined. */
export function problemCode(error: unknown): string | undefined {
  return isApiError(error) ? error.problem?.code : undefined;
}

// ── CSRF ────────────────────────────────────────────────────────────────
// 서버는 csrf.spa() 다. CSRF 쿠키(HttpOnly 아님) 값을 그대로 X-XSRF-TOKEN 헤더에 넣는다(평문 비교).
// 쿠키 이름은 두 단계로 바꾼다(docs/auth.md 3장). 지금 서버는 XSRF-TOKEN 이고, 다음 릴리스부터 운영은 __Host-XSRF-TOKEN 이다.
// 그래서 __Host-XSRF-TOKEN 을 먼저, 없으면 XSRF-TOKEN 을 읽는다.

export const CSRF_COOKIE_SECURE = '__Host-XSRF-TOKEN';
export const CSRF_COOKIE = 'XSRF-TOKEN';
export const CSRF_HEADER = 'X-XSRF-TOKEN';
const CSRF_URL = '/api/auth/csrf';
const REFRESH_URL = '/api/auth/refresh';
const UNSAFE_METHODS = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);

/**
 * 401 을 받아도 토큰 회전을 시도하지 않는 경로. 회전 자체, 로그인 전에 부르는 요청, 로그아웃이다(무한 루프 방지).
 */
const NO_REFRESH_PATHS = new Set([CSRF_URL, REFRESH_URL, '/api/auth/login', '/api/auth/signup', '/api/auth/logout']);

function readCookie(cookieName: string): string | null {
  for (const part of document.cookie.split(';')) {
    const [name, ...rest] = part.trim().split('=');
    if (name === cookieName) {
      const value = rest.join('=');
      try {
        return value === '' ? null : decodeURIComponent(value);
      } catch {
        return null;
      }
    }
  }
  return null;
}

export function readCsrfCookie(): string | null {
  return readCookie(CSRF_COOKIE_SECURE) ?? readCookie(CSRF_COOKIE);
}

let csrfInflight: Promise<void> | null = null;

/** 쿠키를 확보한다. 서버는 쿠키가 없을 때만 새로 설정하고, 있으면 그대로 둔다. 동시에 부르면 한 번만 요청한다. */
function fetchCsrfCookie(): Promise<void> {
  csrfInflight ??= rawFetch(CSRF_URL, { method: 'GET' })
    .then(() => undefined)
    .finally(() => {
      csrfInflight = null;
    });
  return csrfInflight;
}

/**
 * signal 이 끊기면 기다리기를 그만두고 그 이유로 실패한다. 공유 중인 요청(CSRF 쿠키 확보)은 취소하지 않는다
 * (다른 호출이 같은 Promise 를 기다리고 있을 수 있다).
 */
function untilAborted<T>(promise: Promise<T>, signal: AbortSignal | null | undefined): Promise<T> {
  if (!signal) return promise;
  if (signal.aborted) return Promise.reject(abortReason(signal));
  return new Promise<T>((resolve, reject) => {
    const onAbort = () => {
      reject(abortReason(signal));
    };
    signal.addEventListener('abort', onAbort, { once: true });
    promise.then(
      (value) => {
        signal.removeEventListener('abort', onAbort);
        resolve(value);
      },
      (error: unknown) => {
        signal.removeEventListener('abort', onAbort);
        reject(error instanceof Error ? error : new Error(String(error)));
      },
    );
  });
}

function abortReason(signal: AbortSignal): Error {
  const reason: unknown = signal.reason;
  // DOMException 이 Error 를 상속하지 않는 환경(jsdom 등)도 있어 둘 다 본다. TimeoutError 를 그대로 살린다.
  if (reason instanceof Error || reason instanceof DOMException) return reason;
  return new DOMException('aborted', 'AbortError');
}

async function csrfTokenForRequest(signal?: AbortSignal | null): Promise<string | null> {
  const existing = readCsrfCookie();
  if (existing !== null) return existing;
  await untilAborted(fetchCsrfCookie(), signal);
  return readCsrfCookie();
}

/** 시간 제한 signal. clear() 로 남은 타이머를 정리한다. */
export interface TimeoutSignal {
  signal: AbortSignal;
  clear: () => void;
}

/**
 * 일정 시간 뒤 TimeoutError 로 끊기는 signal. AbortSignal.timeout 이 없는 브라우저(Safari 16 미만 등)에서는
 * AbortController 와 타이머로 같은 동작을 만든다.
 */
export function timeoutSignal(ms: number): TimeoutSignal {
  const native = (AbortSignal as Partial<typeof AbortSignal>).timeout;
  if (typeof native === 'function') {
    return { signal: native.call(AbortSignal, ms), clear: () => undefined };
  }
  const controller = new AbortController();
  const timer = setTimeout(() => {
    controller.abort(new DOMException('signal timed out', 'TimeoutError'));
  }, ms);
  return {
    signal: controller.signal,
    clear: () => {
      clearTimeout(timer);
    },
  };
}

// ── silent refresh (single-flight) ─────────────────────────────────────
// 같은 리프레시 토큰을 두 번 내면 서버는 탈취로 보고 그 로그인의 토큰을 모두 폐기한다(docs/auth.md).
// 그래서 401 이 동시에 여러 개 와도 회전은 탭 안에서 한 번(Promise 공유), 탭 사이에서도 한 번(Web Locks)만 한다.

const REFRESH_LOCK = 'movierecord-auth-refresh';
const LAST_REFRESH_KEY = 'auth:lastRefreshAt';
/**
 * 회전을 기다리는 한도. 넘으면 기다리던 요청은 실패(로그인 상태 유지)로 끝내지만 회전 요청 자체는 끊지 않는다.
 * 서버가 회전을 마친 뒤 끊으면 브라우저가 새 쿠키를 받지 못해, 다음 회전에서 이미 쓴 토큰을 다시 내게 된다.
 */
const REFRESH_WAIT_MS = 10_000;
/**
 * 회전 요청 자체를 끊는 상한. 응답이 끝내 오지 않을 때 락을 계속 쥐지 않게 한다. 운영에서는 nginx 의 upstream 응답 대기
 * (기본 60초)가 먼저 끝나므로, 늦게라도 올 수 있는 응답을 끊지 않을 만큼 길게 잡는다.
 */
const REFRESH_ABORT_MS = 120_000;
/** 다른 탭이 락을 놓지 않을 때(그 탭이 멈춤 등) 기다리는 한도. 넘으면 이번 회전은 실패로 본다. */
const REFRESH_LOCK_WAIT_MS = 15_000;

type RefreshOutcome =
  /** 회전에 성공했거나, 이 요청을 보낸 뒤 다른 요청·탭이 이미 회전했다. 원 요청을 한 번 다시 보낸다. */
  | { kind: 'refreshed' }
  /** 리프레시 토큰이 없거나 만료·폐기됐다. 비로그인 상태로 확정한다. */
  | { kind: 'expired' }
  /** 회전 요청 자체가 실패했다(429, 5xx, 네트워크). 로그인 상태는 알 수 없으므로 그 오류를 그대로 낸다. */
  | { kind: 'failed'; error: ApiError };

let refreshInflight: Promise<RefreshOutcome> | null = null;
/** 이 탭에서 회전에 성공한 횟수. 요청을 보낼 때 값과 비교해 "보낸 뒤 이미 회전했는지"를 시계 없이 판단한다. */
let refreshGeneration = 0;

/** 요청을 보낸 시점. 탭 안은 회전 횟수로, 탭 사이는 localStorage 의 회전 시각으로 비교한다. */
interface SentMark {
  generation: number;
  at: number;
}

function markSent(): SentMark {
  return { generation: refreshGeneration, at: Date.now() };
}

function sharedLastRefreshAt(): number {
  try {
    return Number(localStorage.getItem(LAST_REFRESH_KEY) ?? 0) || 0;
  } catch {
    // 저장소를 쓸 수 없는 환경(일부 사생활 보호 모드). 탭 안의 기록만 쓴다.
    return 0;
  }
}

function refreshedSince(sent: SentMark): boolean {
  return refreshGeneration > sent.generation || sharedLastRefreshAt() > sent.at;
}

function recordRefresh(): void {
  refreshGeneration += 1;
  try {
    localStorage.setItem(LAST_REFRESH_KEY, String(Date.now()));
  } catch {
    // 위와 같다.
  }
}

/**
 * 탭 사이 직렬화. Web Locks 를 지원하지 않는 브라우저에서는 탭 안의 single-flight 만 한다(탭 사이 동시 회전은 막지 못한다.
 * 다른 수단으로 보완하지 않았다. docs/auth.md 4장).
 */
async function withRefreshLock(task: () => Promise<RefreshOutcome>): Promise<RefreshOutcome> {
  const locks: LockManager | undefined = (navigator as Partial<Navigator>).locks;
  if (!locks) return task();
  const wait = timeoutSignal(REFRESH_LOCK_WAIT_MS);
  try {
    return await locks.request(REFRESH_LOCK, { signal: wait.signal }, task);
  } catch (error) {
    // 락을 기다리다 시간이 지났다(AbortError·TimeoutError). 로그인 상태는 알 수 없으므로 실패로 본다.
    return { kind: 'failed', error: toApiError(error) };
  } finally {
    wait.clear();
  }
}

async function rotateTokens(): Promise<RefreshOutcome> {
  let response: Response;
  // 회전 한 번(필요하면 CSRF 쿠키 확보와 재시도 포함)에 상한을 건다. 기다리는 쪽의 한도(REFRESH_WAIT_MS)와 따로다.
  const limit = timeoutSignal(REFRESH_ABORT_MS);
  try {
    response = await sendWithCsrfRetry(REFRESH_URL, { method: 'POST', signal: limit.signal });
  } catch (error) {
    // 상한(TimeoutError)·취소(AbortError)·네트워크 오류 모두 "회전 실패"다. 비로그인으로 확정하지 않는다.
    return { kind: 'failed', error: toApiError(error) };
  } finally {
    limit.clear();
  }
  if (response.ok) {
    recordRefresh();
    return { kind: 'refreshed' };
  }
  if (response.status === 401) return { kind: 'expired' };
  return { kind: 'failed', error: await errorFromResponse(response) };
}

/**
 * 401 을 받은 요청을 보낸 뒤에 이미 회전했다면 회전 없이 다시 보내기만 한다(새 쿠키는 브라우저에 이미 있다).
 * 아니면 진행 중인 회전에 합류하거나 새로 시작한다. 기다리기는 REFRESH_WAIT_MS 까지만 하고, 회전은 그 뒤에도 끝까지 진행한다
 * (응답이 늦어도 새 쿠키를 받고, 그동안 온 401 은 같은 회전에 합류한다).
 */
function recoverSession(sent: SentMark): Promise<RefreshOutcome> {
  if (refreshedSince(sent)) return Promise.resolve({ kind: 'refreshed' });
  refreshInflight ??= withRefreshLock(async () => {
    // 락을 기다리는 동안 다른 탭이 회전했을 수 있다.
    if (refreshedSince(sent)) return { kind: 'refreshed' } as const;
    return rotateTokens();
  }).finally(() => {
    refreshInflight = null;
  });
  return waitForRefresh(refreshInflight);
}

async function waitForRefresh(rotation: Promise<RefreshOutcome>): Promise<RefreshOutcome> {
  const wait = timeoutSignal(REFRESH_WAIT_MS);
  try {
    return await untilAborted(rotation, wait.signal);
  } catch (error) {
    // 기다리는 한도를 넘겼다. 로그인 상태는 알 수 없으므로 실패로 본다(회전은 계속된다).
    return { kind: 'failed', error: toApiError(error) };
  } finally {
    wait.clear();
  }
}

// ── 세션 만료 알림 ───────────────────────────────────────────────────────

type SessionExpiredListener = () => void;
const sessionExpiredListeners = new Set<SessionExpiredListener>();

/** 토큰 회전이 401 로 실패해 비로그인 상태가 확정되면 부른다. 등록 해제 함수를 돌려준다. */
export function onSessionExpired(listener: SessionExpiredListener): () => void {
  sessionExpiredListeners.add(listener);
  return () => {
    sessionExpiredListeners.delete(listener);
  };
}

function notifySessionExpired(): void {
  for (const listener of sessionExpiredListeners) listener();
}

/** 테스트 사이에 모듈 상태(진행 중인 요청, 마지막 회전 시각, 리스너)를 지운다. */
export function resetHttpStateForTests(): void {
  csrfInflight = null;
  refreshInflight = null;
  refreshGeneration = 0;
  sessionExpiredListeners.clear();
}

// ── 응답 해석 ───────────────────────────────────────────────────────────

function parseRetryAfter(value: string | null): number | undefined {
  if (value === null) return undefined;
  const seconds = Number(value);
  return Number.isInteger(seconds) && seconds >= 0 ? seconds : undefined;
}

function isProblem(value: unknown): value is Problem {
  if (typeof value !== 'object' || value === null) return false;
  const candidate = value as Record<string, unknown>;
  return typeof candidate.status === 'number' && typeof candidate.code === 'string';
}

function isJsonContentType(contentType: string | null): boolean {
  // application/json, application/problem+json 등
  return contentType !== null && /^application\/([\w.+-]+\+)?json\b/i.test(contentType.trim());
}

async function readProblem(response: Response): Promise<Problem | undefined> {
  if (!isJsonContentType(response.headers.get('content-type'))) return undefined;
  try {
    const body: unknown = await response.json();
    return isProblem(body) ? body : undefined;
  } catch {
    return undefined;
  }
}

async function errorFromResponse(response: Response): Promise<ApiError> {
  const problem = await readProblem(response);
  return new ApiError(response.status, problem, parseRetryAfter(response.headers.get('retry-after')));
}

function toApiError(error: unknown): ApiError {
  return isApiError(error) ? error : new ApiError<Problem>(0, undefined, undefined, { cause: error });
}

// ── 전송 ────────────────────────────────────────────────────────────────

function methodOf(options?: RequestInit): string {
  return (options?.method ?? 'GET').toUpperCase();
}

function isSameOrigin(url: string): boolean {
  try {
    return new URL(url, window.location.origin).origin === window.location.origin;
  } catch {
    return false;
  }
}

function pathOf(url: string): string {
  try {
    return new URL(url, window.location.origin).pathname;
  } catch {
    return url.split('?')[0] ?? url;
  }
}

/** fetch 한 번. 같은 오리진 쿠키만 보낸다. 네트워크 오류는 status 0 인 ApiError 로 바꾸고, 취소(AbortError)는 그대로 던진다. */
async function rawFetch(url: string, options?: RequestInit): Promise<Response> {
  try {
    return await fetch(url, { credentials: 'same-origin', ...options });
  } catch (cause) {
    if (cause instanceof DOMException && cause.name === 'AbortError') throw cause;
    throw new ApiError(0, undefined, undefined, { cause });
  }
}

/** 같은 출처로 가는 상태 변경 요청에만 CSRF 헤더를 붙인다(토큰을 다른 출처로 흘리지 않는다). 쿠키가 없으면 먼저 받아 온다. */
async function send(url: string, options?: RequestInit): Promise<Response> {
  if (!UNSAFE_METHODS.has(methodOf(options)) || !isSameOrigin(url)) return rawFetch(url, options);
  const headers = new Headers(options?.headers);
  const token = await csrfTokenForRequest(options?.signal);
  if (token !== null) headers.set(CSRF_HEADER, token);
  return rawFetch(url, { ...options, headers });
}

/** 403 CSRF_INVALID 면 토큰을 다시 확보해 한 번만 다시 보낸다. 두 번째 응답은 그대로 돌려준다. */
async function sendWithCsrfRetry(url: string, options?: RequestInit): Promise<Response> {
  const response = await send(url, options);
  if (response.status !== 403 || !UNSAFE_METHODS.has(methodOf(options))) return response;
  const problem = await readProblem(response.clone());
  if (problem?.code !== 'CSRF_INVALID') return response;
  await untilAborted(fetchCsrfCookie(), options?.signal);
  return send(url, options);
}

/**
 * 서버 렌더링 화면의 로그아웃 대체 경로(POST /auth/logout). API 로그아웃이 거듭 실패할 때만 쓴다.
 * 폼 제출이 아니라 fetch 로 보내 CSRF 를 헤더(쿠키 원문)로 낸다. 폼의 _csrf 파라미터는 XOR 마스킹 값만 받으므로
 * SPA 가 가진 쿠키 원문으로는 폼 제출을 할 수 없다. 서버는 인증 쿠키를 지우고 홈으로 302 를 준다(따라가지 않는다).
 * 리프레시 쿠키는 Path=/api/auth 라 이 경로로 가지 않는다. 서버는 액세스 토큰 쿠키(Path=/)에 담긴 로그인 id 로
 * 그 로그인의 리프레시 토큰을 폐기한다(docs/auth.md 3장).
 */
export async function logoutViaServerFallback(): Promise<boolean> {
  try {
    const response = await sendWithCsrfRetry('/auth/logout', { method: 'POST', redirect: 'manual' });
    return response.type === 'opaqueredirect' || response.ok || (response.status >= 300 && response.status < 400);
  } catch {
    return false;
  }
}

/**
 * 생성 클라이언트가 모든 요청에 쓰는 fetch 래퍼. 2xx 가 아니면 ApiError 를 던진다.
 *
 * - 상태를 바꾸는 요청: XSRF-TOKEN 쿠키 값을 X-XSRF-TOKEN 헤더로 보낸다. 403 CSRF_INVALID 면 한 번 다시 시도한다.
 * - 401: 토큰 회전(single-flight)을 한 번 시도하고, 성공하면 원 요청을 한 번만 다시 보낸다. 회전이 401 이면 비로그인으로
 *   확정하고(onSessionExpired) 원래 401 을 던진다. 인증 API 자체(NO_REFRESH_PATHS)는 회전하지 않는다.
 */
export async function customFetch<T>(url: string, options?: RequestInit): Promise<T> {
  const sent = markSent();
  let response = await sendWithCsrfRetry(url, options);

  if (response.status === 401 && !NO_REFRESH_PATHS.has(pathOf(url))) {
    const outcome = await recoverSession(sent);
    if (outcome.kind === 'refreshed') {
      response = await sendWithCsrfRetry(url, options);
    } else if (outcome.kind === 'expired') {
      notifySessionExpired();
    } else {
      throw outcome.error;
    }
  }

  if (!response.ok) throw await errorFromResponse(response);

  if (response.status === 204 || response.status === 205) return undefined as T;

  // 잘못 라우팅된 SPA fallback 이 index.html 을 200 으로 돌려주는 경우 등. SyntaxError 를 그대로 흘리지 않는다.
  if (!isJsonContentType(response.headers.get('content-type'))) {
    throw new ApiError(response.status, undefined);
  }
  try {
    return (await response.json()) as T;
  } catch (cause) {
    throw new ApiError(response.status, undefined, undefined, { cause });
  }
}
