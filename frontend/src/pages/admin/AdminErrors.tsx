import { isApiError } from '../../api/http';
import { NotSentError } from '../../auth/confirmSameUser';
import { Button, ButtonRouterLink } from '../../components/Button/Button';
import { ErrorState } from '../../components/ErrorState/ErrorState';
import { MEMBER_MESSAGES } from './memberMessages';

/** 관리자가 아닌 사용자에게 보이는 안내. ErrorState 가 noindex 를 단다. */
export function AdminOnly() {
  return (
    <>
      <title>관리자만 볼 수 있는 화면이에요 — 무라벨</title>
      <ErrorState
        title="관리자만 볼 수 있는 화면이에요"
        description="관리자 계정으로 로그인해야 볼 수 있어요."
        actions={<ButtonRouterLink to="/">홈으로 가기</ButtonRouterLink>}
      />
    </>
  );
}

function loadErrorDescription(error: unknown): string {
  if (error instanceof NotSentError) return MEMBER_MESSAGES.network;
  switch (isApiError(error) ? error.status : undefined) {
    case 0:
      return MEMBER_MESSAGES.network;
    case 429:
      return MEMBER_MESSAGES.rateLimited;
    default:
      return '일시적인 오류예요. 잠시 뒤에 다시 시도해 주세요.';
  }
}

interface LoadErrorProps {
  error: unknown;
  loginHref: string;
  retrying: boolean;
  onRetry: () => void;
}

/** 목록을 불러오지 못했다. 로그인이 만료됐으면 다시 시도하는 대신 로그인하게 한다. */
export function MembersLoadError({ error, loginHref, retrying, onRetry }: LoadErrorProps) {
  const expired = isApiError(error) && error.status === 401;
  const title = expired ? '로그인이 만료됐어요' : '회원 목록을 불러오지 못했어요';
  return (
    <>
      <title>{`${title} — 무라벨`}</title>
      <ErrorState
        title={title}
        description={expired ? '다시 로그인하면 이 화면으로 돌아와요.' : loadErrorDescription(error)}
        actions={
          expired ? (
            <ButtonRouterLink variant="primary" to={loginHref}>
              로그인하기
            </ButtonRouterLink>
          ) : (
            <Button variant="primary" loading={retrying} onClick={onRetry}>
              다시 시도
            </Button>
          )
        }
      />
    </>
  );
}
