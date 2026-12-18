import { describe, expect, it } from 'vitest';
import { adminUser, SOCIAL_USERNAMES } from '../../test/fixtures';
import { memberLabel, membersHref, nicknameOf, parseMemberView, signInMethod } from './memberModel';

describe('parseMemberView', () => {
  it.each([
    ['', 'members'],
    ['?view=suspended', 'suspended'],
    ['?view=members', 'members'],
    ['?view=WITHDRAWN', 'members'],
    ['?view=', 'members'],
    ['?view=%3Cscript%3E', 'members'],
  ])('%s → %s', (search, view) => {
    expect(parseMemberView(new URLSearchParams(search))).toBe(view);
  });

  it('주소는 기본값을 쿼리에서 뺀다', () => {
    expect(membersHref('members')).toBe('/admin/members');
    expect(membersHref('suspended')).toBe('/admin/members?view=suspended');
  });
});

describe('회원을 가리키는 이름', () => {
  it('닉네임이 있으면 닉네임과 이름이다', () => {
    const member = adminUser({ id: 1 });
    expect(nicknameOf(member)).toBe('가짜닉네임1');
    expect(memberLabel(member)).toBe('가짜닉네임1(fake_user_1)');
  });

  it('닉네임이 없는 소셜 회원(닉네임 = username)은 username 대신 로그인 방법으로 가리킨다(실명은 없다)', () => {
    const member = adminUser({ id: 2, provider: 'GOOGLE', username: SOCIAL_USERNAMES.google, nickname: SOCIAL_USERNAMES.google });
    expect(nicknameOf(member)).toBeNull();
    expect(memberLabel(member)).toBe('닉네임 없음(구글 로그인)');
  });

  it('아이디로 가입한 회원은 닉네임이 아이디와 같아도 그대로 보인다', () => {
    const member = adminUser({ id: 3, username: 'fake_user', nickname: 'fake_user' });
    expect(nicknameOf(member)).toBe('fake_user');
  });
});

describe('signInMethod', () => {
  it('소셜 회원은 제공자만, 아이디 회원은 아이디를 준다', () => {
    expect(signInMethod(adminUser({ id: 1 }))).toEqual({ kind: 'username', username: 'fake_user_1' });
    expect(signInMethod(adminUser({ id: 2, provider: 'GOOGLE' }))).toEqual({ kind: 'social', label: '구글 로그인' });
    expect(signInMethod(adminUser({ id: 3, provider: 'NAVER' }))).toEqual({ kind: 'social', label: '네이버 로그인' });
  });

  it('모르는 제공자도 아이디를 보이지 않는다', () => {
    const member = { ...adminUser({ id: 4 }), provider: 'FAKE' as unknown as 'GOOGLE' };
    expect(signInMethod(member)).toEqual({ kind: 'social', label: '소셜 로그인' });
  });
});
