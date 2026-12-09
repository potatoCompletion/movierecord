import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { SignupRequest } from '../../api/generated/model';
import { jsonResponse, mockAuthApi, problemResponse, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { SIGNUP_FORM_MESSAGES } from './SignupPage';
import { SIGNUP_MESSAGES } from './signupRules';

const LABELS: Record<keyof SignupRequest, string> = {
  name: '이름',
  username: '아이디',
  password: '비밀번호',
  passwordConfirm: '비밀번호 확인',
};

const VALID: SignupRequest = { name: '홍길동', username: 'newuser', password: 'pass1234', passwordConfirm: 'pass1234' };

function input(field: keyof SignupRequest): HTMLInputElement {
  const element = screen.getByLabelText(LABELS[field], { exact: true });
  if (!(element instanceof HTMLInputElement)) throw new Error(`${field} 입력란이 없습니다`);
  return element;
}

function fill(values: SignupRequest) {
  for (const field of Object.keys(values) as (keyof SignupRequest)[]) {
    fireEvent.change(input(field), { target: { value: values[field] } });
  }
}

function submit() {
  fireEvent.click(screen.getByRole('button', { name: '회원가입' }));
}

function signupRoute(route: Route) {
  return mockAuthApi({ routes: { 'POST /api/auth/signup': route } });
}

function errorTextOf(field: keyof SignupRequest): string | null | undefined {
  const describedBy = input(field).getAttribute('aria-describedby');
  return describedBy ? document.getElementById(describedBy)?.textContent : null;
}

describe('SignupPage', () => {
  it('성공(201 PENDING)하면 로그인 화면으로 가서 가입 완료를 안내한다', async () => {
    const api = signupRoute(() => jsonResponse({ username: 'newuser', status: 'PENDING' }, 201));
    renderRoute('/auth/signup');

    fill(VALID);
    submit();

    expect(await screen.findByText('회원가입 신청이 완료되었습니다. 관리자 승인 후 로그인하실 수 있습니다.')).toBeTruthy();
    const call = api.calls.find((c) => c.key === 'POST /api/auth/signup');
    expect(JSON.parse(call?.init.body as string)).toEqual(VALID);
    expect(new Headers(call?.init.headers).get('X-XSRF-TOKEN')).toBe('test-csrf');
  });

  it('클라이언트 검사에 걸리면 보내지 않고 첫 오류 필드로 포커스한다', async () => {
    const api = mockAuthApi();
    renderRoute('/auth/signup');

    fill({ ...VALID, username: 'ab', password: 'short', passwordConfirm: 'short' });
    submit();

    await waitFor(() => {
      expect(document.activeElement).toBe(input('username'));
    });
    expect(errorTextOf('username')).toBe(SIGNUP_MESSAGES.usernameSize);
    expect(errorTextOf('password')).toBe(SIGNUP_MESSAGES.passwordSize);
    expect(input('username').getAttribute('aria-invalid')).toBe('true');
    expect(api.keys()).not.toContain('POST /api/auth/signup');
  });

  it('비밀번호 확인이 다르면 그 필드에 알린다', async () => {
    mockAuthApi();
    renderRoute('/auth/signup');
    fill({ ...VALID, passwordConfirm: 'pass12345' });
    submit();
    await waitFor(() => {
      expect(errorTextOf('passwordConfirm')).toBe(SIGNUP_MESSAGES.passwordMismatch);
    });
  });

  it('고치기 시작하면 그 필드의 오류를 지운다', async () => {
    mockAuthApi();
    renderRoute('/auth/signup');
    fill({ ...VALID, username: 'ab' });
    submit();
    await waitFor(() => {
      expect(errorTextOf('username')).toBe(SIGNUP_MESSAGES.usernameSize);
    });
    fireEvent.change(input('username'), { target: { value: 'abc' } });
    expect(input('username').getAttribute('aria-invalid')).toBeNull();
  });

  it('서버 400 의 errors[] 를 필드마다 그대로 보여 준다(서버가 최종 판단)', async () => {
    signupRoute(() =>
      problemResponse(400, 'VALIDATION_FAILED', {
        errors: [
          { field: 'password', code: 'Size', message: '비밀번호는 8~72자 사이여야 합니다.' },
          { field: 'password', code: 'Utf8MaxBytes', message: '서버가 정한 다른 문구' },
          { field: 'name', code: 'NotBlank', message: '이름을 입력해주세요.' },
        ],
      }),
    );
    renderRoute('/auth/signup');
    fill(VALID);
    submit();

    await waitFor(() => {
      expect(document.activeElement).toBe(input('name'));
    });
    expect(errorTextOf('name')).toBe('이름을 입력해주세요.');
    const passwordErrors = document.getElementById(input('password').getAttribute('aria-describedby') ?? '');
    expect(within(passwordErrors ?? document.body).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
      '비밀번호는 8~72자 사이여야 합니다.',
      '서버가 정한 다른 문구',
    ]);
  });

  it('409 USERNAME_TAKEN 은 아이디 필드 오류다', async () => {
    signupRoute(() => problemResponse(409, 'USERNAME_TAKEN'));
    renderRoute('/auth/signup');
    fill(VALID);
    submit();
    await waitFor(() => {
      expect(errorTextOf('username')).toBe(SIGNUP_MESSAGES.usernameTaken);
    });
    expect(document.activeElement).toBe(input('username'));
  });

  it.each([
    [() => problemResponse(429, 'RATE_LIMITED'), SIGNUP_FORM_MESSAGES.rateLimited],
    [() => problemResponse(500, 'INTERNAL_ERROR'), SIGNUP_FORM_MESSAGES.failed],
    [() => new Response('<html>502</html>', { status: 502, headers: { 'content-type': 'text/html' } }), SIGNUP_FORM_MESSAGES.failed],
  ])('그 밖의 실패는 폼 위에 보이고 처음부터 있던 alert 영역이 읽는다 (%#)', async (route, message) => {
    signupRoute(route);
    renderRoute('/auth/signup');
    const alert = screen.getByRole('alert');
    fill(VALID);
    submit();
    await waitFor(() => {
      expect(alert.textContent).toBe(message);
    });
    expect(screen.getAllByText(message).filter((el) => !el.closest('[role]'))).toHaveLength(1);
  });

  it('연속 제출해도 가입 요청은 한 번만 보낸다', async () => {
    const api = signupRoute(() => jsonResponse({ username: 'newuser', status: 'PENDING' }, 201));
    renderRoute('/auth/signup');
    fill(VALID);
    const form = screen.getByRole('button', { name: '회원가입' }).closest('form');
    if (!form) throw new Error('form 이 없습니다');
    fireEvent.submit(form);
    fireEvent.submit(form);
    await screen.findByRole('heading', { name: '다시 돌아오셨군요' });
    expect(api.keys().filter((key) => key === 'POST /api/auth/signup')).toHaveLength(1);
  });

  it('로그인 화면으로 가는 링크가 있다', () => {
    mockAuthApi();
    renderRoute('/auth/signup');
    const main = screen.getByRole('main');
    expect(within(main).getByRole('link', { name: '로그인' }).getAttribute('href')).toBe('/auth/login');
  });
});
