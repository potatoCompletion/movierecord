import { fireEvent, screen, waitFor } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { jsonResponse, mockAuthApi, problemResponse, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { SOCIAL_SIGNUP_MESSAGES } from './SocialSignupConfirm';
import { SIGNUP_MESSAGES } from './signupRules';

const SOCIAL_SIGNUP = 'POST /api/auth/social-signup';

function socialRoute(route: Route) {
  return mockAuthApi({ routes: { [SOCIAL_SIGNUP]: route } });
}

function checkbox(): HTMLInputElement {
  const element = screen.getByLabelText('만 14세 이상입니다');
  if (!(element instanceof HTMLInputElement)) throw new Error('체크박스가 없습니다');
  return element;
}

function submit() {
  fireEvent.click(screen.getByRole('button', { name: '가입 신청' }));
}

describe('소셜 첫 가입(/auth/signup?social)', () => {
  it('이름·아이디·비밀번호 입력 없이 만 14세 확인만 받는다', () => {
    mockAuthApi();
    renderRoute('/auth/signup?social');
    expect(checkbox().checked).toBe(false);
    expect(screen.getByText('만 14세 미만은 가입할 수 없어요.')).toBeTruthy();
    expect(screen.queryByLabelText('아이디', { exact: true })).toBeNull();
    expect(screen.queryByLabelText('이름', { exact: true })).toBeNull();
  });

  it('체크하지 않으면 보내지 않는다', async () => {
    const api = mockAuthApi();
    renderRoute('/auth/signup?social');
    submit();
    expect(await screen.findByText(SIGNUP_MESSAGES.ageRequired)).toBeTruthy();
    expect(document.activeElement).toBe(checkbox());
    expect(api.keys()).not.toContain(SOCIAL_SIGNUP);
  });

  it('체크하면 확인 값을 CSRF 헤더와 함께 보내고, 성공하면 로그인 화면에서 승인 대기를 안내한다', async () => {
    const api = socialRoute(() => jsonResponse({ status: 'PENDING' }, 201));
    renderRoute('/auth/signup?social');
    fireEvent.click(checkbox());
    submit();

    expect(await screen.findByText('회원가입 신청이 완료되었습니다. 관리자 승인 후 로그인하실 수 있습니다.')).toBeTruthy();
    const call = api.calls.find((c) => c.key === SOCIAL_SIGNUP);
    expect(JSON.parse(call?.init.body as string)).toEqual({ ageConfirmed: true });
    expect(new Headers(call?.init.headers).get('X-XSRF-TOKEN')).toBe('test-csrf');
  });

  it.each([
    ['SOCIAL_SIGNUP_EXPIRED', 400, SOCIAL_SIGNUP_MESSAGES.expired],
    ['SOCIAL_ACCOUNT_EXISTS', 409, SOCIAL_SIGNUP_MESSAGES.exists],
    ['INTERNAL_ERROR', 500, SOCIAL_SIGNUP_MESSAGES.failed],
  ])('%s 이면 정해진 문구를 보인다', async (code, status, message) => {
    socialRoute(() => problemResponse(status, code));
    renderRoute('/auth/signup?social');
    fireEvent.click(checkbox());
    submit();
    await waitFor(() => {
      expect(screen.getByRole('alert').textContent).toBe(message);
    });
  });

  it('서버가 만 14세 확인을 거절하면 체크박스에 알린다', async () => {
    socialRoute(() =>
      problemResponse(400, 'VALIDATION_FAILED', {
        errors: [{ field: 'ageConfirmed', code: 'AssertTrue', message: '만 14세 이상만 가입할 수 있습니다.' }],
      }),
    );
    renderRoute('/auth/signup?social');
    fireEvent.click(checkbox());
    submit();
    expect(await screen.findByText('만 14세 이상만 가입할 수 있습니다.', { selector: 'li' })).toBeTruthy();
  });
});
