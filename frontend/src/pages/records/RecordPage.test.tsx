import { act, createEvent, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { getGetMovieQueryKey } from '../../api/generated/content/content';
import { getGetHomeRecentRecordsQueryKey, getGetHomeTopRatingsQueryKey } from '../../api/generated/home/home';
import type { RecordResponse } from '../../api/generated/model';
import { currentUserQueryKey } from '../../auth/session';
import { clickAndCheckPrevented } from '../../test/clickLink';
import { recordFixture, recordPage, recordSummary } from '../../test/fixtures';
import { jsonResponse, mockAuthApi, noContentResponse, problemResponse, userFixture, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { DELETE_MESSAGES } from './DeleteRecordDialog';

const ID = recordFixture.id;
const PATH = `/records/${String(ID)}`;
const DETAIL = `GET /api/records/${String(ID)}`;
const DELETE = `DELETE /api/records/${String(ID)}`;

function mockDetail(record: Partial<RecordResponse> = {}, options: Parameters<typeof mockAuthApi>[0] = {}) {
  return mockAuthApi({
    ...options,
    routes: {
      [DETAIL]: () => jsonResponse({ ...recordFixture, ...record }),
      'GET /api/records': () => jsonResponse(recordPage([recordSummary({ id: 7, title: '남은 기록' })])),
      ...options.routes,
    },
  });
}

describe('RecordPage 상세', () => {
  it('응답의 모든 항목을 보인다', async () => {
    mockDetail();
    renderRoute(PATH);
    expect(await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' })).toBeTruthy();
    const facts = screen.getAllByRole('term').map((term) => [term.textContent, term.nextElementSibling?.textContent]);
    expect(facts).toEqual([
      ['감상일', '2026년 12월 9일'],
      ['작성자', '영사기사'],
      ['몰입감', '좋음'],
      ['스토리', '납득됨'],
      ['내 취향', '맞음'],
    ]);
    expect(screen.getByText('4.5', { exact: false }).textContent).toContain('별점 4.5');
    expect(screen.getByText('슬픔')).toBeTruthy();
    expect(screen.getByText('여운')).toBeTruthy();
    expect(screen.getByRole('heading', { name: '한줄평' }).nextElementSibling?.textContent).toBe(recordFixture.oneLiner);
    expect(screen.getByRole('heading', { name: '좋았던 점' }).nextElementSibling?.textContent).toBe(recordFixture.goodPoints);
    expect(screen.getByRole('heading', { name: '아쉬웠던 점' }).nextElementSibling?.textContent).toBe(recordFixture.badPoints);
    expect(document.querySelector('article img')?.getAttribute('src')).toBe(recordFixture.thumbnailUrl);
    const content = screen.getByRole('link', { name: '작품 상세 보기' });
    expect(content.getAttribute('href')).toBe('/movie/9300001');
    expect(document.title).toBe('겨울의 영사기사 감상평 — 무라벨');
    expect(document.querySelector('meta[name="robots"]')).toBeNull();
  });

  it('값이 없는 항목은 — 로 채우지 않고 생략한다', async () => {
    mockDetail({ oneLiner: null, goodPoints: null, badPoints: null, content: null, thumbnailUrl: null });
    renderRoute(PATH);
    await screen.findByRole('heading', { level: 1 });
    expect(screen.queryByRole('heading', { level: 2 })).toBeNull();
    expect(screen.queryByText('—')).toBeNull();
    expect(screen.queryByRole('link', { name: '작품 상세 보기' })).toBeNull();
    expect(document.querySelector('article img')).toBeNull();
  });

  it('사용자가 쓴 글은 텍스트로만 그린다', async () => {
    const evil = '<script>alert(1)</script>\n둘째 줄 &amp; "따옴표"';
    mockDetail({ title: evil, oneLiner: evil, goodPoints: 'ㅋ'.repeat(1000) });
    renderRoute(PATH);
    const heading = await screen.findByRole('heading', { name: '한줄평' });
    expect(heading.nextElementSibling?.textContent).toBe(evil);
    expect(heading.nextElementSibling?.children).toHaveLength(0);
    expect(document.querySelector('article script')).toBeNull();
  });

  it('editable 이 아니면 수정·삭제가 없다(로그인한 사용자와 닉네임이 같아도)', async () => {
    mockDetail({ editable: false, nickname: userFixture.nickname }, { user: userFixture });
    renderRoute(PATH);
    await screen.findByRole('heading', { level: 1 });
    expect(screen.queryByRole('link', { name: '수정' })).toBeNull();
    expect(screen.queryByRole('button', { name: '삭제' })).toBeNull();
  });

  it('editable 이면 수정(서버 렌더링 화면이라 일반 링크)과 삭제가 있다', async () => {
    mockDetail({ editable: true }, { user: userFixture });
    renderRoute(PATH);
    const edit = await screen.findByRole('link', { name: '수정' });
    expect(edit.getAttribute('href')).toBe(`${PATH}/edit`);
    expect(clickAndCheckPrevented(edit)).toBe(false);
    expect(screen.getByRole('button', { name: '삭제' })).toBeTruthy();
  });
});

describe('RecordPage 로그인 확인 순서', () => {
  it('만료된 토큰을 재발급받은 뒤에 기록을 조회해 editable 이 맞게 온다', async () => {
    let rotated = false;
    const api = mockDetail({}, {
      routes: {
        'GET /api/me': () => (rotated ? jsonResponse(userFixture) : problemResponse(401, 'UNAUTHENTICATED')),
        'POST /api/auth/refresh': () => {
          rotated = true;
          return noContentResponse();
        },
        // 서버처럼 토큰이 만료된 조회에는 401 이 아니라 editable=false 를 준다.
        [DETAIL]: () => jsonResponse({ ...recordFixture, editable: rotated }),
      },
    });
    renderRoute(PATH);
    expect(await screen.findByRole('button', { name: '삭제' })).toBeTruthy();
    expect(api.keys()).toEqual(['GET /api/me', 'GET /api/auth/csrf', 'POST /api/auth/refresh', 'GET /api/me', DETAIL]);
  });

  it('로그인 확인이 실패해도 상세를 보인다', async () => {
    mockDetail({}, { routes: { 'GET /api/me': () => problemResponse(500, 'INTERNAL_ERROR') } });
    renderRoute(PATH);
    expect(await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' })).toBeTruthy();
  });

  it('로그인 상태가 바뀌면 다시 조회한다', async () => {
    let editable = true;
    mockDetail({}, { user: userFixture, routes: { [DETAIL]: () => jsonResponse({ ...recordFixture, editable }) } });
    const { queryClient } = renderRoute(PATH);
    await screen.findByRole('button', { name: '삭제' });
    editable = false;
    act(() => {
      queryClient.setQueryData(currentUserQueryKey, null);
    });
    await waitFor(() => {
      expect(screen.queryByRole('button', { name: '삭제' })).toBeNull();
    });
    expect(await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' })).toBeTruthy();
  });
});

describe('RecordPage 없는 기록·오류', () => {
  it.each(['abc', '0', '1.5', '99999999999999999'])('숫자 id 가 아닌 /records/%s 는 API 를 부르지 않고 404 화면이다', async (id) => {
    const api = mockAuthApi();
    renderRoute(`/records/${id}`);
    expect(await screen.findByRole('heading', { name: '감상평을 찾을 수 없어요' })).toBeTruthy();
    expect(document.querySelector('meta[name="robots"]')?.getAttribute('content')).toBe('noindex');
    expect(api.keys().some((key) => key.includes('/api/records'))).toBe(false);
  });

  it('없는 기록(RECORD_NOT_FOUND)은 404 화면과 noindex', async () => {
    mockDetail({}, { routes: { [DETAIL]: () => problemResponse(404, 'RECORD_NOT_FOUND') } });
    renderRoute(PATH);
    expect(await screen.findByRole('heading', { name: '감상평을 찾을 수 없어요' })).toBeTruthy();
    expect(document.querySelector('meta[name="robots"]')?.getAttribute('content')).toBe('noindex');
    expect(screen.getByRole('link', { name: '감상평 목록 보기' }).getAttribute('href')).toBe('/records');
  });

  it('그 밖의 오류는 다시 시도할 수 있다', async () => {
    let fail = true;
    mockDetail({}, {
      routes: {
        [DETAIL]: () => (fail ? Promise.reject<Response>(new TypeError('Failed to fetch')) : jsonResponse(recordFixture)),
      },
    });
    renderRoute(PATH);
    expect(await screen.findByText('네트워크에 연결되어 있는지 확인한 뒤 다시 시도해 주세요.')).toBeTruthy();
    fail = false;
    fireEvent.click(screen.getByRole('button', { name: '다시 시도' }));
    expect(await screen.findByRole('heading', { level: 1, name: '겨울의 영사기사' })).toBeTruthy();
  });
});

describe('RecordPage 삭제', () => {
  async function openDialog(reply: Route, routes: Record<string, Route> = {}) {
    const api = mockDetail({ editable: true }, { user: userFixture, routes: { [DELETE]: reply, ...routes } });
    const view = renderRoute({ pathname: PATH, state: { listSearch: '?page=1&sort=rating' } });
    const trigger = await screen.findByRole('button', { name: '삭제' });
    fireEvent.click(trigger);
    const dialog = screen.getByRole('alertdialog', { name: '감상평을 삭제할까요?' });
    return { ...view, api, trigger, dialog };
  }

  function confirm(dialog: HTMLElement) {
    fireEvent.click(within(dialog).getByRole('button', { name: '삭제' }));
  }

  it('무엇을 지우는지와 되돌릴 수 없음을 알리고, 첫 포커스는 취소다. 취소하면 삭제 버튼으로 포커스가 돌아간다', async () => {
    const { api, dialog, trigger } = await openDialog(() => noContentResponse());
    const description = document.getElementById(dialog.getAttribute('aria-describedby') ?? '');
    expect(description?.textContent).toContain('겨울의 영사기사');
    expect(description?.textContent).toContain('삭제하면 되돌릴 수 없어요.');
    const cancel = within(dialog).getByRole('button', { name: '취소' });
    expect(document.activeElement).toBe(cancel);

    fireEvent.click(cancel);
    await waitFor(() => {
      expect(screen.queryByRole('alertdialog')).toBeNull();
    });
    expect(document.activeElement).toBe(trigger);
    expect(api.keys()).not.toContain(DELETE);
  });

  it('Esc(cancel 이벤트)로 닫히고 포커스가 돌아간다', async () => {
    const { dialog, trigger } = await openDialog(() => noContentResponse());
    fireEvent(dialog, createEvent('cancel', dialog, { cancelable: true }));
    await waitFor(() => {
      expect(screen.queryByRole('alertdialog')).toBeNull();
    });
    expect(document.activeElement).toBe(trigger);
  });

  it('성공하면 보던 조건의 목록으로 상세를 바꿔 놓고, 안내와 캐시 무효화를 한다', async () => {
    const { api, dialog, router, queryClient } = await openDialog(() => noContentResponse());
    const keys = [getGetHomeRecentRecordsQueryKey(), getGetHomeTopRatingsQueryKey(), getGetMovieQueryKey(9_300_001)];
    for (const key of keys) queryClient.setQueryData(key, []);
    const historyAction = () => router.state.historyAction;

    confirm(dialog);
    expect(await screen.findByText('남은 기록')).toBeTruthy();
    expect(router.state.location.pathname + router.state.location.search).toBe('/records?page=1&sort=rating');
    expect(historyAction()).toBe('REPLACE');
    expect(screen.getByText('감상평을 삭제했어요', { selector: 'p *' })).toBeTruthy();
    expect(screen.queryByRole('alertdialog')).toBeNull();
    for (const key of keys) expect(queryClient.getQueryState(key)?.isInvalidated, key[0]).toBe(true);
    expect(queryClient.getQueriesData({ queryKey: [`/api/records/${String(ID)}`] })).toEqual([]);
    // 지운 기록을 다시 조회하지 않는다.
    expect(api.keys().filter((key) => key === DETAIL)).toHaveLength(1);
    const sent = api.calls.find((call) => call.key === DELETE);
    expect(new Headers(sent?.init.headers).get('X-XSRF-TOKEN')).toBe('test-csrf');
  });

  it('요청 중에는 두 번 보내지 않고 닫히지 않는다', async () => {
    let finish: (response: Response) => void = () => undefined;
    const { api, dialog } = await openDialog(() => new Promise<Response>((resolve) => { finish = resolve; }));
    const button = within(dialog).getByRole('button', { name: '삭제' });
    act(() => {
      button.click();
      button.click();
      // 비활성으로 다시 그려지기 전의 Esc 도 막는다.
      fireEvent(dialog, createEvent('cancel', dialog, { cancelable: true }));
    });
    await waitFor(() => {
      expect(button.hasAttribute('disabled')).toBe(true);
    });
    fireEvent(dialog, createEvent('cancel', dialog, { cancelable: true }));
    expect(screen.getByRole('alertdialog')).toBe(dialog);
    // 브라우저가 거듭 누른 Esc 로 창을 닫아 버려도 요청 중이면 다시 연다.
    act(() => {
      (dialog as HTMLDialogElement).close();
    });
    expect((dialog as HTMLDialogElement).open).toBe(true);
    await waitFor(() => {
      expect(api.keys()).toContain(DELETE);
    });
    finish(noContentResponse());
    expect(await screen.findByText('남은 기록')).toBeTruthy();
    expect(api.keys().filter((key) => key === DELETE)).toHaveLength(1);
  });

  it('로그인이 만료됐으면(재발급도 실패) 이 화면으로 돌아오는 로그인 링크를 준다', async () => {
    const { dialog } = await openDialog(() => problemResponse(401, 'UNAUTHENTICATED'));
    confirm(dialog);
    expect(await within(dialog).findByText(DELETE_MESSAGES.loginExpired, { selector: 'p *' })).toBeTruthy();
    const login = within(dialog).getByRole('link', { name: '로그인하기' });
    expect(login.getAttribute('href')).toBe(`/auth/login?next=${encodeURIComponent(PATH)}`);
    expect(within(dialog).queryByRole('button', { name: '삭제' })).toBeNull();
    await waitFor(() => {
      expect(within(dialog).getByRole('alert').textContent).toBe(DELETE_MESSAGES.loginExpired);
    });
  });

  it('권한이 없으면(403) 알리고 닫기만 남긴다. 상세를 다시 받아 버튼도 거두고, 닫으면 본문으로 포커스를 보낸다', async () => {
    let editable = true;
    const { dialog } = await openDialog(
      () => {
        editable = false;
        return problemResponse(403, 'RECORD_FORBIDDEN');
      },
      { [DETAIL]: () => jsonResponse({ ...recordFixture, editable }) },
    );
    confirm(dialog);
    expect(await within(dialog).findByText(DELETE_MESSAGES.forbidden, { selector: 'p *' })).toBeTruthy();
    await waitFor(() => {
      expect(screen.queryByRole('link', { name: '수정' })).toBeNull();
    });
    const close = within(dialog).getByRole('button', { name: '닫기' });
    expect(document.activeElement).toBe(close);
    fireEvent.click(close);
    await waitFor(() => {
      expect(document.activeElement).toBe(document.getElementById('main'));
    });
  });

  it('CSRF 실패가 되풀이되면(403 CSRF_INVALID) 새로고침을 안내한다', async () => {
    const { dialog } = await openDialog(() => problemResponse(403, 'CSRF_INVALID'));
    confirm(dialog);
    expect(await within(dialog).findByText(DELETE_MESSAGES.rejected, { selector: 'p *' })).toBeTruthy();
  });

  it('이미 지워진 기록(404)이면 목록으로 보내고 그렇게 알린다', async () => {
    const { dialog, router } = await openDialog(() => problemResponse(404, 'RECORD_NOT_FOUND'));
    confirm(dialog);
    expect(await screen.findByText('이미 지워진 감상평이에요', { selector: 'p *' })).toBeTruthy();
    expect(router.state.location.pathname).toBe('/records');
    expect(router.state.historyAction).toBe('REPLACE');
  });

  it.each([
    ['네트워크 오류', () => Promise.reject<Response>(new TypeError('Failed to fetch')), DELETE_MESSAGES.network],
    ['서버 오류', () => problemResponse(500, 'INTERNAL_ERROR'), DELETE_MESSAGES.failed],
  ])('%s면 창을 둔 채 안내하고 다시 시도할 수 있다', async (_name, failure, message) => {
    let fail = true;
    const { dialog } = await openDialog(() => (fail ? failure() : noContentResponse()));
    confirm(dialog);
    expect(await within(dialog).findByText(message, { selector: 'p *' })).toBeTruthy();
    fail = false;
    fireEvent.click(within(dialog).getByRole('button', { name: '다시 시도' }));
    expect(await screen.findByText('남은 기록')).toBeTruthy();
  });
});
