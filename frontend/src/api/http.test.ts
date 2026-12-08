import { describe, expect, it, vi } from 'vitest';
import { ApiError, customFetch } from './http';

function stubResponse(response: Response) {
  const fetchMock = vi.fn(() => Promise.resolve(response));
  vi.stubGlobal('fetch', fetchMock);
  return fetchMock;
}

describe('customFetch', () => {
  it('2xx 면 JSON 본문을 돌려주고 같은 오리진 쿠키만 보낸다', async () => {
    const fetchMock = stubResponse(new Response('{"ok":true}', { status: 200, headers: { 'content-type': 'application/json' } }));
    await expect(customFetch('/api/x', { method: 'GET' })).resolves.toEqual({ ok: true });
    expect(fetchMock).toHaveBeenCalledWith('/api/x', { credentials: 'same-origin', method: 'GET' });
  });

  it('problem+json 오류는 Problem 과 Retry-After 를 담은 ApiError 가 된다', async () => {
    stubResponse(
      new Response('{"status":503,"title":"Service Unavailable","code":"EXTERNAL_UNAVAILABLE"}', {
        status: 503,
        headers: { 'content-type': 'application/problem+json', 'retry-after': '7' },
      }),
    );
    const error: unknown = await customFetch('/api/x').catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    const apiError = error as ApiError;
    expect(apiError.status).toBe(503);
    expect(apiError.problem?.code).toBe('EXTERNAL_UNAVAILABLE');
    expect(apiError.retryAfterSeconds).toBe(7);
  });

  it('2xx 인데 JSON 이 아니면 SyntaxError 대신 ApiError 를 던진다', async () => {
    stubResponse(new Response('<!doctype html><title>무라벨</title>', { status: 200, headers: { 'content-type': 'text/html' } }));
    const error: unknown = await customFetch('/api/x').catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).status).toBe(200);
    expect((error as ApiError).problem).toBeUndefined();
  });

  it('JSON 으로 표시됐지만 본문이 깨졌으면 ApiError 를 던진다', async () => {
    stubResponse(new Response('{"broken"', { status: 200, headers: { 'content-type': 'application/json; charset=utf-8' } }));
    const error: unknown = await customFetch('/api/x').catch((e: unknown) => e);
    expect(error).toBeInstanceOf(ApiError);
    expect((error as ApiError).cause).toBeInstanceOf(SyntaxError);
  });

  it('Problem 이 아닌 오류 본문은 버린다', async () => {
    stubResponse(new Response('<html>bad gateway</html>', { status: 502, headers: { 'content-type': 'text/html' } }));
    const error = (await customFetch('/api/x').catch((e: unknown) => e)) as ApiError;
    expect(error.status).toBe(502);
    expect(error.problem).toBeUndefined();
  });
});
