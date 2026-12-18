import { act, createEvent, fireEvent, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { currentUserQueryKey } from '../../auth/session';
import { adminFixture, jsonResponse, problemResponse, userFixture, type Route } from '../../test/mockApi';
import { renderRoute } from '../../test/renderRoute';
import type { AdminUser } from '../../api/generated/model';
import { nicknameOf, signInMethod } from './memberModel';
import { MEMBER_MESSAGES } from './memberMessages';
import { ACTIVE_LOCAL, ACTIVE_SOCIAL, LIST, mockMembers, OTHER_ADMIN, PENDING_LOCAL, PENDING_SOCIAL, SELF, SUSPENDED_LOCAL, SUSPENDED_SOCIAL } from '../../test/mockMembers';

const PATH = '/admin/members';
const SUSPENDED_PATH = '/admin/members?view=suspended';
const APPROVE = `POST /api/admin/users/${String(PENDING_LOCAL.id)}/approve`;
const SUSPEND = `POST /api/admin/users/${String(ACTIVE_LOCAL.id)}/suspend`;
const RESTORE = `POST /api/admin/users/${String(SUSPENDED_LOCAL.id)}/restore`;
const networkError = () => Promise.reject<Response>(new TypeError('Failed to fetch'));

/** 행을 찾는 글자. 실명은 없으므로 닉네임, 닉네임이 없는 소셜 회원은 로그인 방법(목록 안에서 하나뿐이다). */
function rowText(member: AdminUser): string {
  const method = signInMethod(member);
  return nicknameOf(member) ?? (method.kind === 'social' ? method.label : method.username);
}

function rowOf(name: string): HTMLElement {
  return screen.getByText(name).closest<HTMLElement>('[role="row"]') ?? document.body;
}

/** 보이는 안내(라이브 영역이 아닌 것) */
function findNotice(message: string) {
  return screen.findByText(message, { selector: 'p *' });
}

async function openMembers(options: Parameters<typeof mockMembers>[0] = {}) {
  const api = mockMembers(options);
  const view = renderRoute(PATH);
  await screen.findByRole('table', { name: /활성 회원/ });
  return { api, ...view };
}

function openSuspend(name = rowText(ACTIVE_LOCAL)) {
  const trigger = within(rowOf(name)).getByRole('button', { name: /관리$/ });
  trigger.focus();
  fireEvent.click(trigger);
  expect(trigger.getAttribute('aria-expanded')).toBe('true');
  fireEvent.click(within(rowOf(name)).getByRole('button', { name: '이용 정지' }));
  expect(trigger.getAttribute('aria-expanded')).toBe('false');
  return { trigger, dialog: screen.getByRole('alertdialog', { name: '이 회원의 이용을 정지할까요?' }) };
}

function confirm(dialog: HTMLElement, name: string) {
  fireEvent.click(within(dialog).getByRole('button', { name }));
}

describe('가입 승인', () => {
  const approveButton = () => within(rowOf(rowText(PENDING_LOCAL))).getByRole('button', { name: /승인$/ });

  it('확인 창 없이 처리하고, 알린 뒤 목록을 다시 받는다. 포커스는 승인 대기 제목으로 간다', async () => {
    const { api } = await openMembers();
    const button = approveButton();
    button.focus();
    fireEvent.click(button);
    expect(screen.queryByRole('alertdialog')).toBeNull();
    const message = MEMBER_MESSAGES.approved('가짜닉네임22');
    expect(await findNotice(message)).toBeTruthy();
    const heading = await screen.findByRole('heading', { name: '승인 대기 1명' });
    expect(screen.getByRole('table', { name: '활성 회원 5명' })).toBeTruthy();
    expect(document.activeElement).toBe(heading);
    expect(api.count(APPROVE)).toBe(1);
    expect(api.count(LIST)).toBe(2);
    await waitFor(() => {
      expect(screen.getAllByRole('status').some((region) => region.textContent === message)).toBe(true);
    });
  });

  it('마지막 승인 대기 회원이면 구역이 사라지고 포커스는 화면 제목으로 간다', async () => {
    await openMembers({ members: [SELF, PENDING_LOCAL] });
    const button = approveButton();
    button.focus();
    fireEvent.click(button);
    await waitFor(() => {
      expect(screen.queryByRole('heading', { name: /승인 대기/ })).toBeNull();
    });
    expect(document.activeElement).toBe(screen.getByRole('heading', { level: 1 }));
  });

  it('응답이 오기 전에는 목록을 바꾸지 않고, 연달아 눌러도 한 번만 보낸다. 포커스도 잃지 않는다', async () => {
    let finish: (response: Response) => void = () => undefined;
    const { api } = await openMembers({ routes: { [APPROVE]: () => new Promise<Response>((resolve) => { finish = resolve; }) } });
    const button = approveButton();
    button.focus();
    act(() => {
      button.click();
      button.click();
    });
    await waitFor(() => {
      expect(api.count(APPROVE)).toBe(1);
    });
    fireEvent.click(button);
    expect(button.getAttribute('aria-busy')).toBe('true');
    expect(document.activeElement).toBe(button);
    expect(screen.getByRole('heading', { name: '승인 대기 2명' })).toBeTruthy();
    finish(jsonResponse({ ...PENDING_LOCAL, status: 'ACTIVE' }));
    await waitFor(() => {
      expect(api.count(LIST)).toBe(2);
    });
    expect(api.count(APPROVE)).toBe(1);
  });

  it.each([
    ['429', () => problemResponse(429, 'RATE_LIMITED'), MEMBER_MESSAGES.rateLimited],
    ['5xx', () => problemResponse(500, 'INTERNAL_ERROR'), MEMBER_MESSAGES.failed],
    ['네트워크 오류', networkError, MEMBER_MESSAGES.network],
    ['CSRF_INVALID', () => problemResponse(403, 'CSRF_INVALID'), MEMBER_MESSAGES.rejected],
  ])('%s 로 실패하면 안내하고 자동으로 다시 보내지 않는다. 다시 누르면 보낸다', async (name, failure, message) => {
    let fail = true;
    const { api } = await openMembers({
      routes: { [APPROVE]: () => (fail ? failure() : jsonResponse({ ...PENDING_LOCAL, status: 'ACTIVE' })) },
    });
    fireEvent.click(approveButton());
    expect(await findNotice(message)).toBeTruthy();
    await waitFor(() => {
      expect(screen.getAllByRole('alert').some((region) => region.textContent === message)).toBe(true);
    });
    // CSRF 실패는 공통 래퍼가 토큰을 새로 받아 한 번 더 보낸다(거절된 요청이라 처리되지 않았다).
    const sent = name === 'CSRF_INVALID' ? 2 : 1;
    expect(api.count(APPROVE)).toBe(sent);
    expect(api.count(LIST)).toBe(1);
    fail = false;
    fireEvent.click(approveButton());
    expect(await findNotice(MEMBER_MESSAGES.approved('가짜닉네임22'))).toBeTruthy();
    expect(screen.queryByText(message, { selector: 'p *' })).toBeNull();
  });

  it('로그인이 만료됐으면(401) 목록을 둔 채 로그인 링크를 준다', async () => {
    const { router } = await openMembers({ routes: { [APPROVE]: () => problemResponse(401, 'UNAUTHENTICATED') } });
    fireEvent.click(approveButton());
    expect(await findNotice(MEMBER_MESSAGES.expired)).toBeTruthy();
    const login = within(screen.getByRole('main')).getByRole('link', { name: '로그인하기' });
    expect(login.getAttribute('href')).toBe(`/auth/login?next=${encodeURIComponent(PATH)}`);
    expect(router.state.location.pathname).toBe(PATH);
  });

  it.each([
    ['409', () => problemResponse(409, 'INVALID_STATUS_TRANSITION')],
    ['404', () => problemResponse(404, 'USER_NOT_FOUND')],
  ])('%s 면 이미 처리됐다고 알리고 목록을 다시 받는다', async (_name, failure) => {
    const { api } = await openMembers({ routes: { [APPROVE]: failure } });
    api.db.delete(PENDING_LOCAL.id);
    const button = approveButton();
    button.focus();
    fireEvent.click(button);
    expect(await findNotice(MEMBER_MESSAGES.stale)).toBeTruthy();
    const heading = await screen.findByRole('heading', { name: '승인 대기 1명' });
    expect(document.activeElement).toBe(heading);
    expect(api.count(LIST)).toBe(2);
  });

  it('그사이 관리자가 아니게 됐으면(403 FORBIDDEN) 관리자 안내로 바꾼다', async () => {
    await openMembers({ routes: { [APPROVE]: () => problemResponse(403, 'FORBIDDEN') } });
    fireEvent.click(approveButton());
    expect(await screen.findByRole('heading', { name: '관리자만 볼 수 있는 화면이에요' })).toBeTruthy();
    expect(screen.queryByRole('table')).toBeNull();
  });

  it('처리한 뒤 목록을 다시 받지 못하면 처리 결과를 남긴 채 다시 시도하게 한다', async () => {
    let lists = 0;
    const list: Route = () => {
      lists += 1;
      return lists === 1 ? jsonResponse([SELF, PENDING_LOCAL]) : problemResponse(429, 'RATE_LIMITED');
    };
    await openMembers({ routes: { [LIST]: list } });
    fireEvent.click(approveButton());
    expect(await screen.findByRole('heading', { name: '회원 목록을 불러오지 못했어요' })).toBeTruthy();
    expect(await findNotice(MEMBER_MESSAGES.approved('가짜닉네임22'))).toBeTruthy();
  });
});

describe('관리 메뉴', () => {
  it('이용 정지는 메뉴를 열어야 보이고 Esc 로 닫으면 버튼으로 포커스가 돌아간다', async () => {
    await openMembers();
    const row = rowOf(rowText(ACTIVE_LOCAL));
    expect(within(row).queryByRole('button', { name: '이용 정지' })).toBeNull();
    const trigger = within(row).getByRole('button', { name: /^가짜닉네임31\(fake_user_31\) ?관리$/ });
    fireEvent.click(trigger);
    within(row).getByRole('button', { name: '이용 정지' }).focus();
    fireEvent.keyDown(document.body, { key: 'Escape' });
    expect(within(row).queryByRole('button', { name: '이용 정지' })).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('승인 대기 회원도 메뉴에서 이용 정지할 수 있다', async () => {
    const { api } = await openMembers();
    const { dialog } = openSuspend(rowText(PENDING_SOCIAL));
    expect(dialog.textContent).toContain('닉네임 없는 회원');
    confirm(dialog, '이용 정지');
    expect(await screen.findByRole('heading', { name: '승인 대기 1명' })).toBeTruthy();
    expect(api.db.get(PENDING_SOCIAL.id)?.status).toBe('SUSPENDED');
  });
});

describe('이용 정지', () => {
  it('누구인지와 결과를 알리고 첫 포커스는 취소다. 취소하면 관리 버튼으로 포커스가 돌아간다', async () => {
    const { api } = await openMembers();
    const { dialog, trigger } = openSuspend();
    const description = document.getElementById(dialog.getAttribute('aria-describedby') ?? '')?.textContent ?? '';
    expect(description).toContain('가짜닉네임31');
    expect(description).toContain('로그인이 끊');
    expect(description).toContain('기록은 지워지지 않');
    expect(description).toContain('이용 정지 회원에서 복구');
    const cancel = within(dialog).getByRole('button', { name: '취소' });
    expect(document.activeElement).toBe(cancel);
    fireEvent.click(cancel);
    expect(screen.queryByRole('alertdialog')).toBeNull();
    expect(document.activeElement).toBe(trigger);
    expect(api.count(SUSPEND)).toBe(0);
  });

  it('Esc 로 닫힌다', async () => {
    const { api } = await openMembers();
    const { dialog, trigger } = openSuspend();
    fireEvent(dialog, createEvent('cancel', dialog, { cancelable: true }));
    await waitFor(() => {
      expect(screen.queryByRole('alertdialog')).toBeNull();
    });
    expect(document.activeElement).toBe(trigger);
    expect(api.count(SUSPEND)).toBe(0);
  });

  it('성공하면 창을 닫고 알린 뒤 목록을 다시 받는다. 포커스는 다음 회원의 관리 버튼으로 간다', async () => {
    const { api } = await openMembers();
    const { dialog } = openSuspend();
    confirm(dialog, '이용 정지');
    expect(await findNotice(MEMBER_MESSAGES.suspended('가짜닉네임31'))).toBeTruthy();
    expect(await screen.findByRole('table', { name: '활성 회원 3명' })).toBeTruthy();
    expect(screen.queryByRole('alertdialog')).toBeNull();
    expect(document.activeElement).toBe(within(rowOf(rowText(ACTIVE_SOCIAL))).getByRole('button', { name: /관리$/ }));
    expect(api.count(LIST)).toBe(2);
    const sent = api.calls.find((call) => call.key === SUSPEND);
    expect(new Headers(sent?.init.headers).get('X-XSRF-TOKEN')).toBe('test-csrf');
  });

  it('마지막 행이었으면 앞 회원의 관리 버튼으로 간다', async () => {
    await openMembers();
    const { dialog } = openSuspend(rowText(ACTIVE_SOCIAL));
    confirm(dialog, '이용 정지');
    await screen.findByRole('table', { name: '활성 회원 3명' });
    expect(document.activeElement).toBe(within(rowOf(rowText(ACTIVE_LOCAL))).getByRole('button', { name: /관리$/ }));
  });

  it('처리할 수 있는 회원이 남지 않으면 목록 제목으로 간다', async () => {
    await openMembers({ members: [SELF, OTHER_ADMIN] });
    const { dialog } = openSuspend(rowText(OTHER_ADMIN));
    confirm(dialog, '이용 정지');
    const heading = await screen.findByRole('heading', { name: '활성 회원 1명' });
    expect(document.activeElement).toBe(heading);
  });

  it('요청 중에는 두 번 보내지 않고 닫히지 않는다', async () => {
    let finish: (response: Response) => void = () => undefined;
    const { api } = await openMembers({ routes: { [SUSPEND]: () => new Promise<Response>((resolve) => { finish = resolve; }) } });
    const { dialog } = openSuspend();
    const button = within(dialog).getByRole('button', { name: '이용 정지' });
    act(() => {
      button.click();
      button.click();
      fireEvent(dialog, createEvent('cancel', dialog, { cancelable: true }));
    });
    await waitFor(() => {
      expect(api.count(SUSPEND)).toBe(1);
    });
    expect(screen.getByRole('alertdialog')).toBe(dialog);
    finish(jsonResponse({ ...ACTIVE_LOCAL, status: 'SUSPENDED' }));
    await waitFor(() => {
      expect(screen.queryByRole('alertdialog')).toBeNull();
    });
    expect(api.count(SUSPEND)).toBe(1);
  });

  it.each([
    ['429', () => problemResponse(429, 'RATE_LIMITED'), MEMBER_MESSAGES.rateLimited, '다시 시도'],
    ['5xx', () => problemResponse(500, 'INTERNAL_ERROR'), MEMBER_MESSAGES.failed, '다시 시도'],
    ['네트워크 오류', networkError, MEMBER_MESSAGES.network, '다시 시도'],
    ['CSRF_INVALID', () => problemResponse(403, 'CSRF_INVALID'), MEMBER_MESSAGES.rejected, '닫기'],
    ['CANNOT_SUSPEND_SELF', () => problemResponse(409, 'CANNOT_SUSPEND_SELF'), MEMBER_MESSAGES.self, '닫기'],
  ])('%s 로 실패하면 창을 둔 채 안내한다', async (_name, failure, message, next) => {
    await openMembers({ routes: { [SUSPEND]: failure } });
    const { dialog } = openSuspend();
    confirm(dialog, '이용 정지');
    expect(await within(dialog).findByText(message, { selector: 'p *' })).toBeTruthy();
    expect(within(dialog).getByRole('button', { name: next })).toBeTruthy();
    expect(within(dialog).queryByRole('button', { name: '이용 정지' })).toBeNull();
  });

  it('401 이면 창에 이 화면으로 돌아오는 로그인 링크를 준다', async () => {
    await openMembers({ routes: { [SUSPEND]: () => problemResponse(401, 'UNAUTHENTICATED') } });
    const { dialog } = openSuspend();
    confirm(dialog, '이용 정지');
    expect(await within(dialog).findByText(MEMBER_MESSAGES.expired, { selector: 'p *' })).toBeTruthy();
    expect(within(dialog).getByRole('link', { name: '로그인하기' }).getAttribute('href')).toBe(
      `/auth/login?next=${encodeURIComponent(PATH)}`,
    );
  });

  it.each([
    ['409', () => problemResponse(409, 'INVALID_STATUS_TRANSITION')],
    ['404', () => problemResponse(404, 'USER_NOT_FOUND')],
  ])('%s 면 창을 닫고 이미 처리됐다고 알린 뒤 목록을 다시 받는다', async (_name, failure) => {
    const { api } = await openMembers({ routes: { [SUSPEND]: failure } });
    const { dialog } = openSuspend();
    confirm(dialog, '이용 정지');
    expect(await findNotice(MEMBER_MESSAGES.stale)).toBeTruthy();
    expect(screen.queryByRole('alertdialog')).toBeNull();
    await waitFor(() => {
      expect(api.count(LIST)).toBe(2);
    });
  });

  it('403 FORBIDDEN 이면 창을 닫고 관리자 안내로 바꾼다', async () => {
    await openMembers({ routes: { [SUSPEND]: () => problemResponse(403, 'FORBIDDEN') } });
    const { dialog } = openSuspend();
    confirm(dialog, '이용 정지');
    expect(await screen.findByRole('heading', { name: '관리자만 볼 수 있는 화면이에요' })).toBeTruthy();
    expect(screen.queryByRole('alertdialog')).toBeNull();
  });
});

describe('만료된 사이의 로그인', () => {
  it.each([
    ['다른 관리자', { ...adminFixture, id: 9_200_099 }],
    ['일반 사용자', userFixture],
  ])('%s가 로그인했으면 처리 요청을 보내지 않고 알린다', async (_name, other) => {
    let me: typeof adminFixture = adminFixture;
    const { api, queryClient } = await openMembers({ routes: { 'GET /api/me': () => jsonResponse(me) } });
    act(() => {
      queryClient.setQueryData(currentUserQueryKey, null);
    });
    me = other;
    const { dialog } = openSuspend();
    confirm(dialog, '이용 정지');
    await waitFor(() => {
      expect(screen.queryByRole('alertdialog')).toBeNull();
    });
    if (other.role === 'ADMIN') expect(await findNotice(MEMBER_MESSAGES.otherUser)).toBeTruthy();
    else expect(await screen.findByRole('heading', { name: '관리자만 볼 수 있는 화면이에요' })).toBeTruthy();
    expect(api.count(SUSPEND)).toBe(0);
  });

  it('같은 관리자가 다시 로그인했으면 처리한다', async () => {
    const { api, queryClient } = await openMembers();
    act(() => {
      queryClient.setQueryData(currentUserQueryKey, null);
    });
    expect(await findNotice(MEMBER_MESSAGES.expired)).toBeTruthy();
    const { dialog } = openSuspend();
    confirm(dialog, '이용 정지');
    expect(await findNotice(MEMBER_MESSAGES.suspended('가짜닉네임31'))).toBeTruthy();
    expect(api.count(SUSPEND)).toBe(1);
  });

  it('로그인 상태를 확인하지 못하면 보내지 않고 다시 시도하게 한다', async () => {
    let fail = false;
    const { api, queryClient } = await openMembers({
      routes: { 'GET /api/me': () => (fail ? networkError() : jsonResponse(adminFixture)) },
    });
    act(() => {
      queryClient.setQueryData(currentUserQueryKey, null);
    });
    fail = true;
    const { dialog } = openSuspend();
    confirm(dialog, '이용 정지');
    expect(await within(dialog).findByText(MEMBER_MESSAGES.network, { selector: 'p *' })).toBeTruthy();
    expect(api.count(SUSPEND)).toBe(0);
  });
});

describe('복구', () => {
  async function openRestore(options: Parameters<typeof mockMembers>[0] = {}) {
    const api = mockMembers(options);
    renderRoute(SUSPENDED_PATH);
    await screen.findByRole('table', { name: /이용 정지 회원/ });
    const trigger = within(rowOf(rowText(SUSPENDED_LOCAL))).getByRole('button', { name: /복구$/ });
    trigger.focus();
    fireEvent.click(trigger);
    return { api, trigger, dialog: screen.getByRole('alertdialog', { name: '이 회원을 복구할까요?' }) };
  }

  it('확인 창을 거쳐 복구하고 목록을 다시 받는다. 포커스는 다음 회원의 복구 버튼으로 간다', async () => {
    const { api, dialog } = await openRestore();
    expect(dialog.textContent).toContain('가짜닉네임41');
    expect(document.activeElement).toBe(within(dialog).getByRole('button', { name: '취소' }));
    confirm(dialog, '복구');
    expect(await findNotice(MEMBER_MESSAGES.restored('가짜닉네임41'))).toBeTruthy();
    expect(await screen.findByRole('table', { name: '이용 정지 회원 1명' })).toBeTruthy();
    expect(document.activeElement).toBe(within(rowOf(rowText(SUSPENDED_SOCIAL))).getByRole('button', { name: /복구$/ }));
    expect(api.count(RESTORE)).toBe(1);
  });

  it('마지막 회원이면 빈 목록이 되고 포커스는 화면 제목으로 간다', async () => {
    const { dialog } = await openRestore({ members: [SELF, SUSPENDED_LOCAL] });
    confirm(dialog, '복구');
    expect(await screen.findByText('이용 정지된 회원이 없어요')).toBeTruthy();
    expect(document.activeElement).toBe(screen.getByRole('heading', { level: 1 }));
  });

  it('취소하면 보내지 않는다', async () => {
    const { api, dialog, trigger } = await openRestore();
    confirm(dialog, '취소');
    expect(screen.queryByRole('alertdialog')).toBeNull();
    expect(document.activeElement).toBe(trigger);
    expect(api.count(RESTORE)).toBe(0);
  });

  it.each([
    ['5xx', () => problemResponse(500, 'INTERNAL_ERROR'), MEMBER_MESSAGES.failed],
    ['네트워크 오류', networkError, MEMBER_MESSAGES.network],
    ['429', () => problemResponse(429, 'RATE_LIMITED'), MEMBER_MESSAGES.rateLimited],
  ])('%s 로 실패하면 창을 둔 채 안내한다', async (_name, failure, message) => {
    const { dialog } = await openRestore({ routes: { [RESTORE]: failure } });
    confirm(dialog, '복구');
    expect(await within(dialog).findByText(message, { selector: 'p *' })).toBeTruthy();
  });

  it('409 면 이미 처리됐다고 알리고 목록을 다시 받는다', async () => {
    const { api, dialog } = await openRestore({ routes: { [RESTORE]: () => problemResponse(409, 'INVALID_STATUS_TRANSITION') } });
    confirm(dialog, '복구');
    expect(await findNotice(MEMBER_MESSAGES.stale)).toBeTruthy();
    await waitFor(() => {
      expect(api.count(LIST)).toBe(2);
    });
  });
});
