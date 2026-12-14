import { fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import {
  externalErrorProblem,
  internalProblem,
  notFoundProblem,
  personFixture,
  unavailableProblem,
} from '../../test/fixtures';
import { mockFetch } from '../../test/mockApi';
import { clickAndCheckPrevented } from '../../test/clickLink';
import { renderRoute } from '../../test/renderRoute';

const PATH = `/person/${String(personFixture.id)}`;

describe('PersonPage', () => {
  it('200: 인물 정보와 필모그래피를 보여 준다', async () => {
    const fetchMock = mockFetch({ status: 200, body: personFixture });
    renderRoute(PATH);

    expect(screen.getByRole('status').textContent).toContain('불러오는 중');

    const heading = await screen.findByRole('heading', { level: 1, name: '한서윤' });
    expect(heading).toBeTruthy();
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock.mock.calls[0]?.[0]).toBe('/api/people/9000001');

    expect(screen.getByRole('img', { name: '한서윤 프로필 사진' }).getAttribute('src')).toBe(personFixture.profileUrl);
    expect(screen.getByText('배우')).toBeTruthy();
    expect(screen.getByText('1986년 4월 17일')).toBeTruthy();
    expect(screen.getByText(/최근에는 시리즈물과 장편을/)).toBeTruthy();

    const filmography = screen.getByRole('region', { name: '필모그래피' });
    expect(within(filmography).getByText('8편')).toBeTruthy();
    const links = within(filmography).getAllByRole('link');
    expect(links).toHaveLength(8);
    expect(links[0]?.getAttribute('href')).toBe('/movie/9100001');
    expect(links[1]?.getAttribute('href')).toBe('/tv/9100002');
    // 포스터가 없는 작품은 제목 타이포로 대체하고, 제목이 없으면 안내 문구를 쓴다.
    expect(within(filmography).getAllByText('제목 정보 없음').length).toBeGreaterThan(0);
  });

  it('404: CONTENT_NOT_FOUND 면 찾을 수 없다고 안내하고 재시도 버튼을 두지 않는다', async () => {
    const fetchMock = mockFetch({ status: 404, body: notFoundProblem });
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: '인물을 찾을 수 없어요' })).toBeTruthy();
    expect(screen.getByRole('alert')).toBeTruthy();
    expect(screen.getByRole('link', { name: '홈으로 가기' }).getAttribute('href')).toBe('/');
    expect(screen.queryByRole('button', { name: '다시 시도' })).toBeNull();
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('404 화면의 홈으로 가기는 라우터로 홈에 간다(페이지를 다시 받지 않는다)', async () => {
    mockFetch({ status: 404, body: notFoundProblem });
    const { router } = renderRoute(PATH);
    const home = await screen.findByRole('link', { name: '홈으로 가기' });
    expect(clickAndCheckPrevented(home)).toBe(true);
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/');
    });
  });

  it('Problem 본문 없는 404(프록시 라우팅 실수 등)는 일반 오류로 보여 준다', async () => {
    mockFetch({ status: 404, rawBody: '<html><body>404 Not Found</body></html>', contentType: 'text/html' });
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: '인물 정보를 불러오지 못했어요' })).toBeTruthy();
    expect(screen.queryByText('인물을 찾을 수 없어요')).toBeNull();
    expect(screen.getByRole('button', { name: '다시 시도' })).toBeTruthy();
  });

  it('200 인데 JSON 이 아니면(잘못된 SPA fallback 등) 일반 오류로 보여 준다', async () => {
    mockFetch({ status: 200, rawBody: '<!doctype html><title>무라벨</title>', contentType: 'text/html' });
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: '인물 정보를 불러오지 못했어요' })).toBeTruthy();
  });

  it('503: Retry-After 를 안내하고, 다시 시도하면 정상 응답을 보여 준다', async () => {
    const fetchMock = mockFetch(
      { status: 503, body: unavailableProblem, headers: { 'retry-after': '10' } },
      { status: 200, body: personFixture },
    );
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: '인물 정보를 잠시 불러올 수 없어요' })).toBeTruthy();
    expect(screen.getByText(/10초 뒤에 다시 시도해 주세요/)).toBeTruthy();
    // 503 은 자동으로 다시 보내지 않는다.
    expect(fetchMock).toHaveBeenCalledTimes(1);

    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));

    expect(await screen.findByRole('heading', { level: 1, name: '한서윤' })).toBeTruthy();
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('503: Retry-After 가 없으면 기다릴 시간 없이 안내한다', async () => {
    const fetchMock = mockFetch({ status: 503, body: unavailableProblem });
    renderRoute(PATH);

    expect(await screen.findByText(/TMDB\)가 응답하지 않고 있어요\. 잠시 뒤에 다시 시도해 주세요\./)).toBeTruthy();
    expect(screen.queryByText(/초 뒤에/)).toBeNull();
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('그 밖의 오류: 한 번 자동으로 다시 시도한 뒤 서버가 준 안내 문구와 재시도 버튼을 보여 준다', async () => {
    const fetchMock = mockFetch({ status: 500, body: internalProblem });
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: '인물 정보를 불러오지 못했어요' })).toBeTruthy();
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(screen.getByText(internalProblem.detail ?? '')).toBeTruthy();
    expect(screen.getByRole('button', { name: '다시 시도' })).toBeTruthy();
  });

  it('502 EXTERNAL_ERROR: 인물이 없다고 하지 않고, 서버 안내 문구와 재시도 버튼을 보여 준다', async () => {
    const fetchMock = mockFetch({ status: 502, body: externalErrorProblem });
    renderRoute(PATH);

    expect(await screen.findByRole('heading', { level: 1, name: '인물 정보를 불러오지 못했어요' })).toBeTruthy();
    expect(screen.queryByText('인물을 찾을 수 없어요')).toBeNull();
    expect(screen.getByText(externalErrorProblem.detail ?? '')).toBeTruthy();
    expect(screen.getByRole('button', { name: '다시 시도' })).toBeTruthy();
    // EXTERNAL_ERROR 는 다시 보내도 같으므로 자동으로 다시 시도하지 않는다.
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it('네트워크 오류: 연결 확인을 안내한다', async () => {
    const fetchMock = mockFetch({ networkError: true });
    renderRoute(PATH);

    expect(await screen.findByText(/네트워크에 연결되어 있는지 확인/)).toBeTruthy();
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it('숫자가 아닌 ID 는 요청하지 않고 404 로 보여 준다', () => {
    const fetchMock = mockFetch({ status: 200, body: personFixture });
    renderRoute('/person/abc');

    expect(screen.getByRole('heading', { level: 1, name: '인물을 찾을 수 없어요' })).toBeTruthy();
    expect(fetchMock).not.toHaveBeenCalled();
  });
});
