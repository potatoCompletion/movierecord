import { screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { externalErrorProblem, tvFixture, tvRatingsFixture, unavailableProblem } from '../../test/fixtures';
import { jsonResponse, mockAuthApi, problemResponse, userFixture } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';

const ID = tvFixture.tv.id;
const PATH = `/tv/${String(ID)}`;
const DETAIL = `GET /api/tv/${String(ID)}`;
const RATINGS = `GET /api/tv/${String(ID)}/ratings`;

describe('TvPage', () => {
  it('200: TV 정보를 보여 주고 예매 링크는 요청하지 않는다', async () => {
    const api = mockAuthApi({
      user: userFixture,
      routes: { [DETAIL]: () => jsonResponse(tvFixture), [RATINGS]: () => jsonResponse(tvRatingsFixture) },
    });
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: '등대지기들' })).toBeTruthy();
    // 원제가 제목과 같으면 부제로 다시 쓰지 않는다.
    expect(screen.getAllByText('등대지기들')).toHaveLength(1);
    expect(screen.getByText('TV')).toBeTruthy();
    expect(screen.getByText('2024년')).toBeTruthy();
    expect(screen.getByText('2시즌')).toBeTruthy();
    expect(screen.getByText('16화')).toBeTruthy();
    // 포스터가 없으면 첫 글자 대체 이미지
    expect(screen.getByRole('img', { name: '등대지기들 포스터 없음' })).toBeTruthy();
    expect(screen.getByRole('region', { name: '감상평 (0)' })).toBeTruthy();
    // TMDB 평점(본문) 뒤에 따로 받은 OMDb 평점
    await waitFor(() => {
      const external = screen.getByRole('list', { name: '외부 평점' });
      expect(within(external).getAllByRole('listitem').map((item) => item.textContent)).toEqual([
        'TMDB8.1/10(87)',
        'IMDb8.4/10',
      ]);
    });
    expect(api.keys().filter((key) => key === RATINGS)).toHaveLength(1);

    await screen.findByRole('button', { name: '로그아웃' });
    const href = new URL(screen.getByRole('link', { name: '감상평 남기기' }).getAttribute('href') ?? '', 'http://x');
    // 포스터가 없으면 posterPath 는 보내지 않는다.
    expect(Object.fromEntries(href.searchParams)).toEqual({ tmdbId: '9300101', mediaType: 'tv', title: '등대지기들' });

    expect(screen.queryByRole('button', { name: /예매하기/ })).toBeNull();
    expect(api.keys().some((key) => key.includes('booking-links'))).toBe(false);
  });

  it('OMDb 평점 요청이 실패해도 상세는 그대로이고 TMDB 평점만 남는다', async () => {
    const api = mockAuthApi({
      routes: { [DETAIL]: () => jsonResponse(tvFixture), [RATINGS]: () => problemResponse(500, 'INTERNAL_ERROR') },
    });
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: '등대지기들' })).toBeTruthy();
    await waitFor(() => {
      const external = screen.getByRole('list', { name: '외부 평점' });
      expect(within(external).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['TMDB8.1/10(87)']);
    });
    expect(api.keys().filter((key) => key === RATINGS)).toHaveLength(1);
  });

  it('404: TV 시리즈를 찾을 수 없다고 안내한다', async () => {
    mockAuthApi({ routes: { [DETAIL]: () => problemResponse(404, 'CONTENT_NOT_FOUND') } });
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: 'TV 시리즈를 찾을 수 없어요' })).toBeTruthy();
  });

  it('503: Retry-After 를 안내하고 자동으로 다시 보내지 않는다', async () => {
    const api = mockAuthApi({
      routes: {
        [DETAIL]: () =>
          new Response(JSON.stringify(unavailableProblem), {
            status: 503,
            headers: { 'content-type': 'application/problem+json', 'retry-after': '20' },
          }),
      },
    });
    renderRoute(PATH);

    expect(
      await screen.findByRole('heading', { level: 1, name: 'TV 시리즈 정보를 잠시 불러올 수 없어요' }),
    ).toBeTruthy();
    expect(screen.getByText(/20초 뒤에 다시 시도해 주세요/)).toBeTruthy();
    expect(screen.getByRole('button', { name: '다시 시도' })).toBeTruthy();
    expect(api.keys().filter((key) => key === DETAIL)).toHaveLength(1);
  });

  it('502 EXTERNAL_ERROR 는 자동으로 다시 보내지 않고 서버 문구를 보여 준다', async () => {
    const api = mockAuthApi({
      routes: { [DETAIL]: () => problemResponse(502, 'EXTERNAL_ERROR', { detail: externalErrorProblem.detail }) },
    });
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: 'TV 시리즈 정보를 불러오지 못했어요' })).toBeTruthy();
    expect(screen.getByText(externalErrorProblem.detail ?? '')).toBeTruthy();
    await waitFor(() => {
      expect(api.keys().filter((key) => key === DETAIL)).toHaveLength(1);
    });
  });
});
