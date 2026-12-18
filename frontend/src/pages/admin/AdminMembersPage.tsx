import { useRef, useState } from 'react';
import { useSearchParams } from 'react-router';
import type { AdminUser, CurrentUser } from '../../api/generated/model';
import { problemCode } from '../../api/http';
import { RequireUser } from '../../auth/RequireUser';
import { Announcer } from '../../components/Announcer/Announcer';
import { ButtonRouterLink } from '../../components/Button/Button';
import { FormMessage } from '../../components/FormMessage/FormMessage';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { TabLinks } from '../../components/TabLinks/TabLinks';
import { loginHrefReturningTo } from '../../lib/contentLinks';
import { AdminOnly, MembersLoadError } from './AdminErrors';
import styles from './AdminMembersPage.module.css';
import { ConfirmMemberDialog } from './ConfirmMemberDialog';
import { ApproveButton, MemberMenu, RestoreButton } from './MemberControls';
import { EXPIRED_NOTICE, type MemberNotice } from './memberMessages';
import { membersHref, parseMemberView, type MemberView } from './memberModel';
import { useMembers } from './memberQueries';
import { MemberSection } from './MemberTable';
import { useFocusAfterRemoval } from './useFocusAfterRemoval';

/**
 * 관리자 회원 관리(`/admin/members`). 보는 중에 로그인이 만료돼도 화면을 옮기지 않고, 처리하려 할 때 로그인 링크를 준다.
 * 관리자인지의 판단은 편의일 뿐이고 권한은 서버가 정한다.
 */
export function AdminMembersPage() {
  return (
    <RequireUser keepWhenExpired pending={<CheckingAdmin />}>
      {(user, expired) => <AdminGate user={user} expired={expired} />}
    </RequireUser>
  );
}

function AdminGate({ user, expired }: { user: CurrentUser; expired: boolean }) {
  // 처리하다가 403 FORBIDDEN 을 받은 관리자. 로그인한 사용자가 바뀌면 다시 본다.
  const [forbiddenId, setForbiddenId] = useState<number | null>(null);
  const [params] = useSearchParams();
  const view = parseMemberView(params);
  const isAdmin = user.role === 'ADMIN' && forbiddenId !== user.id;
  const query = useMembers(user.id, view, isAdmin);

  if (!isAdmin || problemCode(query.error) === 'FORBIDDEN') return <AdminOnly />;
  return (
    <Members
      adminId={user.id}
      view={view}
      query={query}
      expired={expired}
      onForbidden={() => {
        setForbiddenId(user.id);
      }}
    />
  );
}

interface MembersProps {
  adminId: number;
  view: MemberView;
  query: ReturnType<typeof useMembers>;
  expired: boolean;
  onForbidden: () => void;
}

/** 확인 창을 연 회원과, 닫으면 포커스를 돌려줄 버튼. 그 창을 연 관리자와 목록에서만 보인다. */
interface ConfirmTarget {
  action: 'suspend' | 'restore';
  member: AdminUser;
  trigger: HTMLElement;
  adminId: number;
  view: MemberView;
}

function Members({ adminId, view, query, expired, onForbidden }: MembersProps) {
  const titleRef = useRef<HTMLHeadingElement>(null);
  const rememberPlace = useFocusAfterRemoval(titleRef);
  const [target, setTarget] = useState<ConfirmTarget | null>(null);
  const [notice, setNotice] = useState<MemberNotice | null>(null);
  const [noticeView, setNoticeView] = useState(view);
  // 탭을 옮기면 지난 안내를 거둔다.
  if (view !== noticeView) {
    setNoticeView(view);
    setNotice(null);
  }
  const loginHref = loginHrefReturningTo(membersHref(view));
  const confirming = target?.adminId === adminId && target.view === view ? target : null;

  function begin(trigger: HTMLElement) {
    rememberPlace(trigger);
    setNotice(null);
  }

  function ask(action: ConfirmTarget['action'], member: AdminUser, trigger: HTMLElement) {
    begin(trigger);
    setTarget({ action, member, trigger, adminId, view });
  }

  return (
    <div className={styles.page}>
      {!query.isError && (
        <>
          <title>{view === 'suspended' ? '이용 정지 회원 — 무라벨' : '회원 관리 — 무라벨'}</title>
          <h1 ref={titleRef} className={styles.title} tabIndex={-1}>
            회원 관리
          </h1>
        </>
      )}
      <TabLinks
        label="회원 관리"
        links={[
          { to: membersHref('members'), label: '회원 목록', current: view === 'members' },
          { to: membersHref('suspended'), label: '이용 정지 회원', current: view === 'suspended' },
        ]}
      />
      {query.isError ? (
        <MembersLoadError
          error={query.error}
          loginHref={loginHref}
          retrying={query.isFetching}
          onRetry={() => {
            void query.refetch();
          }}
        />
      ) : query.isPending ? (
        <MembersSkeleton label="회원 목록을 불러오는 중이에요" />
      ) : view === 'suspended' ? (
        <SuspendedMembers
          members={query.data}
          onRestore={(member, trigger) => {
            ask('restore', member, trigger);
          }}
        />
      ) : (
        <CurrentMembers
          adminId={adminId}
          members={query.data}
          onApproveStart={begin}
          onFinished={setNotice}
          onForbidden={onForbidden}
          onSuspend={(member, trigger) => {
            ask('suspend', member, trigger);
          }}
        />
      )}
      {/* 목록이 다시 그려지거나 오류로 바뀌어도 창이 닫히지 않게 목록 밖에 둔다. */}
      {confirming && (
        <ConfirmMemberDialog
          action={confirming.action}
          member={confirming.member}
          adminId={adminId}
          loginHref={loginHref}
          returnFocus={confirming.trigger}
          onFinished={setNotice}
          onForbidden={onForbidden}
          onClose={() => {
            setTarget(null);
          }}
        />
      )}
      <NoticeBar notice={notice ?? (expired && !query.isError ? EXPIRED_NOTICE : null)} loginHref={loginHref} />
    </div>
  );
}

interface CurrentMembersProps {
  adminId: number;
  members: readonly AdminUser[];
  onApproveStart: (trigger: HTMLElement) => void;
  onFinished: (notice: MemberNotice) => void;
  onForbidden: () => void;
  onSuspend: (member: AdminUser, trigger: HTMLElement) => void;
}

/** 이용 정지되지 않은 회원. 할 일이 있는 승인 대기를 위에 따로 모으고, 없으면 그 구역을 두지 않는다. */
function CurrentMembers({ adminId, members, onApproveStart, onFinished, onForbidden, onSuspend }: CurrentMembersProps) {
  if (members.length === 0) return <p className={styles.empty}>아직 회원이 없어요</p>;
  const pending = members.filter((member) => member.status === 'PENDING');
  const active = members.filter((member) => member.status !== 'PENDING');
  const menuFor = (member: AdminUser, keepsPlace: boolean) => (
    <MemberMenu
      member={member}
      keepsPlace={keepsPlace}
      onSuspend={(trigger) => {
        onSuspend(member, trigger);
      }}
    />
  );
  return (
    <div className={styles.sections}>
      {pending.length > 0 && (
        <MemberSection
          key="pending"
          title="승인 대기"
          members={pending}
          prominent
          showLastLogin
          actionsFor={(member) => (
            <>
              <ApproveButton
                member={member}
                adminId={adminId}
                onStart={onApproveStart}
                onFinished={onFinished}
                onForbidden={onForbidden}
              />
              {menuFor(member, false)}
            </>
          )}
        />
      )}
      <MemberSection
        key="active"
        title="활성 회원"
        members={active}
        empty="활성 회원이 없어요"
        showLastLogin
        actionsFor={(member) => menuFor(member, true)}
      />
    </div>
  );
}

interface SuspendedMembersProps {
  members: readonly AdminUser[];
  onRestore: (member: AdminUser, trigger: HTMLElement) => void;
}

function SuspendedMembers({ members, onRestore }: SuspendedMembersProps) {
  if (members.length === 0) return <p className={styles.empty}>이용 정지된 회원이 없어요</p>;
  return (
    <MemberSection
      title="이용 정지 회원"
      members={members}
      actionsFor={(member) => (
        <RestoreButton
          member={member}
          onRestore={(trigger) => {
            onRestore(member, trigger);
          }}
        />
      )}
    />
  );
}

/** 처리 결과. 목록이 길어도 보이게 화면 아래에 붙는다. 라이브 영역은 항상 둔다. */
function NoticeBar({ notice, loginHref }: { notice: MemberNotice | null; loginHref: string }) {
  const isError = notice?.tone === 'error';
  return (
    <>
      <Announcer message={isError ? null : notice?.message} />
      <Announcer urgency="assertive" message={isError ? notice.message : null} />
      {notice && (
        <div className={styles.notice}>
          <FormMessage tone={notice.tone}>{notice.message}</FormMessage>
          {notice.login && <ButtonRouterLink to={loginHref}>로그인하기</ButtonRouterLink>}
        </div>
      )}
    </>
  );
}

function CheckingAdmin() {
  return (
    <div className={styles.page}>
      <title>불러오는 중 — 무라벨</title>
      <MembersSkeleton label="로그인 상태를 확인하는 중이에요" />
    </div>
  );
}

const SKELETON_ROWS = [0, 1, 2, 3, 4];

function MembersSkeleton({ label }: { label: string }) {
  return (
    <div className={styles.skeleton} aria-busy="true">
      <p role="status" className="visually-hidden">
        {label}
      </p>
      <Skeleton shape="text" style={{ width: '9rem', height: '1.5rem' }} />
      {SKELETON_ROWS.map((row) => (
        <Skeleton key={row} style={{ height: '3.5rem' }} />
      ))}
    </div>
  );
}
