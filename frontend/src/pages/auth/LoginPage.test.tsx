import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { browserNavigation } from '../../lib/navigation';
import { jsonResponse, mockAuthApi, problemResponse, userFixture, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { LOGIN_MESSAGES } from './LoginPage';

function stubNavigation() {
  return vi.spyOn(browserNavigation, 'assign').mockImplementation(() => undefined);
}

function fillAndSubmit(username: string, password: string) {
  fireEvent.change(screen.getByLabelText('아이디'), { target: { value: username } });
  fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: password } });
  fireEvent.click(screen.getByRole('button', { name: '로그인' }));
}

function loginRoute(route: Route) {
  return mockAuthApi({ routes: { 'POST /api/auth/login': route } });
}

describe('LoginPage', () => {
  it('로그인 폼을 그리고 아이디 입력란에서 시작한다', async () => {
    mockAuthApi();
    renderRoute('/auth/login');
    expect(screen.getByRole('heading', { level: 1, name: '다시 돌아오셨군요' })).toBeTruthy();
    expect(screen.getByLabelText('아이디').getAttribute('autocomplete')).toBe('username');
    expect(screen.getByLabelText('비밀번호').getAttribute('type')).toBe('password');
    await waitFor(() => {
      expect(document.activeElement).toBe(screen.getByLabelText('아이디'));
    });
    expect(screen.getByRole('link', { name: '회원가입' }).getAttribute('href')).toBe('/auth/signup');
  });

  it('소셜 로그인은 서버 시작 경로로 가는 일반 링크다(Google, Naver)', () => {
    mockAuthApi();
    renderRoute('/auth/login');
    expect(screen.getByRole('link', { name: 'Google로 계속하기' }).getAttribute('href')).toBe('/oauth2/authorization/google');
    expect(screen.getByRole('link', { name: 'Naver로 계속하기' }).getAttribute('href')).toBe('/oauth2/authorization/naver');
  });

  it('성공하면 CSRF 헤더와 함께 보내고 /records 로 전체 페이지 이동한다', async () => {
    const assign = stubNavigation();
    const api = loginRoute(() => jsonResponse(userFixture));
    renderRoute('/auth/login');

    fillAndSubmit('reel_keeper', 'pass1234');

    await waitFor(() => {
      expect(assign).toHaveBeenCalledWith('/records');
    });
    const call = api.calls.find((c) => c.key === 'POST /api/auth/login');
    expect(JSON.parse(call?.init.body as string)).toEqual({ username: 'reel_keeper', password: 'pass1234' });
    expect(new Headers(call?.init.headers).get('X-XSRF-TOKEN')).toBe('test-csrf');
  });

  it('같은 출처 경로인 next 가 있으면 그곳으로 간다', async () => {
    const assign = stubNavigation();
    loginRoute(() => jsonResponse(userFixture));
    renderRoute('/auth/login?next=%2Frecords%2Fnew%3FtmdbId%3D27205');

    fillAndSubmit('reel_keeper', 'pass1234');

    await waitFor(() => {
      expect(assign).toHaveBeenCalledWith('/records/new?tmdbId=27205');
    });
  });

  it.each(['https://evil.example/', '//evil.example/x', '/\\evil.example', 'javascript:alert(1)'])(
    'next=%s 처럼 다른 출처로 갈 수 있는 값은 무시하고 /records 로 간다',
    async (next) => {
      const assign = stubNavigation();
      loginRoute(() => jsonResponse(userFixture));
      renderRoute(`/auth/login?next=${encodeURIComponent(next)}`);

      fillAndSubmit('reel_keeper', 'pass1234');

      await waitFor(() => {
        expect(assign).toHaveBeenCalledWith('/records');
      });
    },
  );

  it.each([
    ['INVALID_CREDENTIALS', 401, LOGIN_MESSAGES.invalidCredentials],
    ['ACCOUNT_PENDING', 403, LOGIN_MESSAGES.pending],
    ['ACCOUNT_WITHDRAWN', 403, LOGIN_MESSAGES.withdrawn],
    ['RATE_LIMITED', 429, LOGIN_MESSAGES.rateLimited],
    ['INTERNAL_ERROR', 500, LOGIN_MESSAGES.failed],
  ])('%s 이면 정해진 문구를 알리고 그 안내로 포커스를 옮긴다', async (code, status, message) => {
    const assign = stubNavigation();
    loginRoute(() => problemResponse(status, code));
    renderRoute('/auth/login');

    fillAndSubmit('reel_keeper', 'wrong-pass');

    const alert = await screen.findByRole('alert');
    expect(within(alert).getByText(message)).toBeTruthy();
    await waitFor(() => {
      expect(document.activeElement).toBe(alert.querySelector('p'));
    });
    expect(assign).not.toHaveBeenCalled();
  });

  it('Problem 이 아닌 응답(HTML 502)도 일반 실패 문구로 알린다', async () => {
    loginRoute(() => new Response('<html>bad gateway</html>', { status: 502, headers: { 'content-type': 'text/html' } }));
    renderRoute('/auth/login');
    fillAndSubmit('reel_keeper', 'pass1234');
    expect(within(await screen.findByRole('alert')).getByText(LOGIN_MESSAGES.failed)).toBeTruthy();
  });

  it('빈 값이면 보내지 않고 필드 오류를 보여 주며 첫 오류 필드로 포커스한다', async () => {
    const api = mockAuthApi();
    renderRoute('/auth/login');

    fireEvent.click(screen.getByRole('button', { name: '로그인' }));

    const username = screen.getByLabelText('아이디');
    expect(await screen.findByText(LOGIN_MESSAGES.usernameRequired)).toBeTruthy();
    expect(screen.getByText(LOGIN_MESSAGES.passwordRequired)).toBeTruthy();
    expect(username.getAttribute('aria-invalid')).toBe('true');
    expect(document.getElementById(username.getAttribute('aria-describedby') ?? '')?.textContent).toBe(
      LOGIN_MESSAGES.usernameRequired,
    );
    await waitFor(() => {
      expect(document.activeElement).toBe(username);
    });
    expect(api.keys()).not.toContain('POST /api/auth/login');
  });

  it('서버의 400 필드 오류는 해당 필드에 보여 준다', async () => {
    loginRoute(() =>
      problemResponse(400, 'VALIDATION_FAILED', {
        errors: [{ field: 'password', code: 'NotBlank', message: '비밀번호를 입력해주세요.' }],
      }),
    );
    renderRoute('/auth/login');
    fillAndSubmit('reel_keeper', 'x');
    const password = screen.getByLabelText('비밀번호');
    await waitFor(() => {
      expect(password.getAttribute('aria-invalid')).toBe('true');
    });
    expect(document.activeElement).toBe(password);
  });

  it.each([
    ['?disabled', LOGIN_MESSAGES.pending],
    ['?withdrawn', LOGIN_MESSAGES.withdrawn],
    ['?error', LOGIN_MESSAGES.invalidCredentials],
  ])('OAuth2 실패 리다이렉트 쿼리 %s 의 안내를 보여 주고 그 안내에서 시작한다', async (query, message) => {
    mockAuthApi();
    renderRoute(`/auth/login${query}`);
    const notice = screen.getByText(message).closest('p');
    await waitFor(() => {
      expect(document.activeElement).toBe(notice);
    });
  });

  it.each([
    ['?signup=success', LOGIN_MESSAGES.signupSuccess],
    ['?logout', LOGIN_MESSAGES.loggedOut],
  ])('쿼리 %s 의 안내를 보여 준다', (query, message) => {
    mockAuthApi();
    renderRoute(`/auth/login${query}`);
    expect(screen.getByText(message)).toBeTruthy();
  });

  it('알 수 없는 쿼리 값은 화면에 그대로 옮기지 않는다', () => {
    mockAuthApi();
    renderRoute('/auth/login?error=%3Cscript%3E');
    expect(screen.queryByText('<script>')).toBeNull();
    expect(screen.getByText(LOGIN_MESSAGES.invalidCredentials)).toBeTruthy();
  });
});
