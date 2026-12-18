import { describe, expect, it } from 'vitest';
import { SIGNUP_MESSAGES, validateSignup } from './signupRules';
import type { SignupRequest } from '../../api/generated/model';

/**
 * 서버 규칙(SignupForm)을 손으로 옮긴 것이 어긋나지 않는지 경계값으로 확인한다.
 * 같은 표가 backend 의 SignupFormBoundaryTest 에 있다. 한쪽을 바꾸면 다른 쪽도 바꾼다.
 */
const VALID: SignupRequest = { username: 'newuser', password: 'pass1234', passwordConfirm: 'pass1234', ageConfirmed: true };

function withPassword(password: string): SignupRequest {
  return { ...VALID, password, passwordConfirm: password };
}

describe('validateSignup 경계값 (backend SignupFormBoundaryTest 와 같은 표)', () => {
  it('기본 입력은 통과한다', () => {
    expect(validateSignup(VALID)).toEqual({});
  });

  it.each([
    ['ab', SIGNUP_MESSAGES.usernameSize],
    ['abc', undefined],
    ['a'.repeat(20), undefined],
    ['a'.repeat(21), SIGNUP_MESSAGES.usernameSize],
    ['google_abc', SIGNUP_MESSAGES.usernamePattern],
    ['naver_abc', SIGNUP_MESSAGES.usernamePattern],
    // 대소문자를 구분하지 않는다(서버와 같음).
    ['Google_abc', SIGNUP_MESSAGES.usernamePattern],
    ['NAVER_abc', SIGNUP_MESSAGES.usernamePattern],
    ['mygoogle_abc', undefined],
    ['google', undefined],
    ['   ', SIGNUP_MESSAGES.usernameRequired],
    // Java 의 `.` 은 줄 끝 문자와 맞지 않는다.
    ['ab\ncd', SIGNUP_MESSAGES.usernamePattern],
    ['abc\u2028', SIGNUP_MESSAGES.usernamePattern],
    // Java trim 은 NBSP 를 지우지 않으므로 빈 값이 아니다(길이 3).
    ['\u00a0\u00a0\u00a0', undefined],
  ])('아이디 %j → %s', (username, message) => {
    expect(validateSignup({ ...VALID, username }).username?.[0]).toBe(message);
  });

  it.each([
    ['a'.repeat(7), SIGNUP_MESSAGES.passwordSize],
    ['a'.repeat(8), undefined],
    ['a'.repeat(72), undefined],
    ['a'.repeat(73), SIGNUP_MESSAGES.passwordSize],
    // 한글은 UTF-8 로 3바이트. 24자 = 72바이트는 통과, 25자 = 75바이트는 글자 수(25)는 맞아도 바이트로 걸린다.
    ['가'.repeat(24), undefined],
    ['가'.repeat(25), SIGNUP_MESSAGES.passwordBytes],
    // 71바이트 + 2바이트 글자 = 73바이트(글자 수 72)
    ['a'.repeat(71) + 'é', SIGNUP_MESSAGES.passwordBytes],
    ['        ', SIGNUP_MESSAGES.passwordRequired],
  ])('비밀번호 %j → %s', (password, message) => {
    expect(validateSignup(withPassword(password)).password?.[0]).toBe(message);
  });

  it.each([
    [true, undefined],
    [false, SIGNUP_MESSAGES.ageRequired],
  ])('만 14세 확인 %j → %s', (ageConfirmed, message) => {
    expect(validateSignup({ ...VALID, ageConfirmed }).ageConfirmed?.[0]).toBe(message);
  });

  it('비밀번호 확인이 다르면 passwordConfirm 오류다', () => {
    expect(validateSignup({ ...VALID, passwordConfirm: 'pass12345' })).toEqual({
      passwordConfirm: [SIGNUP_MESSAGES.passwordMismatch],
    });
  });

  it('비밀번호 자체가 규칙에 어긋나면 일치 여부는 보지 않는다(서버와 같음)', () => {
    expect(validateSignup({ ...VALID, password: 'short', passwordConfirm: 'other' })).toEqual({
      password: [SIGNUP_MESSAGES.passwordSize],
    });
  });
});
