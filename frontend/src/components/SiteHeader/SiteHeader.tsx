import { useRef, type SubmitEvent } from 'react';
import { Link, useNavigate } from 'react-router';
import { searchHref } from '../../lib/contentLinks';
import { HeaderAccount } from './HeaderAccount';
import styles from './SiteHeader.module.css';

/**
 * 서버 렌더링 화면 공통 헤더(backend 의 templates/fragments/layout.html `header`)와 같은 구성·문구를 둔다.
 * 로고, 검색, 메뉴 링크, 계정 영역(로그인 링크 또는 닉네임·마이페이지·관리자 페이지·로그아웃).
 * SPA 로 옮긴 화면(로고·홈)으로 가는 링크는 라우터 Link 라 페이지를 다시 받지 않는다. 아직 서버 렌더링인 화면(감상평·마이페이지)은
 * nginx 가 Spring 으로 보내므로 일반 <a>(전체 페이지 이동)로 둔다.
 * 서버 헤더의 모바일 서랍 메뉴와 하단 탭 바는 옮기지 않았다. 메뉴 링크는 헤더 안에 그대로 둔다.
 */

/** 서버 헤더와 같은 로고. Spring 정적 경로라 nginx 가 Spring 으로 넘겨 그대로 나온다(같은 출처라 CSP img-src 'self'). */
export const BRAND_LOGO_SRC = '/images/murabel_logo.png';

/**
 * 서버 헤더의 탭 바(모바일)와 같은 순서·문구. 서랍 메뉴의 링크도 이 셋이다.
 * spa: 대상이 SPA 라우트(router.tsx, nginx 가 index.html 을 주는 경로)면 true. 화면을 SPA 로 옮기면 함께 바꾼다.
 */
export const SITE_NAV_LINKS = [
  { href: '/', label: '홈', spa: true },
  { href: '/records', label: '감상평', spa: false },
  { href: '/my-page', label: '마이페이지', spa: false },
] as const;

export function SiteHeader() {
  return (
    <header className={styles.header}>
      <div className={styles.inner}>
        <Link className={styles.brand} to="/">
          <img className={styles.brandLogo} src={BRAND_LOGO_SRC} alt="Murabel" width={100} height={100} />
        </Link>
        <nav className={styles.nav} aria-label="사이트 탐색">
          <ul className={styles.navList}>
            {SITE_NAV_LINKS.map((link) => (
              <li key={link.href}>
                {link.spa ? (
                  <Link className={styles.navLink} to={link.href}>
                    {link.label}
                  </Link>
                ) : (
                  <a className={styles.navLink} href={link.href}>
                    {link.label}
                  </a>
                )}
              </li>
            ))}
          </ul>
        </nav>
        <HeaderSearch />
        <HeaderAccount />
      </div>
    </header>
  );
}

/**
 * 검색 화면(/search?q=, SPA)으로 간다(header-search.js 와 같은 파라미터). 라우터로 이동하므로 페이지를 다시 받지 않는다.
 * 폼의 action·method 는 스크립트가 없을 때를 위해 그대로 둔다(같은 주소). 서버 헤더처럼 앞뒤 공백을 지우고,
 * 비어 있으면 이동하지 않는다. 자동완성 드롭다운은 아직 옮기지 않았다.
 */
function HeaderSearch() {
  const inputRef = useRef<HTMLInputElement>(null);
  const navigate = useNavigate();

  function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    const input = inputRef.current;
    if (!input) return;
    const query = input.value.trim();
    if (query === '') {
      input.focus();
      return;
    }
    input.value = query;
    void navigate(searchHref(query));
  }

  return (
    <form
      className={styles.search}
      role="search"
      aria-label="사이트 검색"
      action="/search"
      method="get"
      onSubmit={handleSubmit}
    >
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
