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

/** 생성 클라이언트가 모든 요청에 쓰는 fetch 래퍼. 같은 오리진 쿠키만 보내고, 2xx 가 아니면 ApiError 를 던진다. */
export async function customFetch<T>(url: string, options?: RequestInit): Promise<T> {
  let response: Response;
  try {
    response = await fetch(url, { credentials: 'same-origin', ...options });
  } catch (cause) {
    if (cause instanceof DOMException && cause.name === 'AbortError') throw cause;
    throw new ApiError(0, undefined, undefined, { cause });
  }

  if (!response.ok) {
    const problem = await readProblem(response);
    throw new ApiError(response.status, problem, parseRetryAfter(response.headers.get('retry-after')));
  }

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
