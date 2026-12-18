import { fireEvent, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { browserNavigation } from '../../lib/navigation';
import { jsonResponse, mockAuthApi, noContentResponse, problemResponse, userFixture, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { afterLoginTarget, LOGIN_MESSAGES } from './LoginPage';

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
    ['ACCOUNT_SUSPENDED', 403, LOGIN_MESSAGES.suspended],
    ['RATE_LIMITED', 429, LOGIN_MESSAGES.rateLimited],
    ['INTERNAL_ERROR', 500, LOGIN_MESSAGES.failed],
  ])('%s 이면 정해진 문구를 보이고, 처음부터 있던 alert 영역이 읽는다', async (code, status, message) => {
    const assign = stubNavigation();
    loginRoute(() => problemResponse(status, code));
    renderRoute('/auth/login');
    const alert = screen.getByRole('alert');
    expect(alert.textContent).toBe('');

    fillAndSubmit('reel_keeper', 'wrong-pass');

    await waitFor(() => {
      expect(alert.textContent).toBe(message);
    });
    // 보이는 안내는 역할 없이 한 번만 그린다(같은 문장이 두 번 읽히지 않게).
    expect(screen.getAllByRole('alert')).toHaveLength(1);
    expect(screen.getAllByText(message).filter((el) => !el.closest('[role]'))).toHaveLength(1);
    expect(assign).not.toHaveBeenCalled();
  });

  it('Problem 이 아닌 응답(HTML 502)도 일반 실패 문구로 알린다', async () => {
    loginRoute(() => new Response('<html>bad gateway</html>', { status: 502, headers: { 'content-type': 'text/html' } }));
    renderRoute('/auth/login');
    fillAndSubmit('reel_keeper', 'pass1234');
    await waitFor(() => {
      expect(screen.getByRole('alert').textContent).toBe(LOGIN_MESSAGES.failed);
    });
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
    ['?suspended', LOGIN_MESSAGES.suspended],
    // 관리자 처리를 "탈퇴"라 부르던 때의 쿼리. 같은 상태(이용 정지)다.
    ['?withdrawn', LOGIN_MESSAGES.suspended],
    ['?oauthError', LOGIN_MESSAGES.oauthFailed],
    ['?error', LOGIN_MESSAGES.invalidCredentials],
    ['?signup=success', LOGIN_MESSAGES.signupSuccess],
  ])('쿼리 %s 의 안내를 보이고, 빈 채로 먼저 그려진 status 영역에 나중에 넣어 읽힌다', async (query, message) => {
    mockAuthApi();
    renderRoute(`/auth/login${query}`);
    const status = screen.getByRole('status');
    // 처음 그릴 때 이미 내용이 있으면 스크린리더가 읽지 않는다. 빈 채로 그린 뒤 넣어야 한다.
    expect(status.textContent).toBe('');
    expect(screen.getByText(message)).toBeTruthy();
    await waitFor(() => {
      expect(status.textContent).toBe(message);
    });
    // 안내가 있어도 시작 위치는 아이디 입력란이다.
    expect(document.activeElement).toBe(screen.getByLabelText('아이디'));
  });

  it('가입 화면에서 클라이언트 라우팅으로 넘어와도 가입 완료 안내가 라이브 영역에 들어간다', async () => {
    mockAuthApi({ routes: { 'POST /api/auth/signup': () => jsonResponse({ username: 'newuser', status: 'PENDING' }, 201) } });
    renderRoute('/auth/signup');
    fireEvent.change(screen.getByLabelText('아이디'), { target: { value: 'newuser' } });
    fireEvent.change(screen.getByLabelText('비밀번호', { exact: true }), { target: { value: 'pass1234' } });
    fireEvent.change(screen.getByLabelText('비밀번호 확인'), { target: { value: 'pass1234' } });
    fireEvent.click(screen.getByLabelText('만 14세 이상입니다'));
    fireEvent.click(screen.getByRole('button', { name: '회원가입' }));

    await screen.findByRole('heading', { name: '다시 돌아오셨군요' });
    await waitFor(() => {
      expect(screen.getByRole('status').textContent).toBe(LOGIN_MESSAGES.signupSuccess);
    });
  });

  it('더블 클릭해도 로그인 요청은 한 번만 보낸다', async () => {
    const assign = stubNavigation();
    const api = loginRoute(() => jsonResponse(userFixture));
    renderRoute('/auth/login');
    fireEvent.change(screen.getByLabelText('아이디'), { target: { value: 'reel_keeper' } });
    fireEvent.change(screen.getByLabelText('비밀번호'), { target: { value: 'pass1234' } });
    const form = screen.getByRole('button', { name: '로그인' }).closest('form');
    if (!form) throw new Error('form 이 없습니다');
    fireEvent.submit(form);
    fireEvent.submit(form);
    fireEvent.submit(form);

    await waitFor(() => {
      expect(assign).toHaveBeenCalledTimes(1);
    });
    expect(api.keys().filter((key) => key === 'POST /api/auth/login')).toHaveLength(1);
  });

  it('이미 로그인돼 있으면(만료된 액세스 토큰을 재발급으로 살린 경우 포함) 폼 없이 next 로 이동한다', async () => {
    const assign = stubNavigation();
    let rotated = false;
    mockAuthApi({
      routes: {
        'GET /api/me': () => (rotated ? jsonResponse(userFixture) : problemResponse(401, 'UNAUTHENTICATED')),
        'POST /api/auth/refresh': () => {
          rotated = true;
          return noContentResponse();
        },
      },
    });
    renderRoute('/auth/login?next=%2Fmy-page');

    await waitFor(() => {
      expect(assign).toHaveBeenCalledWith('/my-page');
    });
    expect(screen.queryByLabelText('비밀번호')).toBeNull();
    expect(screen.getByRole('heading', { name: '이미 로그인되어 있어요' })).toBeTruthy();
  });

  it.each([
    ['%2Fauth%2Flogin', '/records'],
    ['%2Fauth%2Fsignup%3Fx%3D1', '/records'],
    ['%2Flogin', '/records'],
  ])('next=%s 처럼 로그인 화면 자신이면 /records 로 간다(되풀이 방지)', async (next, expected) => {
    const assign = stubNavigation();
    mockAuthApi({ user: userFixture });
    renderRoute(`/auth/login?next=${next}`);
    await waitFor(() => {
      expect(assign).toHaveBeenCalledWith(expected);
    });
  });

  it.each(['/error', '/error?status=500', '/error/404', '/login', '/login?x=1', '/auth', '/auth/signup'])(
    'afterLoginTarget: next=%s 처럼 오류 화면이나 로그인 화면이면 /records 로 간다',
    (next) => {
      expect(afterLoginTarget(next)).toBe('/records');
    },
  );

  it.each(['/errors', '/error-log', '/records?q=error', '/authors'])(
    'afterLoginTarget: next=%s 처럼 접두사만 같은 다른 경로는 그대로 간다',
    (next) => {
      expect(afterLoginTarget(next)).toBe(next);
    },
  );

  it('알 수 없는 쿼리 값은 화면에 그대로 옮기지 않는다', () => {
    mockAuthApi();
    renderRoute('/auth/login?error=%3Cscript%3E');
    expect(screen.queryByText('<script>')).toBeNull();
    expect(screen.getByText(LOGIN_MESSAGES.invalidCredentials)).toBeTruthy();
  });
});
