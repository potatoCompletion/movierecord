import { fireEvent, render, screen, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { renderRoute } from '../../test/renderRoute';
import { SiteHeader } from './SiteHeader';

function renderHeader() {
  render(<SiteHeader />);
  return screen.getByRole('banner');
}

function searchParts() {
  const form = screen.getByRole('search');
  if (!(form instanceof HTMLFormElement)) throw new Error('검색 영역이 form 이 아닙니다');
  const input = within(form).getByRole('searchbox', { name: '검색' });
  if (!(input instanceof HTMLInputElement)) throw new Error('검색 입력란이 input 이 아닙니다');
  return { form, input };
}

describe('SiteHeader', () => {
  it('로고는 서버 헤더와 같은 이미지이고 홈(/)으로 전체 페이지 이동하는 링크다', () => {
    const header = renderHeader();
    const home = within(header).getByRole('link', { name: 'Murabel' });
    expect(home.getAttribute('href')).toBe('/');
    const logo = within(home).getByRole('img', { name: 'Murabel' });
    expect(logo.getAttribute('src')).toBe('/images/murabel_logo.png');
    expect(logo.getAttribute('width')).toBe('100');
    expect(logo.getAttribute('height')).toBe('100');
  });

  it('서버 헤더와 같은 메뉴 링크를 같은 순서로 둔다', () => {
    renderHeader();
    const nav = screen.getByRole('navigation', { name: '사이트 탐색' });
    const links = within(nav).getAllByRole('link');
    expect(links.map((link) => [link.textContent, link.getAttribute('href')])).toEqual([
      ['홈', '/'],
      ['감상평', '/records'],
      ['마이페이지', '/my-page'],
    ]);
  });

  it('로그인 링크는 서버 로그인 화면으로 간다', () => {
    const header = renderHeader();
    expect(within(header).getByRole('link', { name: '로그인' }).getAttribute('href')).toBe('/auth/login');
  });

  it('로그인 상태 표시(닉네임·로그아웃)는 아직 없다', () => {
    const header = renderHeader();
    expect(within(header).queryByRole('button', { name: '로그아웃' })).toBeNull();
    expect(within(header).queryByRole('link', { name: '관리자 페이지' })).toBeNull();
  });

  it('검색은 서버 검색 화면(GET /search?q=)으로 제출하는 폼이다', () => {
    renderHeader();
    const { form, input } = searchParts();
    expect(form.getAttribute('action')).toBe('/search');
    expect(form.getAttribute('method')).toBe('get');
    expect(input.name).toBe('q');
    expect(input.placeholder).toBe('영화, TV, 인물 검색...');
    expect(within(form).getByRole('button', { name: '검색' }).getAttribute('type')).toBe('submit');
  });

  it('검색어가 비어 있거나 공백뿐이면 제출하지 않고 입력란에 포커스를 둔다', () => {
    renderHeader();
    const { form, input } = searchParts();

    expect(fireEvent.submit(form)).toBe(false);

    fireEvent.change(input, { target: { value: '   ' } });
    expect(fireEvent.submit(form)).toBe(false);
    expect(document.activeElement).toBe(input);
  });

  it('검색어 앞뒤 공백을 지우고 제출한다', () => {
    renderHeader();
    const { form, input } = searchParts();

    fireEvent.change(input, { target: { value: '  기생충 ' } });
    expect(fireEvent.submit(form)).toBe(true);
    expect(input.value).toBe('기생충');
  });

  it('모든 라우트의 AppShell 에 들어간다', () => {
    renderRoute('/no-such-page');
    const header = screen.getByRole('banner');
    expect(within(header).getByRole('search')).toBeTruthy();
    expect(within(header).getByRole('link', { name: '로그인' })).toBeTruthy();
  });
});
