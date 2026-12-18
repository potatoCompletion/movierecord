import type { AdminUser } from '../../api/generated/model';

/** 화면의 두 목록. members 는 이용 정지되지 않은 회원(승인 대기와 활성)이다. */
export type MemberView = 'members' | 'suspended';

/** `?view=` 를 읽는다. 허용 밖 값은 회원 목록으로 본다. */
export function parseMemberView(params: URLSearchParams): MemberView {
  return params.get('view') === 'suspended' ? 'suspended' : 'members';
}

export function membersHref(view: MemberView): string {
  return view === 'suspended' ? '/admin/members?view=suspended' : '/admin/members';
}

const SOCIAL_LABELS: Readonly<Record<string, string>> = { GOOGLE: '구글 로그인', NAVER: '네이버 로그인' };

export type SignInMethod = { kind: 'username'; username: string } | { kind: 'social'; label: string };

/**
 * 로그인 방법. 소셜 회원의 username 은 제공자 이름과 소셜 계정 번호로 만든 값이라(CustomOAuth2UserService) 화면에 내보내지 않는다.
 * 회원의 아이디는 이 함수로만 꺼낸다.
 */
export function signInMethod({ provider, username }: AdminUser): SignInMethod {
  if (provider === null) return { kind: 'username', username };
  return { kind: 'social', label: SOCIAL_LABELS[provider] ?? '소셜 로그인' };
}

/** 닉네임. 닉네임을 정하지 않은 소셜 회원은 API 가 username 을 닉네임으로 주므로 null 로 본다. */
export function nicknameOf({ provider, username, nickname }: AdminUser): string | null {
  return provider !== null && nickname === username ? null : nickname;
}

/** 닉네임이 없는 회원(예전에 가입한 소셜 회원)을 부르는 말. 실명은 받지 않는다. */
export const NO_NICKNAME = '닉네임 없는 회원';

/** 짧은 호칭. 닉네임이 없으면 정해진 말이다. */
export function memberName(member: AdminUser): string {
  return nicknameOf(member) ?? NO_NICKNAME;
}

function methodText(member: AdminUser): string {
  const method = signInMethod(member);
  return method.kind === 'username' ? method.username : method.label;
}

/** 다른 회원과 구분되게 닉네임과 로그인 방법(아이디 또는 소셜 제공자)을 함께 적은 호칭. */
export function memberLabel(member: AdminUser): string {
  const nickname = nicknameOf(member);
  return `${nickname ?? '닉네임 없음'}(${methodText(member)})`;
}
