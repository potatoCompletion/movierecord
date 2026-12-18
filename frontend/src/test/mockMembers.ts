import type { AdminUser } from '../api/generated/model';
import { adminUser, SOCIAL_USERNAMES } from './fixtures';
import { adminFixture, jsonResponse, mockAuthApi, type Route } from './mockApi';

export const LIST = 'GET /api/admin/users';
export const SELF = adminUser({ id: adminFixture.id, username: adminFixture.username, nickname: adminFixture.nickname, role: 'ADMIN', self: true });
export const OTHER_ADMIN = adminUser({ id: 11, role: 'ADMIN' });
export const PENDING_SOCIAL = adminUser({
  id: 21,
  status: 'PENDING',
  provider: 'NAVER',
  username: SOCIAL_USERNAMES.naver,
  nickname: SOCIAL_USERNAMES.naver,
  lastLoginAt: null,
});
export const PENDING_LOCAL = adminUser({ id: 22, status: 'PENDING', lastLoginAt: null });
export const ACTIVE_LOCAL = adminUser({ id: 31 });
export const ACTIVE_SOCIAL = adminUser({ id: 32, provider: 'GOOGLE', username: SOCIAL_USERNAMES.google, lastLoginAt: null });
export const SUSPENDED_LOCAL = adminUser({ id: 41, status: 'SUSPENDED' });
export const SUSPENDED_SOCIAL = adminUser({
  id: 42,
  status: 'SUSPENDED',
  provider: 'GOOGLE',
  username: SOCIAL_USERNAMES.google,
  nickname: SOCIAL_USERNAMES.google,
});

const ALL = [SELF, OTHER_ADMIN, PENDING_SOCIAL, PENDING_LOCAL, ACTIVE_LOCAL, ACTIVE_SOCIAL, SUSPENDED_LOCAL, SUSPENDED_SOCIAL];

interface Options extends NonNullable<Parameters<typeof mockAuthApi>[0]> {
  members?: AdminUser[];
}

const TRANSITIONS = { approve: 'ACTIVE', suspend: 'SUSPENDED', restore: 'ACTIVE' } as const;

/** 상태를 바꾸면 다음 목록에 반영되는 가짜 관리자 API. routes 로 덮어쓴다. */
export function mockMembers({ members = ALL, user = adminFixture, routes = {} }: Options = {}) {
  const db = new Map(members.map((member) => [member.id, member]));
  const actions: Record<string, Route> = {};
  for (const { id } of members) {
    for (const [action, status] of Object.entries(TRANSITIONS)) {
      actions[`POST /api/admin/users/${String(id)}/${action}`] = () => {
        const changed: AdminUser = { ...(db.get(id) ?? adminUser({ id })), status };
        db.set(id, changed);
        return jsonResponse(changed);
      };
    }
  }
  const api = mockAuthApi({
    user,
    routes: {
      [LIST]: (_init, url) => {
        const wanted = url.searchParams.getAll('status');
        const statuses = wanted.length > 0 ? wanted : ['PENDING', 'ACTIVE'];
        return jsonResponse([...db.values()].filter((member) => statuses.includes(member.status)));
      },
      ...actions,
      ...routes,
    },
  });
  return { ...api, db, count: (key: string) => api.keys().filter((called) => called === key).length };
}
