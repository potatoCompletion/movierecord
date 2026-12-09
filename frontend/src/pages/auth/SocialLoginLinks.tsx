import styles from './AuthPages.module.css';

/**
 * 소셜 로그인 시작. fetch 가 아니라 최상위 이동이어야 한다(IdP 로 리다이렉트, 서버가 state 쿠키를 심는다).
 * 서버 렌더링 로그인 화면에 있던 제공자(Google, Naver)만 둔다.
 *
 * 아이콘 색은 디자인 토큰이 아니라 각 사의 브랜드 마크 색이다(브랜드 가이드는 로고 색을 바꾸지 않도록 한다).
 */
export function SocialLoginLinks() {
  return (
    <div className={styles.social}>
      <p className={styles.divider}>
        <span>또는 소셜 계정으로 로그인</span>
      </p>
      <ul className={styles.socialList}>
        <li>
          <a className={styles.socialLink} href="/oauth2/authorization/google">
            <GoogleMark />
            Google로 계속하기
          </a>
        </li>
        <li>
          <a className={styles.socialLink} href="/oauth2/authorization/naver">
            <NaverMark />
            Naver로 계속하기
          </a>
        </li>
      </ul>
    </div>
  );
}

function GoogleMark() {
  return (
    <svg className={styles.socialMark} width="18" height="18" viewBox="0 0 18 18" aria-hidden="true" focusable="false">
      <path
        d="M17.64 9.2c0-.637-.057-1.251-.164-1.84H9v3.481h4.844c-.209 1.125-.843 2.078-1.796 2.717v2.258h2.908c1.702-1.567 2.684-3.874 2.684-6.615z"
        fill="#4285F4"
      />
      <path
        d="M9 18c2.43 0 4.467-.806 5.956-2.18l-2.908-2.259c-.806.54-1.837.86-3.048.86-2.344 0-4.328-1.584-5.036-3.711H.957v2.332C2.438 15.983 5.482 18 9 18z"
        fill="#34A853"
      />
      <path
        d="M3.964 10.71c-.18-.54-.282-1.117-.282-1.71s.102-1.17.282-1.71V4.958H.957C.347 6.173 0 7.548 0 9s.348 2.827.957 4.042l3.007-2.332z"
        fill="#FBBC05"
      />
      <path
        d="M9 3.58c1.321 0 2.508.454 3.44 1.345l2.582-2.58C13.463.891 11.426 0 9 0 5.482 0 2.438 2.017.957 4.958L3.964 6.29C4.672 4.163 6.656 3.58 9 3.58z"
        fill="#EA4335"
      />
    </svg>
  );
}

function NaverMark() {
  return (
    <svg className={styles.socialMark} width="18" height="18" viewBox="0 0 18 18" aria-hidden="true" focusable="false">
      <rect width="18" height="18" rx="3" fill="#03C75A" />
      <path d="M10.4 9.4 7.5 5H5.2v8h2.4V8.6l2.9 4.4h2.3V5h-2.4z" fill="#FFFFFF" />
    </svg>
  );
}
