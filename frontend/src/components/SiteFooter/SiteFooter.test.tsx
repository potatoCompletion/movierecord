import { render, screen } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
// 서버 렌더링 화면의 푸터와 같은지 본다. 템플릿을 지울 때는 이 import 와 마지막 테스트만 지운다.
import serverLayout from '../../../../backend/src/main/resources/templates/fragments/layout.html?raw';
import { mockAuthApi } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { SiteFooter } from './SiteFooter';

const FOOTER_TEXTS = [
  '이 서비스는 TMDB API를 사용하지만, TMDB의 공식 인증이나 승인을 받은 서비스는 아닙니다.',
  'This product uses the TMDB API but is not endorsed or certified by TMDB.',
  '© potatoCompletion',
];

/** 푸터의 로고와 문구를 문서 순서대로 뽑는다. */
function footerContents(footer: Element) {
  return [...footer.querySelectorAll('img, p, small')].map((element) =>
    element.tagName === 'IMG'
      ? [element.getAttribute('src'), element.getAttribute('alt')]
      : element.textContent.replace(/\s+/g, ' ').trim(),
  );
}

describe('SiteFooter', () => {
  it('TMDB 로고, 국문·영문 고지, 저작권을 순서대로 둔다', () => {
    render(<SiteFooter />);
    const footer = screen.getByRole('contentinfo');
    expect(footerContents(footer)).toEqual([['/images/tmdb-logo.svg', 'TMDB'], ...FOOTER_TEXTS]);
    // 다른 내용을 더하지 않는다.
    expect(footer.textContent).toBe(FOOTER_TEXTS.join(''));
  });

  it('로고는 높이 20px 이고, 늦게 로드돼도 밀리지 않게 원본 비율의 너비를 둔다', () => {
    render(<SiteFooter />);
    const logo = screen.getByRole('img', { name: 'TMDB' });
    expect(logo.getAttribute('height')).toBe('20');
    // 원본 viewBox 273.42 × 35.52
    expect(logo.getAttribute('width')).toBe(String(Math.round((20 * 273.42) / 35.52)));
  });

  it('영문 고지에 lang="en" 을 둔다', () => {
    render(<SiteFooter />);
    expect(screen.getByText(/^This product uses/).getAttribute('lang')).toBe('en');
  });

  it('모든 라우트의 AppShell 에 들어간다', () => {
    mockAuthApi();
    renderRoute('/no-such-page');
    expect(screen.getByRole('contentinfo').textContent).toBe(FOOTER_TEXTS.join(''));
  });

  it('서버 템플릿의 푸터와 로고·문구·순서가 같다', () => {
    const serverFooter = new DOMParser().parseFromString(serverLayout, 'text/html').querySelector('footer');
    if (!serverFooter) throw new Error('layout.html 에 footer 가 없습니다');
    render(<SiteFooter />);
    expect(footerContents(screen.getByRole('contentinfo'))).toEqual(footerContents(serverFooter));
  });
});
