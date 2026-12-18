import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import type { SignupRequest } from '../../api/generated/model';
import { jsonResponse, mockAuthApi, problemResponse, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { SIGNUP_FORM_MESSAGES } from './SignupPage';
import { SIGNUP_MESSAGES } from './signupRules';

const LABELS: Record<keyof SignupRequest, string> = {
  username: '아이디',
  password: '비밀번호',
  passwordConfirm: '비밀번호 확인',
  ageConfirmed: '만 14세 이상입니다',
};

const VALID: SignupRequest = { username: 'newuser', password: 'pass1234', passwordConfirm: 'pass1234', ageConfirmed: true };

function input(field: keyof SignupRequest): HTMLInputElement {
  const element = screen.getByLabelText(LABELS[field], { exact: true });
  if (!(element instanceof HTMLInputElement)) throw new Error(`${field} 입력란이 없습니다`);
  return element;
}

function fill(values: SignupRequest) {
  for (const field of Object.keys(values) as (keyof SignupRequest)[]) {
    const value = values[field];
    if (typeof value === 'boolean') {
      if (input(field).checked !== value) fireEvent.click(input(field));
    } else {
      fireEvent.change(input(field), { target: { value } });
    }
  }
}

function submit() {
  fireEvent.click(screen.getByRole('button', { name: '회원가입' }));
}

function signupRoute(route: Route) {
  return mockAuthApi({ routes: { 'POST /api/auth/signup': route } });
}

/** 입력란이 가리키는 첫 설명(오류가 있으면 오류). 체크박스는 오류와 안내를 함께 가리킨다. */
function errorTextOf(field: keyof SignupRequest): string | null | undefined {
  const describedBy = input(field).getAttribute('aria-describedby')?.split(' ')[0];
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

  it('이름 입력란이 없다(실명을 받지 않는다)', () => {
    mockAuthApi();
    renderRoute('/auth/signup');
    expect(screen.queryByLabelText('이름', { exact: true })).toBeNull();
    expect(screen.queryByPlaceholderText(/실명/)).toBeNull();
  });

  it('만 14세 이상 확인을 체크하지 않으면 보내지 않고 체크박스로 포커스한다. 14세 미만 안내가 늘 보인다', async () => {
    const api = mockAuthApi();
    renderRoute('/auth/signup');
    expect(screen.getByText('만 14세 미만은 가입할 수 없어요.')).toBeTruthy();

    fill({ ...VALID, ageConfirmed: false });
    submit();

    await waitFor(() => {
      expect(document.activeElement).toBe(input('ageConfirmed'));
    });
    expect(errorTextOf('ageConfirmed')).toBe(SIGNUP_MESSAGES.ageRequired);
    expect(input('ageConfirmed').getAttribute('aria-invalid')).toBe('true');
    expect(api.keys()).not.toContain('POST /api/auth/signup');

    fireEvent.click(input('ageConfirmed'));
    expect(input('ageConfirmed').getAttribute('aria-invalid')).toBeNull();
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
          { field: 'ageConfirmed', code: 'AssertTrue', message: '만 14세 이상만 가입할 수 있습니다.' },
        ],
      }),
    );
    renderRoute('/auth/signup');
    fill(VALID);
    submit();

    await waitFor(() => {
      expect(document.activeElement).toBe(input('password'));
    });
    expect(errorTextOf('ageConfirmed')).toBe('만 14세 이상만 가입할 수 있습니다.');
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
