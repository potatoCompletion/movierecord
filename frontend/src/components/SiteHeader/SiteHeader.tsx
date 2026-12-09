import { useRef, type SubmitEvent } from 'react';
import { ButtonLink } from '../Button/Button';
import styles from './SiteHeader.module.css';

/**
 * 서버 렌더링 화면 공통 헤더(backend 의 templates/fragments/layout.html `header`)와 같은 구성·문구를 둔다.
 * 로고, 검색, 메뉴 링크, 로그인 링크. 링크 대상은 아직 SPA 가 아닌 화면이므로 모두 일반 <a>(전체 페이지 이동)다.
 * 로그인 상태(닉네임·로그아웃)는 /api/me 가 생긴 뒤 붙인다. 지금은 서버 헤더의 비로그인 상태와 같다.
 * 서버 헤더의 모바일 서랍 메뉴와 하단 탭 바는 옮기지 않았다. 메뉴 링크는 헤더 안에 그대로 둔다.
 */

/** 서버 헤더와 같은 로고. Spring 정적 경로라 nginx 가 Spring 으로 넘겨 그대로 나온다(같은 출처라 CSP img-src 'self'). */
export const BRAND_LOGO_SRC = '/images/murabel_logo.png';

/** 서버 헤더의 탭 바(모바일)와 같은 순서·문구. 서랍 메뉴의 링크도 이 셋이다. */
export const SITE_NAV_LINKS = [
  { href: '/', label: '홈' },
  { href: '/records', label: '감상평' },
  { href: '/my-page', label: '마이페이지' },
] as const;

export function SiteHeader() {
  return (
    <header className={styles.header}>
      <div className={styles.inner}>
        <a className={styles.brand} href="/">
          <img className={styles.brandLogo} src={BRAND_LOGO_SRC} alt="Murabel" width={100} height={100} />
        </a>
        <nav className={styles.nav} aria-label="사이트 탐색">
          <ul className={styles.navList}>
            {SITE_NAV_LINKS.map((link) => (
              <li key={link.href}>
                <a className={styles.navLink} href={link.href}>
                  {link.label}
                </a>
              </li>
            ))}
          </ul>
        </nav>
        <HeaderSearch />
        <div className={styles.account}>
          <ButtonLink href="/auth/login">로그인</ButtonLink>
        </div>
      </div>
    </header>
  );
}

/**
 * 서버의 검색 화면(GET /search?q=)으로 폼을 그대로 제출한다(header-search.js 와 같은 파라미터).
 * 서버 헤더처럼 앞뒤 공백을 지우고, 비어 있으면 제출하지 않는다. 자동완성 드롭다운은 아직 옮기지 않았다.
 */
function HeaderSearch() {
  const inputRef = useRef<HTMLInputElement>(null);

  function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    const input = inputRef.current;
    if (!input) return;
    const query = input.value.trim();
    if (query === '') {
      event.preventDefault();
      input.focus();
      return;
    }
    input.value = query;
  }

  return (
    <form className={styles.search} role="search" action="/search" method="get" onSubmit={handleSubmit}>
      <input
        ref={inputRef}
        className={styles.searchInput}
        type="search"
        name="q"
        placeholder="영화, TV, 인물 검색..."
        autoComplete="off"
        aria-label="검색"
      />
      <button className={styles.searchButton} type="submit" aria-label="검색">
        <svg
          xmlns="http://www.w3.org/2000/svg"
          width="16"
          height="16"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          strokeWidth="2.2"
          strokeLinecap="round"
          strokeLinejoin="round"
          aria-hidden="true"
          focusable="false"
        >
          <circle cx="11" cy="11" r="8" />
          <line x1="21" y1="21" x2="16.65" y2="16.65" />
        </svg>
      </button>
    </form>
  );
}
