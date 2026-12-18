import type { SignupRequest } from '../../api/generated/model';

/**
 * 회원가입 입력의 즉시 피드백용 검사. 검증의 원천은 서버(backend 의 SignupForm)이고, 여기 규칙과 문구는 그것을 손으로 옮긴 것이다.
 * 서버 계약 테스트와 같은 경계값을 signupRules.test.ts 에 두어 어긋나면 테스트가 깨지게 한다.
 * 제출하면 서버가 다시 검사하고, 400 의 errors[] 가 최종 판단이다.
 *
 * 필드마다 처음 어긋난 규칙 하나만 알린다(서버는 여러 개를 줄 수 있다).
 */

export type SignupField = keyof SignupRequest;
export type SignupErrors = Partial<Record<SignupField, string[]>>;

export const SIGNUP_LIMITS = {
  usernameMin: 3,
  usernameMax: 20,
  passwordMin: 8,
  passwordMax: 72,
  passwordMaxBytes: 72,
} as const;

/**
 * SignupForm 의 @Pattern("^(?!(?i:google|naver)_).*"). 소셜 로그인 계정 아이디와 겹치지 않게 한다. 대소문자를 구분하지 않는다
 * (서버의 아이디 조회·유니크 제약이 대소문자를 구분하지 않으므로).
 * Bean Validation 은 전체 일치(matches)이고 Java 의 `.` 은 줄 끝 문자(\n, \r, \u0085, \u2028, \u2029)와 맞지 않으므로,
 * 그런 문자가 하나라도 있으면 같은 패턴 위반이다.
 */
const RESERVED_USERNAME = /^(google|naver)_/i;
const JAVA_LINE_TERMINATOR = /[\n\r\u0085\u2028\u2029]/;

export const SIGNUP_MESSAGES = {
  usernameRequired: '아이디를 입력해주세요.',
  usernameSize: '아이디는 3~20자 사이여야 합니다.',
  usernamePattern: '사용할 수 없는 아이디 형식입니다.',
  usernameTaken: '이미 사용 중인 아이디입니다.',
  passwordRequired: '비밀번호를 입력해주세요.',
  passwordSize: '비밀번호는 8~72자 사이여야 합니다.',
  passwordBytes: '비밀번호가 너무 깁니다. 한글은 한 글자가 3바이트로 계산되어 72바이트 이내여야 합니다.',
  passwordConfirmRequired: '비밀번호 확인을 입력해주세요.',
  passwordMismatch: '비밀번호가 일치하지 않습니다.',
  /** SignupForm.AGE_CONFIRMATION_MESSAGE */
  ageRequired: '만 14세 이상만 가입할 수 있습니다.',
} as const;

/**
 * Bean Validation @NotBlank(Java String.trim 기준): U+0020 이하 문자만 있는 값은 빈 값이다.
 * JS 의 trim() 은 NBSP 같은 유니코드 공백도 지우므로 쓰지 않는다(서버와 판단이 달라진다).
 */
function isBlank(value: string): boolean {
  // eslint-disable-next-line no-control-regex -- Java String.trim 이 지우는 범위(U+0000~U+0020)다.
  return /^[\u0000-\u0020]*$/.test(value);
}

/** Java String.length() 와 같은 UTF-16 코드 단위 길이(@Size 기준). */
function length(value: string): number {
  return value.length;
}

const encoder = new TextEncoder();

function utf8Bytes(value: string): number {
  return encoder.encode(value).length;
}

function check(...rules: [boolean, string][]): string[] | undefined {
  const failed = rules.find(([violated]) => violated);
  return failed ? [failed[1]] : undefined;
}

export function validateSignup(values: SignupRequest): SignupErrors {
  const { username, password, passwordConfirm, ageConfirmed } = values;
  const checks: Record<SignupField, string[] | undefined> = {
    username: check(
      [isBlank(username), SIGNUP_MESSAGES.usernameRequired],
      [
        length(username) < SIGNUP_LIMITS.usernameMin || length(username) > SIGNUP_LIMITS.usernameMax,
        SIGNUP_MESSAGES.usernameSize,
      ],
      [RESERVED_USERNAME.test(username) || JAVA_LINE_TERMINATOR.test(username), SIGNUP_MESSAGES.usernamePattern],
    ),
    password: check(
      [isBlank(password), SIGNUP_MESSAGES.passwordRequired],
      [
        length(password) < SIGNUP_LIMITS.passwordMin || length(password) > SIGNUP_LIMITS.passwordMax,
        SIGNUP_MESSAGES.passwordSize,
      ],
      [utf8Bytes(password) > SIGNUP_LIMITS.passwordMaxBytes, SIGNUP_MESSAGES.passwordBytes],
    ),
    passwordConfirm: check([isBlank(passwordConfirm), SIGNUP_MESSAGES.passwordConfirmRequired]),
    ageConfirmed: check([!ageConfirmed, SIGNUP_MESSAGES.ageRequired]),
  };
  // 서버와 같이, 두 비밀번호 필드가 모두 규칙을 통과했을 때만 일치 여부를 본다.
  if (!checks.password && !checks.passwordConfirm && password !== passwordConfirm) {
    checks.passwordConfirm = [SIGNUP_MESSAGES.passwordMismatch];
  }
  const errors: SignupErrors = {};
  for (const [field, messages] of Object.entries(checks) as [SignupField, string[] | undefined][]) {
    if (messages) errors[field] = messages;
  }
  return errors;
}
