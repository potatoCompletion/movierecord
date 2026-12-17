import { act, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { getGetMovieQueryKey, getGetMovieRatingsQueryKey } from '../../api/generated/content/content';
import { getGetHomeRecentRecordsQueryKey } from '../../api/generated/home/home';
import type { NicknameAvailability } from '../../api/generated/model';
import { getGetRecordQueryKey, getListRecordsQueryKey } from '../../api/generated/records/records';
import { currentUserQueryKey } from '../../auth/session';
import { adminFixture, jsonResponse, mockAuthApi, problemResponse, userFixture, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import { PROFILE_MESSAGES } from './profileMessages';

const CHECK = 'GET /api/me/nickname-availability';
const SAVE = 'PATCH /api/me/nickname';
const OK: NicknameAvailability = { available: true, reason: 'OK', message: '사용 가능한 닉네임입니다.' };
const TAKEN: NicknameAvailability = { available: false, reason: 'TAKEN', message: '이미 사용 중인 닉네임입니다.' };

const saveOk: Route = (init) =>
  jsonResponse({ ...userFixture, nickname: (JSON.parse(init.body as string) as { nickname: string }).nickname });

async function openProfile(routes: Record<string, Route> = {}, path = '/my-page/profile') {
  const api = mockAuthApi({ user: userFixture, routes: { [CHECK]: () => jsonResponse(OK), [SAVE]: saveOk, ...routes } });
  const view = renderRoute(path);
  const input = await screen.findByLabelText<HTMLInputElement>('새 닉네임');
  return { api, input, ...view };
}

const type = (input: HTMLInputElement, value: string) => fireEvent.change(input, { target: { value } });
const clickCheck = () => fireEvent.click(screen.getByRole('button', { name: '중복 확인' }));
const clickSave = () => fireEvent.click(screen.getByRole('button', { name: '저장' }));
const visible = { selector: 'p, p *, li' };

function describedText(input: HTMLInputElement): string {
  return document.getElementById(input.getAttribute('aria-describedby') ?? '')?.textContent ?? '';
}

describe('ProfilePage 중복 확인', () => {
  it('현재 닉네임을 보이고, 확인 결과를 입력란에 연결해 알린다', async () => {
    const { api, input } = await openProfile();
    expect(screen.getByRole('term').nextElementSibling?.textContent).toBe('영사기사');
    expect(document.title).toBe('내 정보 수정 — 무라벨');
    type(input, '  새이름_01 ');
    clickCheck();
    await waitFor(() => {
      expect(describedText(input)).toBe(OK.message);
    });
    expect(new URLSearchParams(api.calls.find((call) => call.key === CHECK)?.search).get('nickname')).toBe('새이름_01');
    await waitFor(() => {
      expect(screen.getAllByRole('status').map((region) => region.textContent)).toContain(OK.message);
    });
    expect(input.getAttribute('aria-invalid')).toBeNull();
  });

  it('쓸 수 없는 닉네임이면 필드 오류로 보이고, 입력을 바꾸면 지운다', async () => {
    const { input } = await openProfile({ [CHECK]: () => jsonResponse(TAKEN) });
    type(input, '관리인');
    clickCheck();
    await waitFor(() => {
      expect(describedText(input)).toBe(TAKEN.message);
    });
    expect(input.getAttribute('aria-invalid')).toBe('true');
    type(input, '관리인2');
    expect(describedText(input)).not.toContain(TAKEN.message);
    expect(input.getAttribute('aria-invalid')).toBeNull();
  });

  it('비어 있으면 요청하지 않고 입력하라고 알린다', async () => {
    const { api, input } = await openProfile();
    type(input, '   ');
    clickCheck();
    expect(describedText(input)).toBe('닉네임을 입력해주세요.');
    expect(api.keys()).not.toContain(CHECK);
  });

  it('늦게 온 이전 응답이 새 입력의 결과처럼 보이지 않는다', async () => {
    const answers: Record<string, (body: NicknameAvailability) => void> = {};
    const { input } = await openProfile({
      [CHECK]: (_init, url) =>
        new Promise<Response>((resolve) => {
          answers[url.searchParams.get('nickname') ?? ''] = (body) => {
            resolve(jsonResponse(body));
          };
        }),
    });
    type(input, '첫번째');
    clickCheck();
    await waitFor(() => {
      expect(answers['첫번째']).toBeTruthy();
    });
    // 바꾸기만 하고 확인하지 않은 동안 이전 응답이 와도 보이지 않는다.
    type(input, '두번째');
    clickCheck();
    await waitFor(() => {
      expect(answers['두번째']).toBeTruthy();
    });
    await act(async () => {
      answers['두번째']?.(OK);
      await Promise.resolve();
    });
    await waitFor(() => {
      expect(describedText(input)).toBe(OK.message);
    });
    await act(async () => {
      answers['첫번째']?.(TAKEN);
      await new Promise((resolve) => setTimeout(resolve, 20));
    });
    expect(describedText(input)).toBe(OK.message);
  });

  it('입력을 바꾼 뒤 도착한 응답은 버린다', async () => {
    let answer: (response: Response) => void = () => undefined;
    const { api, input } = await openProfile({ [CHECK]: () => new Promise<Response>((resolve) => { answer = resolve; }) });
    type(input, '첫번째');
    clickCheck();
    await waitFor(() => {
      expect(api.keys()).toContain(CHECK);
    });
    type(input, '두번째');
    await act(async () => {
      answer(jsonResponse(OK));
      await new Promise((resolve) => setTimeout(resolve, 20));
    });
    expect(screen.queryByText(OK.message, visible)).toBeNull();
  });

  it('확인이 실패하면 폼 메시지로 알리고 저장은 할 수 있다', async () => {
    const { api, input } = await openProfile({ [CHECK]: () => problemResponse(500, 'INTERNAL_ERROR') });
    type(input, '새이름');
    clickCheck();
    expect(await screen.findByText(PROFILE_MESSAGES.checkFailed, visible)).toBeTruthy();
    clickSave();
    expect(await screen.findByText(PROFILE_MESSAGES.saved, visible)).toBeTruthy();
    expect(api.keys()).toContain(SAVE);
  });
});

describe('ProfilePage 저장', () => {
  it('중복 확인 없이도 저장되고, 헤더에 바로 반영하고, 닉네임이 실린 응답을 낡은 것으로 표시한다', async () => {
    const { api, input, queryClient } = await openProfile();
    const stale = [
      [...getListRecordsQueryKey({ page: 0 }), { viewer: 1 }],
      [...getGetRecordQueryKey(5), { viewer: 1 }],
      getGetHomeRecentRecordsQueryKey(),
      getGetMovieQueryKey(7),
    ];
    for (const key of [...stale, getGetMovieRatingsQueryKey(7)]) queryClient.setQueryData(key, []);
    type(input, ' 새이름_01 ');
    clickSave();
    expect(await screen.findByText(PROFILE_MESSAGES.saved, visible)).toBeTruthy();

    const sent = api.calls.filter((call) => call.key === SAVE);
    expect(sent).toHaveLength(1);
    expect(JSON.parse(sent[0]?.init.body as string)).toEqual({ nickname: '새이름_01' });
    expect(api.keys()).not.toContain(CHECK);
    expect(within(screen.getByRole('banner')).getByText('새이름_01')).toBeTruthy();
    expect(screen.getByRole('term').nextElementSibling?.textContent).toBe('새이름_01');
    expect(input.value).toBe('');
    // /api/me 를 다시 부르지 않고 응답으로 바꾼다.
    expect(api.keys().filter((key) => key === 'GET /api/me')).toHaveLength(1);
    for (const key of stale) expect(queryClient.getQueryState(key)?.isInvalidated, JSON.stringify(key)).toBe(true);
    expect(queryClient.getQueryState(getGetMovieRatingsQueryKey(7))?.isInvalidated).toBe(false);
    await waitFor(() => {
      expect(screen.getAllByRole('status').map((region) => region.textContent)).toContain(PROFILE_MESSAGES.saved);
    });

    type(input, '또');
    expect(screen.queryByText(PROFILE_MESSAGES.saved, visible)).toBeNull();
  });

  it('400 의 errors[] 는 필드 오류로 보이고 입력란으로 포커스를 옮긴다', async () => {
    const message = '닉네임은 2자 이상 50자 이하로 입력해주세요.';
    const { input } = await openProfile({
      [SAVE]: () => problemResponse(400, 'VALIDATION_FAILED', { errors: [{ field: 'nickname', code: 'Size', message }] }),
    });
    type(input, '가');
    clickSave();
    await waitFor(() => {
      expect(describedText(input)).toBe(message);
    });
    expect(input.getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(input);
    expect(input.value).toBe('가');
  });

  it('409 NICKNAME_TAKEN 은 앞서 사용 가능했더라도 필드 오류다', async () => {
    const { input } = await openProfile({ [SAVE]: () => problemResponse(409, 'NICKNAME_TAKEN') });
    type(input, '새이름');
    clickCheck();
    await waitFor(() => {
      expect(describedText(input)).toBe(OK.message);
    });
    clickSave();
    await waitFor(() => {
      expect(describedText(input)).toBe(PROFILE_MESSAGES.taken);
    });
    expect(screen.queryByText(OK.message, visible)).toBeNull();
  });

  it('401 이면 화면을 옮기지 않고 입력을 둔 채 로그인 링크를 보이고, 다시 로그인하면 그대로 저장된다', async () => {
    let loggedIn = false;
    const { input, router } = await openProfile({
      [SAVE]: (init) => (loggedIn ? saveOk(init, new URL('http://localhost')) : problemResponse(401, 'UNAUTHENTICATED')),
    });
    type(input, '새이름');
    clickSave();
    const login = await screen.findByRole('link', { name: '로그인하기(새 탭)' });
    expect(login.getAttribute('href')).toBe('/auth/login?next=%2Fmy-page%2Fprofile');
    expect(login.getAttribute('target')).toBe('_blank');
    expect(router.state.location.pathname).toBe('/my-page/profile');
    expect(input.value).toBe('새이름');
    expect(input.isConnected).toBe(true);

    loggedIn = true;
    clickSave();
    expect(await screen.findByText(PROFILE_MESSAGES.saved, visible)).toBeTruthy();
    expect(screen.queryByRole('link', { name: '로그인하기(새 탭)' })).toBeNull();
  });

  it('다른 탭에서 다시 로그인했으면 중복 확인만 해도 만료 안내를 거둔다', async () => {
    const { input, queryClient } = await openProfile();
    act(() => {
      queryClient.setQueryData(currentUserQueryKey, null);
    });
    expect(await screen.findByText(PROFILE_MESSAGES.expired, visible)).toBeTruthy();
    type(input, '새이름');
    clickCheck();
    await waitFor(() => {
      expect(describedText(input)).toBe(OK.message);
    });
    expect(screen.queryByText(PROFILE_MESSAGES.expired, visible)).toBeNull();
    expect(input.value).toBe('새이름');
  });

  it('만료된 사이 다른 사용자가 로그인했으면 그 사용자의 닉네임을 바꾸지 않는다', async () => {
    let me = userFixture;
    const { api, input, queryClient } = await openProfile({ 'GET /api/me': () => jsonResponse(me) });
    type(input, '새이름');
    me = adminFixture;
    act(() => {
      queryClient.setQueryData(currentUserQueryKey, null);
    });
    clickSave();
    await waitFor(() => {
      expect(screen.getByRole('term').nextElementSibling?.textContent).toBe(adminFixture.nickname);
    });
    expect(api.keys()).not.toContain(SAVE);
  });

  it.each([
    ['429', () => problemResponse(429, 'RATE_LIMITED'), PROFILE_MESSAGES.rateLimited],
    ['본문 없는 429', () => new Response('<html>', { status: 429 }), PROFILE_MESSAGES.rateLimited],
    ['403', () => problemResponse(403, 'CSRF_INVALID'), PROFILE_MESSAGES.rejected],
    ['500', () => problemResponse(500, 'INTERNAL_ERROR'), PROFILE_MESSAGES.saveFailed],
    ['네트워크 오류', () => Promise.reject<Response>(new TypeError('Failed to fetch')), PROFILE_MESSAGES.network],
  ])('%s 는 폼 메시지로 알리고 입력을 지키며 다시 저장할 수 있다', async (_name, failure, message) => {
    let fail = true;
    const { input } = await openProfile({
      [SAVE]: (init) => (fail ? failure() : saveOk(init, new URL('http://localhost'))),
    });
    type(input, '새이름');
    clickSave();
    expect(await screen.findByText(message, visible)).toBeTruthy();
    await waitFor(() => {
      expect(screen.getAllByRole('alert').map((region) => region.textContent)).toContain(message);
    });
    expect(input.value).toBe('새이름');
    fail = false;
    clickSave();
    expect(await screen.findByText(PROFILE_MESSAGES.saved, visible)).toBeTruthy();
    expect(screen.queryByText(message, visible)).toBeNull();
  });

  it('저장 중에는 다시 보내지 않고 입력을 바꿀 수 없다', async () => {
    let finish: () => void = () => undefined;
    const { api, input } = await openProfile({
      [SAVE]: (init) =>
        new Promise<Response>((resolve) => {
          finish = () => {
            resolve(saveOk(init, new URL('http://localhost')));
          };
        }),
    });
    type(input, '새이름');
    act(() => {
      screen.getByRole('button', { name: '저장' }).click();
      screen.getByRole('button', { name: '저장' }).click();
    });
    await waitFor(() => {
      expect(api.keys()).toContain(SAVE);
    });
    clickSave();
    expect(input.readOnly).toBe(true);
    finish();
    expect(await screen.findByText(PROFILE_MESSAGES.saved, visible)).toBeTruthy();
    expect(api.keys().filter((key) => key === SAVE)).toHaveLength(1);
  });

  it('비어 있으면 보내지 않고 입력란으로 포커스를 옮긴다', async () => {
    const { api, input } = await openProfile();
    clickSave();
    expect(describedText(input)).toBe('닉네임을 입력해주세요.');
    await waitFor(() => {
      expect(document.activeElement).toBe(input);
    });
    expect(api.keys()).not.toContain(SAVE);
  });
});

describe('ProfilePage ?success', () => {
  it('서버 렌더링 폼이 저장한 뒤의 리다이렉트로 열리면 같은 안내를 한 번 보인다', async () => {
    const { router } = await openProfile({}, '/my-page/profile?success');
    expect(screen.getByText(PROFILE_MESSAGES.saved, visible)).toBeTruthy();
    await waitFor(() => {
      expect(router.state.location.search).toBe('');
    });
    expect(screen.getByText(PROFILE_MESSAGES.saved, visible)).toBeTruthy();
  });

  it('쿼리가 없으면 안내가 없다', async () => {
    await openProfile();
    expect(screen.queryByText(PROFILE_MESSAGES.saved, visible)).toBeNull();
  });
});
