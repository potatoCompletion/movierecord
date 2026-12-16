import { act, createEvent, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { getGetMovieQueryKey, getGetTvQueryKey } from '../../api/generated/content/content';
import { getGetHomeRecentRecordsQueryKey, getGetHomeTopRatingsQueryKey } from '../../api/generated/home/home';
import type { RecordRequest, RecordResponse } from '../../api/generated/model';
import { getListRecordsQueryKey } from '../../api/generated/records/records';
import { currentUserQueryKey } from '../../auth/session';
import { DRAFT_KEY_PREFIX, readDraft, writeDraft } from '../../lib/draftStorage';
import { browserNavigation } from '../../lib/navigation';
import { adminFixture, jsonResponse, mockAuthApi, noContentResponse, problemResponse, userFixture, type Route } from '../../test/mockApi';
import { recordFixture, recordPage, titleResultsFixture } from '../../test/fixtures';
import { renderRoute } from '../../test/renderRoute';
import { FIELD_MESSAGES, newRecordValues, todayOnDevice, valuesFromRecord, type RecordFormValues } from './form/formValues';
import { LEGACY_LINK_MESSAGE } from './form/RecordForm';
import { SAVE_MESSAGES } from './form/saveFailure';

const ID = recordFixture.id;
const DETAIL_PATH = `/records/${String(ID)}`;
const EDIT_PATH = `${DETAIL_PATH}/edit`;
const DETAIL = `GET /api/records/${String(ID)}`;
const UPDATE = `PUT /api/records/${String(ID)}`;
const CREATE = 'POST /api/records';
const TITLES = 'GET /api/search/titles';
const NEW_SLOT = { userId: userFixture.id, recordId: null };
const EDIT_SLOT = { userId: userFixture.id, recordId: ID };
const editable: RecordResponse = { ...recordFixture, editable: true };
const BLANK = newRecordValues(new URLSearchParams());

function mockForm(routes: Record<string, Route> = {}, user: typeof userFixture | null = userFixture) {
  return mockAuthApi({
    user,
    routes: {
      [DETAIL]: () => jsonResponse(editable),
      [CREATE]: () => jsonResponse(editable, 201),
      [UPDATE]: () => jsonResponse(editable),
      [TITLES]: () => jsonResponse(titleResultsFixture),
      'GET /api/records': () => jsonResponse(recordPage([])),
      ...routes,
    },
  });
}

type Api = ReturnType<typeof mockForm>;

function bodyOf(api: Api, key: string): RecordRequest {
  const call = api.calls.find((candidate) => candidate.key === key);
  if (!call) throw new Error(`${key} 요청이 없습니다`);
  return JSON.parse(call.init.body as string) as RecordRequest;
}

function count(api: Api, key: string): number {
  return api.keys().filter((candidate) => candidate === key).length;
}

const titleInput = () => screen.findByRole('combobox', { name: '어떤 작품을 봤나요?' });
const rating = () => screen.getByRole('slider', { name: '별점을 준다면?' });
const submit = () => screen.getByRole('button', { name: /저장$/ });

function type(element: HTMLElement, value: string) {
  fireEvent.change(element, { target: { value } });
}

function check(name: string, group?: string) {
  const scope = group ? within(screen.getByRole('radiogroup', { name: group })) : screen;
  fireEvent.click(scope.getByRole(group ? 'radio' : 'checkbox', { name }));
}

/** 제목을 뺀 필수 항목을 채운다. */
function fillChoices() {
  type(rating(), '4.5');
  check('여운');
  check('좋음', '몰입감');
  check('납득됨', '스토리');
  check('맞음', '내 취향');
}

async function fillRequired(title = '직접 적은 제목') {
  type(await titleInput(), title);
  fillChoices();
}

function storeDraft(slot: typeof NEW_SLOT | typeof EDIT_SLOT, values: Partial<RecordFormValues>, base = BLANK) {
  writeDraft(slot, { ...base, ...values }, Date.now());
}

afterEach(() => {
  vi.useRealTimers();
});

describe('작성: 접근 조건', () => {
  it('비로그인이면 쿼리를 유지한 주소를 next 로 붙여 로그인 화면으로 보낸다', async () => {
    mockForm({}, null);
    const { router } = renderRoute('/records/new?tmdbId=1&mediaType=movie&title=%ED%86%B0%20%26');
    await waitFor(() => {
      expect(router.state.location.pathname).toBe('/auth/login');
    });
    expect(new URLSearchParams(router.state.location.search).get('next')).toBe(
      '/records/new?tmdbId=1&mediaType=movie&title=%ED%86%B0%20%26',
    );
  });

  it('로그인 확인이 끝나기 전에는 폼도 로그인 화면도 보이지 않는다', async () => {
    let answer: (response: Response) => void = () => undefined;
    mockForm({ 'GET /api/me': () => new Promise((resolve) => (answer = resolve)) });
    const { router } = renderRoute('/records/new');
    expect(await screen.findByText('감상평 작성 화면을 불러오는 중이에요')).toBeTruthy();
    expect(screen.queryByRole('combobox')).toBeNull();
    expect(router.state.location.pathname).toBe('/records/new');
    await act(async () => {
      answer(jsonResponse(userFixture));
      await Promise.resolve();
    });
    expect(await titleInput()).toBeTruthy();
  });

  it('로그인 확인이 실패하면 로그인으로 보내지 않고 다시 시도하게 한다', async () => {
    let healthy = false;
    mockForm({ 'GET /api/me': () => (healthy ? jsonResponse(userFixture) : Promise.reject(new TypeError('Failed to fetch'))) });
    const { router } = renderRoute('/records/new');
    const retry = await screen.findByRole('button', { name: '다시 시도' });
    expect(router.state.location.pathname).toBe('/records/new');
    healthy = true;
    fireEvent.click(retry);
    expect(await titleInput()).toBeTruthy();
  });
});

describe('작성: 입력', () => {
  it('제목만 적어 저장하고, 저장한 기록의 상세로 바꿔치기하며 안내는 한 번만 보인다', async () => {
    const api = mockForm();
    const { router } = renderRoute('/records/new');
    await fillRequired();
    fireEvent.click(submit());
    expect(await screen.findByRole('heading', { level: 1, name: editable.title })).toBeTruthy();
    expect(bodyOf(api, CREATE)).toEqual({
      title: '직접 적은 제목',
      watchedDate: todayOnDevice(),
      rating: 4.5,
      emotions: ['LINGERING'],
      immersion: 'GOOD',
      story: 'CONVINCING',
      taste: 'MATCH',
      oneLiner: null,
      goodPoints: null,
      badPoints: null,
    });
    expect(router.state.location.pathname).toBe(DETAIL_PATH);
    expect(router.state.historyAction).toBe('REPLACE');
    expect(screen.getAllByText('감상평을 저장했어요').length).toBeGreaterThan(0);
    await waitFor(() => {
      expect(screen.getAllByRole('status').some((region) => region.textContent === '감상평을 저장했어요')).toBe(true);
    });
    await waitFor(() => {
      expect(router.state.location.state).toBeNull();
    });
    // 저장 응답으로 상세를 채우므로 다시 받지 않는다.
    expect(count(api, DETAIL)).toBe(0);
    expect(readDraft(NEW_SLOT)).toBeNull();
  });

  it('별점은 화살표로 0.5씩 바꾸고, 고르기 전에는 선택 안 함이다', async () => {
    mockForm();
    renderRoute('/records/new');
    await titleInput();
    const slider = rating();
    expect(slider.getAttribute('aria-valuetext')).toBe('선택 안 함');
    fireEvent.keyDown(slider, { key: 'ArrowLeft' });
    expect(slider.getAttribute('aria-valuetext')).toBe('선택 안 함');
    fireEvent.keyDown(slider, { key: 'ArrowRight' });
    expect(slider.getAttribute('aria-valuetext')).toBe('0.5점');
    fireEvent.keyDown(slider, { key: 'ArrowDown' });
    expect(slider.getAttribute('aria-valuetext')).toBe('0.5점');
    for (let i = 0; i < 8; i += 1) fireEvent.keyDown(slider, { key: 'ArrowUp' });
    expect(slider.getAttribute('aria-valuetext')).toBe('4.5점');
    for (let i = 0; i < 3; i += 1) fireEvent.keyDown(slider, { key: 'ArrowRight' });
    expect(slider.getAttribute('aria-valuetext')).toBe('5.0점');
  });

  it('별을 누른 자리까지 0.5 단위로 채운다', async () => {
    mockForm();
    renderRoute('/records/new');
    await titleInput();
    const stars = rating().parentElement;
    if (!stars) throw new Error('별이 없습니다');
    vi.spyOn(stars, 'getBoundingClientRect').mockReturnValue(new DOMRect(100, 0, 240, 48));
    for (const [clientX, text] of [[101, '0.5점'], [130, '1.0점'], [292, '4.0점'], [293, '4.5점'], [340, '5.0점']] as const) {
      fireEvent.click(stars, { clientX });
      expect(rating().getAttribute('aria-valuetext')).toBe(text);
    }
  });

  it('감정 "없음"은 다른 감정과 함께 고를 수 없다', async () => {
    mockForm();
    renderRoute('/records/new');
    await titleInput();
    const checked = () => screen.getAllByRole<HTMLInputElement>('checkbox').filter((box) => box.checked).map((box) => box.value);
    check('여운');
    check('웃김');
    expect(checked()).toEqual(['FUNNY', 'LINGERING']);
    check('없음');
    expect(checked()).toEqual(['NONE']);
    check('슬픔');
    expect(checked()).toEqual(['SAD']);
  });

  it('미리보기의 종이색은 enum 순서의 첫 감정이고, 미리보기는 보조 기술에 숨긴다', async () => {
    mockForm();
    renderRoute('/records/new');
    await titleInput();
    const preview = document.querySelector('aside');
    expect(preview?.getAttribute('aria-hidden')).toBe('true');
    check('공포');
    expect(preview?.querySelector('[data-emotion]')?.getAttribute('data-emotion')).toBe('SCARY');
    check('웃김');
    expect(preview?.querySelector('[data-emotion]')?.getAttribute('data-emotion')).toBe('FUNNY');
  });

  it('비운 채 저장하면 요청하지 않고 첫 오류로 포커스를 옮긴다. 고치면 그 오류만 지운다', async () => {
    const api = mockForm();
    renderRoute('/records/new');
    const input = await titleInput();
    fireEvent.click(submit());
    await waitFor(() => {
      expect(document.activeElement).toBe(input);
    });
    expect(input.getAttribute('aria-invalid')).toBe('true');
    for (const key of ['title', 'rating', 'emotions', 'immersion', 'story', 'taste'] as const) {
      expect(screen.getByText(FIELD_MESSAGES[key])).toBeTruthy();
    }
    type(input, '제목');
    expect(screen.queryByText(FIELD_MESSAGES.title)).toBeNull();
    fireEvent.click(submit());
    await waitFor(() => {
      expect(document.activeElement).toBe(rating());
    });
    expect(count(api, CREATE)).toBe(0);
  });

  it('긴 글은 자르지 않고 글자 수로 알리며, 접힌 글에 오류가 있으면 펼쳐 포커스한다', async () => {
    const api = mockForm();
    renderRoute('/records/new');
    await fillRequired();
    const more = screen.getByRole('button', { name: /더 쓰기/ });
    expect(more.getAttribute('aria-expanded')).toBe('false');
    fireEvent.click(more);
    const good = screen.getByRole('textbox', { name: '좋았던 점' });
    type(good, 'ㅋ'.repeat(1001));
    expect(screen.getByText('1001/1000')).toBeTruthy();
    fireEvent.click(more);
    fireEvent.click(submit());
    await waitFor(() => {
      expect(document.activeElement).toBe(good);
    });
    expect(more.getAttribute('aria-expanded')).toBe('true');
    expect(count(api, CREATE)).toBe(0);
  });

  it('입력란에서 누른 Enter 로 저장하지 않는다', async () => {
    mockForm();
    renderRoute('/records/new');
    await titleInput();
    for (const element of [rating(), screen.getByRole('checkbox', { name: '여운' }), screen.getByLabelText('감상일')]) {
      const event = createEvent.keyDown(element, { key: 'Enter' });
      fireEvent(element, event);
      expect(event.defaultPrevented).toBe(true);
    }
  });
});

describe('작성: 작품 고르기', () => {
  it('화살표로 고르고 Enter 로 정하면 작품 정보를 함께 저장한다', async () => {
    const api = mockForm();
    renderRoute('/records/new');
    const input = await titleInput();
    type(input, '겨울');
    const options = await screen.findAllByRole('option');
    expect(options.map((option) => option.getAttribute('aria-selected'))).toEqual(['false', 'false']);
    expect(input.getAttribute('aria-expanded')).toBe('true');
    expect(input.getAttribute('aria-controls')).toBe(screen.getByRole('listbox').id);
    fireEvent.keyDown(input, { key: 'ArrowUp' });
    expect(input.getAttribute('aria-activedescendant')).toBe(options[1]?.id);
    fireEvent.keyDown(input, { key: 'ArrowDown' });
    expect(input.getAttribute('aria-activedescendant')).toBe(options[0]?.id);
    fireEvent.keyDown(input, { key: 'Enter' });

    const change = await screen.findByRole('button', { name: '다른 작품 고르기' });
    await waitFor(() => {
      expect(document.activeElement).toBe(change);
    });
    expect(document.querySelector('form img')?.getAttribute('src')).toBe('https://image.tmdb.org/t/p/w342/fixture-movie.jpg');
    fillChoices();
    fireEvent.click(submit());
    await screen.findByRole('heading', { level: 1, name: editable.title });
    expect(bodyOf(api, CREATE)).toMatchObject({
      title: '겨울의 영사기사',
      tmdbId: 9_300_001,
      mediaType: 'movie',
      posterPath: '/fixture-movie.jpg',
    });
  });

  it('Esc 는 목록만 닫고, 활성 항목이 없는 Enter 는 아무것도 고르지 않는다', async () => {
    const api = mockForm();
    renderRoute('/records/new');
    const input = await titleInput();
    type(input, '겨울');
    await screen.findByRole('listbox');
    fireEvent.keyDown(input, { key: 'Escape' });
    expect(screen.queryByRole('listbox')).toBeNull();
    expect((input as HTMLInputElement).value).toBe('겨울');
    fireEvent.keyDown(input, { key: 'ArrowDown' });
    await screen.findByRole('listbox');
    fireEvent.keyDown(input, { key: 'Enter' });
    expect(screen.queryByRole('listbox')).toBeNull();
    expect((input as HTMLInputElement).value).toBe('겨울');
    expect(count(api, CREATE)).toBe(0);
  });

  it('한글 조합 중의 Enter 와 화살표는 무시한다(조합이 끝난 뒤 keyCode 229 로 오는 Safari 포함)', async () => {
    mockForm();
    renderRoute('/records/new');
    const input = await titleInput();
    type(input, '겨울');
    await screen.findByRole('listbox');
    fireEvent.keyDown(input, { key: 'ArrowDown', isComposing: true });
    expect(input.getAttribute('aria-activedescendant')).toBeNull();
    fireEvent.keyDown(input, { key: 'ArrowDown' });
    fireEvent.keyDown(input, { key: 'Enter', isComposing: true });
    fireEvent.keyDown(input, { key: 'Enter', keyCode: 229 });
    expect(screen.getByRole('listbox')).toBeTruthy();
    expect(screen.queryByRole('button', { name: '다른 작품 고르기' })).toBeNull();
  });

  it('입력이 멈춘 뒤에만 찾고, 늦게 온 이전 응답이 최신 결과를 덮지 않는다', async () => {
    const pending = new Map<string, (response: Response) => void>();
    const api = mockForm({
      [TITLES]: (_init, url) => new Promise((resolve) => pending.set(url.searchParams.get('q') ?? '', resolve)),
    });
    renderRoute('/records/new');
    const input = await titleInput();
    type(input, '등');
    type(input, '등대');
    await waitFor(() => {
      expect(pending.has('등대')).toBe(true);
    });
    type(input, '겨울');
    await waitFor(() => {
      expect(pending.has('겨울')).toBe(true);
    });
    expect(count(api, TITLES)).toBe(2);
    await act(async () => {
      pending.get('겨울')?.(jsonResponse(titleResultsFixture.slice(0, 1)));
      await Promise.resolve();
    });
    expect((await screen.findByRole('option')).textContent).toContain('겨울의 영사기사');
    await act(async () => {
      pending.get('등대')?.(jsonResponse(titleResultsFixture.slice(1)));
      await new Promise((resolve) => setTimeout(resolve, 20));
    });
    expect(screen.getByRole('option').textContent).toContain('겨울의 영사기사');
  });

  it.each([
    ['결과가 없으면', () => jsonResponse([]), '찾는 작품이 없어요'],
    ['검색이 실패하면', () => problemResponse(503, 'EXTERNAL_UNAVAILABLE'), '작품을 검색하지 못했어요'],
  ])('%s 제목만 저장할 수 있다고 알린다', async (_name, reply, text) => {
    mockForm({ [TITLES]: reply });
    renderRoute('/records/new');
    type(await titleInput(), '없는 작품');
    expect((await screen.findAllByText(new RegExp(text))).length).toBeGreaterThan(0);
    fillChoices();
    fireEvent.click(submit());
    expect(await screen.findByRole('heading', { level: 1, name: editable.title })).toBeTruthy();
  });

  it('고른 뒤 제목을 바꾸면 연결이 풀린 것을 알리고, 되돌릴 수 있다', async () => {
    const api = mockForm();
    renderRoute('/records/new?tmdbId=5&mediaType=movie&title=첫 작품&posterPath=/a.jpg');
    fireEvent.click(await screen.findByRole('button', { name: '다른 작품 고르기' }));
    const input = await titleInput();
    await waitFor(() => {
      expect(document.activeElement).toBe(input);
    });
    type(input, '다른 제목');
    expect(screen.getByText(/「첫 작품」 연결을 풀었어요/)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: '되돌리기' }));
    expect(screen.getByRole('button', { name: '다른 작품 고르기' })).toBeTruthy();
    expect(screen.getByText('첫 작품', { selector: 'form p' })).toBeTruthy();

    fireEvent.click(screen.getByRole('button', { name: '다른 작품 고르기' }));
    type(await titleInput(), '다른 제목');
    fillChoices();
    fireEvent.click(submit());
    await screen.findByRole('heading', { level: 1, name: editable.title });
    expect(bodyOf(api, CREATE)).not.toHaveProperty('tmdbId');
    expect(bodyOf(api, CREATE)).not.toHaveProperty('mediaType');
    expect(bodyOf(api, CREATE).title).toBe('다른 제목');
  });

  it('쿼리의 작품 종류가 틀리면 제목만 채운다', async () => {
    mockForm();
    renderRoute('/records/new?tmdbId=5&mediaType=person&title=한서윤&posterPath=/a.jpg');
    expect(((await titleInput()) as HTMLInputElement).value).toBe('한서윤');
    expect(document.querySelector('form img')).toBeNull();
  });
});

describe('저장 실패', () => {
  it('서버의 errors[] 를 필드에 연결하고 첫 오류로 포커스를 옮긴다', async () => {
    mockForm({
      [CREATE]: () =>
        problemResponse(400, 'VALIDATION_FAILED', {
          errors: [
            { field: 'badPoints', code: 'Size', message: '아쉬웠던 점은 1000자 이하로 입력해주세요.' },
            { field: 'rating', code: 'HalfStep', message: '별점은 0.5점 단위로 선택해주세요.' },
          ],
        }),
    });
    renderRoute('/records/new');
    await fillRequired();
    fireEvent.click(submit());
    expect(await screen.findByText('별점은 0.5점 단위로 선택해주세요.')).toBeTruthy();
    await waitFor(() => {
      expect(document.activeElement).toBe(rating());
    });
    expect(rating().getAttribute('aria-invalid')).toBe('true');
    expect(screen.getByText('아쉬웠던 점은 1000자 이하로 입력해주세요.')).toBeTruthy();
    expect(screen.getByRole('button', { name: /더 쓰기/ }).getAttribute('aria-expanded')).toBe('true');
  });

  it('작품 정보 오류(mediaType)는 작품 고르기에 보인다', async () => {
    const message = '작품 정보가 올바르지 않습니다. 작품을 다시 선택해주세요.';
    mockForm({
      [CREATE]: () => problemResponse(400, 'VALIDATION_FAILED', { errors: [{ field: 'mediaType', code: 'AssertTrue', message }] }),
    });
    renderRoute('/records/new?tmdbId=5&mediaType=movie&title=첫 작품');
    await screen.findByRole('button', { name: '다른 작품 고르기' });
    fillChoices();
    fireEvent.click(submit());
    expect(await screen.findByText(message)).toBeTruthy();
    await waitFor(() => {
      expect(document.activeElement).toBe(screen.getByRole('button', { name: '다른 작품 고르기' }));
    });
  });

  it.each([
    ['errors 없는 400', () => problemResponse(400, 'VALIDATION_FAILED'), SAVE_MESSAGES.invalid],
    ['CSRF 403', () => problemResponse(403, 'CSRF_INVALID'), SAVE_MESSAGES.rejected],
    ['앱이 답한 500', () => problemResponse(500, 'INTERNAL_ERROR'), SAVE_MESSAGES.failed],
    ['429', () => new Response('<html>', { status: 429, headers: { 'content-type': 'text/html' } }), SAVE_MESSAGES.failed],
  ])('%s: 폼 수준 오류를 보이고 입력은 그대로다. 다시 저장할 수 있다', async (_name, reply, message) => {
    let failing = true;
    const api = mockForm({ [CREATE]: () => (failing ? reply() : jsonResponse(editable, 201)) });
    renderRoute('/records/new');
    await fillRequired();
    fireEvent.click(submit());
    expect((await screen.findAllByText(message)).length).toBeGreaterThan(0);
    expect(((await titleInput()) as HTMLInputElement).value).toBe('직접 적은 제목');
    expect(rating().getAttribute('aria-valuetext')).toBe('4.5점');
    const retry = screen.getByRole('button', { name: '다시 저장' });
    await waitFor(() => {
      expect(document.activeElement).toBe(retry);
    });
    const before = count(api, CREATE);
    failing = false;
    fireEvent.click(retry);
    expect(await screen.findByRole('heading', { level: 1, name: editable.title })).toBeTruthy();
    expect(count(api, CREATE)).toBe(before + 1);
  });

  it('두 번 눌러도 한 번만 저장한다', async () => {
    let answer: (response: Response) => void = () => undefined;
    const api = mockForm({ [CREATE]: () => new Promise((resolve) => (answer = resolve)) });
    renderRoute('/records/new');
    await fillRequired();
    const form = submit().closest('form');
    if (!form) throw new Error('폼이 없습니다');
    act(() => {
      fireEvent.submit(form);
      fireEvent.submit(form);
    });
    await waitFor(() => {
      expect(count(api, CREATE)).toBe(1);
    });
    expect((submit() as HTMLButtonElement).disabled).toBe(true);
    fireEvent.submit(form);
    await act(async () => {
      answer(jsonResponse(editable, 201));
      await Promise.resolve();
    });
    await screen.findByRole('heading', { level: 1, name: editable.title });
    expect(count(api, CREATE)).toBe(1);
  });

  it.each([
    ['네트워크 오류', () => Promise.reject(new TypeError('Failed to fetch'))],
    ['프록시의 504', () => new Response('<html>', { status: 504, headers: { 'content-type': 'text/html' } })],
    ['읽을 수 없는 201', () => new Response('{', { status: 201, headers: { 'content-type': 'application/json' } })],
  ])('작성에서 응답을 받지 못하면(%s) 자동으로 되풀이하지 않고 내 감상평에서 확인하게 한다', async (_name, reply) => {
    const api = mockForm({ [CREATE]: reply });
    const { router } = renderRoute('/records/new');
    await fillRequired();
    fireEvent.click(submit());
    expect((await screen.findAllByText(SAVE_MESSAGES.unknown)).length).toBeGreaterThan(0);
    const mine = screen.getByRole('link', { name: /내 감상평 확인하기/ });
    expect(mine.getAttribute('href')).toBe('/records?filter=mine');
    expect(mine.getAttribute('target')).toBe('_blank');
    expect(count(api, CREATE)).toBe(1);
    // 저장된 것을 확인했으면 임시 저장을 지우고 목록으로 간다.
    fireEvent.click(screen.getByRole('button', { name: '이미 저장됐어요' }));
    await waitFor(() => {
      expect(router.state.location.pathname + router.state.location.search).toBe('/records?filter=mine');
    });
    expect(readDraft(NEW_SLOT)).toBeNull();
  });

  it('수정은 되풀이해도 되므로 네트워크 오류에서 바로 다시 시도하게 한다', async () => {
    mockForm({ [UPDATE]: () => Promise.reject(new TypeError('Failed to fetch')) });
    renderRoute(EDIT_PATH);
    await screen.findByRole('button', { name: '다른 작품 고르기' });
    fireEvent.click(submit());
    expect((await screen.findAllByText(SAVE_MESSAGES.network)).length).toBeGreaterThan(0);
    expect(screen.queryByRole('button', { name: '이미 저장됐어요' })).toBeNull();
  });

  it('수정 중 권한이 없어지거나 기록이 지워지면 입력을 두고 할 수 있는 일을 알린다', async () => {
    let code = 'RECORD_FORBIDDEN';
    mockForm({ [UPDATE]: () => problemResponse(code === 'RECORD_FORBIDDEN' ? 403 : 404, code) });
    renderRoute(EDIT_PATH);
    type(await screen.findByRole('textbox', { name: /한 줄로 남긴다면/ }), '고친 한줄평');
    fireEvent.click(submit());
    expect((await screen.findByRole('link', { name: '감상평 보기' })).getAttribute('href')).toBe(DETAIL_PATH);
    code = 'RECORD_NOT_FOUND';
    fireEvent.click(submit());
    expect((await screen.findByRole('link', { name: /새 감상평 쓰기/ })).getAttribute('target')).toBe('_blank');
    expect(screen.getByRole<HTMLTextAreaElement>('textbox', { name: /한 줄로 남긴다면/ }).value).toBe('고친 한줄평');
  });
});

describe('로그인 만료', () => {
  const expiredRoutes = (isExpired: () => boolean): Record<string, Route> => ({
    'GET /api/me': () => (isExpired() ? problemResponse(401, 'UNAUTHENTICATED') : jsonResponse(userFixture)),
    [CREATE]: () => (isExpired() ? problemResponse(401, 'UNAUTHENTICATED') : jsonResponse(editable, 201)),
  });

  it('저장이 401 이면 폼을 두고 임시 저장을 남기며, 돌아오면 이어 쓴다', async () => {
    let expired = false;
    mockForm(expiredRoutes(() => expired));
    const view = renderRoute('/records/new?title=처음 제목');
    await fillRequired();
    expired = true;
    fireEvent.click(submit());
    expect((await screen.findAllByText(SAVE_MESSAGES.expired)).length).toBeGreaterThan(0);
    expect(view.router.state.location.pathname).toBe('/records/new');
    expect(((await titleInput()) as HTMLInputElement).value).toBe('직접 적은 제목');
    const login = screen.getByRole('link', { name: '로그인하기' });
    expect(new URLSearchParams(login.getAttribute('href')?.split('?')[1]).get('next')).toContain('/records/new?title=');
    expect(readDraft(NEW_SLOT)).not.toBeNull();
    view.unmount();

    expired = false;
    renderRoute('/records/new?title=처음 제목');
    expect(await screen.findByRole('heading', { name: '작성 중이던 감상평이 있어요' })).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: '이어서 쓰기' }));
    expect(((await titleInput()) as HTMLInputElement).value).toBe('직접 적은 제목');
    expect(rating().getAttribute('aria-valuetext')).toBe('4.5점');
  });

  it('쓰는 동안 만료되면(제목 검색의 401 등) 로그인 화면으로 옮기지 않고 안내한다', async () => {
    const { queryClient, router } = (mockForm(), renderRoute('/records/new'));
    type(await titleInput(), '쓰던 제목');
    act(() => {
      queryClient.setQueryData(currentUserQueryKey, null);
    });
    expect(await screen.findByText(SAVE_MESSAGES.expired)).toBeTruthy();
    expect(router.state.location.pathname).toBe('/records/new');
    expect(((await titleInput()) as HTMLInputElement).value).toBe('쓰던 제목');
  });

  it('임시 저장을 쓸 수 없으면 새 탭에서 로그인하게 하고, 로그인한 뒤 그대로 저장한다', async () => {
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('full', 'QuotaExceededError');
    });
    let expired = false;
    const api = mockForm(expiredRoutes(() => expired));
    renderRoute('/records/new');
    await fillRequired();
    expired = true;
    fireEvent.click(submit());
    expect((await screen.findAllByText(SAVE_MESSAGES.expiredNotKept)).length).toBeGreaterThan(0);
    expect(screen.getByRole('link', { name: '로그인하기(새 탭)' }).getAttribute('target')).toBe('_blank');
    expired = false;
    fireEvent.click(screen.getByRole('button', { name: '다시 저장' }));
    expect(await screen.findByRole('heading', { level: 1, name: editable.title })).toBeTruthy();
    expect(count(api, CREATE)).toBe(2);
  });

  it('만료된 뒤 다른 사용자가 로그인했으면 그 사용자의 기록으로 저장하지 않는다', async () => {
    let user: typeof userFixture | null = userFixture;
    const api = mockForm({ 'GET /api/me': () => (user ? jsonResponse(user) : problemResponse(401, 'UNAUTHENTICATED')) });
    const { queryClient } = renderRoute('/records/new');
    await fillRequired('첫 사용자의 글');
    act(() => {
      queryClient.setQueryData(currentUserQueryKey, null);
    });
    user = adminFixture;
    fireEvent.click(submit());
    await waitFor(() => {
      expect(screen.queryByDisplayValue('첫 사용자의 글')).toBeNull();
    });
    expect(((await titleInput()) as HTMLInputElement).value).toBe('');
    expect(count(api, CREATE)).toBe(0);
    expect(readDraft(NEW_SLOT)).not.toBeNull();
    expect(readDraft({ userId: adminFixture.id, recordId: null })).toBeNull();
  });
});

describe('수정', () => {
  it('바꾸지 않은 값은 저장해도 그대로다. 수정 안내와 목록 조건을 들고 상세로 간다', async () => {
    const api = mockForm();
    const { router } = renderRoute({ pathname: EDIT_PATH, state: { listSearch: '?page=2' } });
    type(await screen.findByRole('textbox', { name: /한 줄로 남긴다면/ }), '고친 한줄평');
    fireEvent.click(submit());
    expect((await screen.findAllByText('감상평을 수정했어요')).length).toBeGreaterThan(0);
    const { title, watchedDate, rating: score, goodPoints, badPoints, immersion, story, emotions, taste, content } = editable;
    expect(bodyOf(api, UPDATE)).toEqual({
      title, watchedDate, rating: score, goodPoints, badPoints, immersion, story, emotions, taste, ...content, oneLiner: '고친 한줄평',
    });
    expect(router.state.location.pathname).toBe(DETAIL_PATH);
    expect(screen.getByRole('link', { name: '목록으로' }).getAttribute('href')).toBe('/records?page=2');
  });

  it('선택 필드가 null 인 기록도 그대로 저장한다', async () => {
    const bare: RecordResponse = { ...editable, oneLiner: null, goodPoints: null, badPoints: null, content: null, thumbnailUrl: null };
    const api = mockForm({ [DETAIL]: () => jsonResponse(bare) });
    renderRoute(EDIT_PATH);
    expect(((await titleInput()) as HTMLInputElement).value).toBe(bare.title);
    expect(screen.queryByText(LEGACY_LINK_MESSAGE)).toBeNull();
    expect(screen.getByRole('button', { name: /더 쓰기/ }).getAttribute('aria-expanded')).toBe('false');
    fireEvent.click(submit());
    await screen.findAllByText('감상평을 수정했어요');
    expect(bodyOf(api, UPDATE)).toMatchObject({ oneLiner: null, goodPoints: null, badPoints: null });
    expect(bodyOf(api, UPDATE)).not.toHaveProperty('tmdbId');
  });

  it('예전 방식의 작품 연결은 저장하면 풀린다고 알린다', async () => {
    mockForm({ [DETAIL]: () => jsonResponse({ ...editable, content: null }) });
    renderRoute(EDIT_PATH);
    expect(await screen.findByText(LEGACY_LINK_MESSAGE)).toBeTruthy();
  });

  it('캐시가 있어도 기록을 다시 받아 채운다', async () => {
    let oneLiner = '처음 한줄평';
    mockForm({ [DETAIL]: () => jsonResponse({ ...editable, oneLiner }) });
    renderRoute(DETAIL_PATH);
    const edit = await screen.findByRole('link', { name: '수정' });
    oneLiner = '다른 기기에서 고친 한줄평';
    fireEvent.click(edit);
    expect(await screen.findByDisplayValue('다른 기기에서 고친 한줄평')).toBeTruthy();
  });

  it('수정할 수 없는 기록은 폼 대신 안내와 상세 링크를 보인다', async () => {
    mockForm({ [DETAIL]: () => jsonResponse(recordFixture) });
    renderRoute(EDIT_PATH);
    expect(await screen.findByRole('heading', { name: '수정할 수 없는 감상평이에요' })).toBeTruthy();
    expect(screen.getByRole('link', { name: '감상평 보기' }).getAttribute('href')).toBe(DETAIL_PATH);
    expect(document.querySelector('form [name="rating"]')).toBeNull();
  });

  it.each([EDIT_PATH, '/records/abc/edit'])('없는 기록은 404 화면이다: %s', async (path) => {
    mockForm({ [DETAIL]: () => problemResponse(404, 'RECORD_NOT_FOUND') });
    renderRoute(path);
    expect(await screen.findByRole('heading', { name: '감상평을 찾을 수 없어요' })).toBeTruthy();
  });

  it('저장하면 목록·홈·이전 작품·새 작품의 캐시를 낡은 것으로 표시한다', async () => {
    const moved: RecordResponse = { ...editable, content: { tmdbId: 9_300_101, mediaType: 'tv', posterPath: null } };
    mockForm({ [UPDATE]: () => jsonResponse(moved) });
    const { queryClient } = renderRoute(EDIT_PATH);
    const keys = [
      getListRecordsQueryKey({ page: 0 }),
      getGetHomeRecentRecordsQueryKey(),
      getGetHomeTopRatingsQueryKey(),
      getGetMovieQueryKey(9_300_001),
      getGetTvQueryKey(9_300_101),
    ];
    const unrelated = getGetMovieQueryKey(1);
    for (const key of [...keys, unrelated]) queryClient.setQueryData(key, {});
    await screen.findByRole('button', { name: '다른 작품 고르기' });
    fireEvent.click(submit());
    await screen.findAllByText('감상평을 수정했어요');
    for (const key of keys) expect(queryClient.getQueryState(key)?.isInvalidated, JSON.stringify(key)).toBe(true);
    expect(queryClient.getQueryState(unrelated)?.isInvalidated).toBe(false);
  });
});

describe('임시 저장', () => {
  it('쓰던 값을 남기고, 처음 값으로 되돌리면 지운다', async () => {
    mockForm();
    renderRoute('/records/new');
    const input = await titleInput();
    type(input, '쓰던 제목');
    await waitFor(() => {
      expect(readDraft(NEW_SLOT)?.values).toMatchObject({ title: '쓰던 제목' });
    });
    type(input, '');
    await waitFor(() => {
      expect(readDraft(NEW_SLOT)).toBeNull();
    });
  });

  it('화면을 떠나면 지연을 기다리지 않고 남긴다', async () => {
    mockForm();
    const { unmount } = renderRoute('/records/new');
    type(await titleInput(), '쓰던 제목');
    unmount();
    expect(readDraft(NEW_SLOT)?.values).toMatchObject({ title: '쓰던 제목' });
  });

  it('묻기 전에는 폼을 열지 않고 덮어쓰지 않는다. 새로 쓰기를 누르면 지우고 빈 폼을 연다', async () => {
    mockForm();
    storeDraft(NEW_SLOT, { title: '쓰던 제목' });
    const stored = JSON.stringify(localStorage);
    renderRoute('/records/new');
    await screen.findByRole('heading', { name: '작성 중이던 감상평이 있어요' });
    expect(screen.getByText('쓰던 제목')).toBeTruthy();
    expect(screen.queryByRole('combobox')).toBeNull();
    await new Promise((resolve) => setTimeout(resolve, 450));
    expect(JSON.stringify(localStorage)).toBe(stored);
    fireEvent.click(screen.getByRole('button', { name: '새로 쓰기' }));
    expect(((await titleInput()) as HTMLInputElement).value).toBe('');
    expect(readDraft(NEW_SLOT)).toBeNull();
  });

  it('쿼리로 다른 작품이 들어오면 먼저 묻고, 새로 쓰기를 누르면 그 작품으로 시작한다', async () => {
    mockForm();
    storeDraft(NEW_SLOT, { title: '쓰던 제목' });
    renderRoute('/records/new?tmdbId=5&mediaType=movie&title=새 작품');
    expect(await screen.findByText(/「새 작품」 감상평을 시작해요/)).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: '새로 쓰기' }));
    expect(await screen.findByText('새 작품', { selector: 'form p' })).toBeTruthy();
  });

  it('다른 사용자의 임시 저장은 보이지 않고 지우지도 않는다', async () => {
    mockForm({}, adminFixture);
    storeDraft(NEW_SLOT, { title: '남의 글' });
    renderRoute('/records/new');
    expect(((await titleInput()) as HTMLInputElement).value).toBe('');
    expect(document.body.textContent).not.toContain('남의 글');
    expect(readDraft(NEW_SLOT)).not.toBeNull();
  });

  it('작성과 수정, 기록마다 따로 둔다. 저장하면 그 화면의 것만 지운다', async () => {
    mockForm();
    storeDraft(NEW_SLOT, { title: '새로 쓰던 글' });
    storeDraft(EDIT_SLOT, { oneLiner: '고치던 한줄평' }, valuesFromRecord(editable));
    renderRoute(EDIT_PATH);
    fireEvent.click(await screen.findByRole('button', { name: '이어서 쓰기' }));
    expect(screen.getByDisplayValue('고치던 한줄평')).toBeTruthy();
    fireEvent.click(submit());
    await screen.findAllByText('감상평을 수정했어요');
    expect(readDraft(EDIT_SLOT)).toBeNull();
    expect(readDraft(NEW_SLOT)).not.toBeNull();
  });

  it('깨진 임시 저장은 묻지 않고 버린다', async () => {
    mockForm();
    writeDraft(NEW_SLOT, { ...BLANK, title: '깨진 글', emotions: ['ANGRY'] }, Date.now());
    renderRoute('/records/new');
    expect(((await titleInput()) as HTMLInputElement).value).toBe('');
    expect(Object.keys(localStorage).filter((key) => key.startsWith(DRAFT_KEY_PREFIX))).toEqual([]);
  });

  it('폼을 연 채 로그아웃하면 지우고 다시 쓰지 않는다', async () => {
    const assign = vi.spyOn(browserNavigation, 'assign').mockImplementation(() => undefined);
    mockForm({ 'POST /api/auth/logout': () => noContentResponse() });
    const { unmount } = renderRoute('/records/new');
    type(await titleInput(), '쓰던 제목');
    await waitFor(() => {
      expect(readDraft(NEW_SLOT)).not.toBeNull();
    });
    type(await titleInput(), '쓰던 제목을 더 고침');
    fireEvent.click(screen.getByRole('button', { name: '로그아웃' }));
    await waitFor(() => {
      expect(assign).toHaveBeenCalledWith('/');
    });
    await new Promise((resolve) => setTimeout(resolve, 450));
    unmount();
    expect(readDraft(NEW_SLOT)).toBeNull();
  });

  it('저장소를 쓸 수 없어도 폼은 동작하고, 임시 저장이 안 된다고 알린다', async () => {
    vi.spyOn(window, 'localStorage', 'get').mockImplementation(() => {
      throw new DOMException('blocked', 'SecurityError');
    });
    mockForm();
    renderRoute('/records/new');
    await fillRequired();
    expect(await screen.findByText(/이 브라우저에는 임시 저장할 수 없어요/)).toBeTruthy();
    fireEvent.click(submit());
    expect(await screen.findByRole('heading', { level: 1, name: editable.title })).toBeTruthy();
    vi.restoreAllMocks();
  });
});
