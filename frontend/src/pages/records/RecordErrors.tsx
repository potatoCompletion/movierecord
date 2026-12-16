import { isApiError } from '../../api/http';
import { Button, ButtonRouterLink } from '../../components/Button/Button';
import { ErrorState } from '../../components/ErrorState/ErrorState';

/** 없는 기록(지워졌거나 잘못된 주소). ErrorState 가 noindex 를 단다. */
export function RecordNotFound({ listHref }: { listHref: string }) {
  return (
    <>
      <title>감상평을 찾을 수 없어요 — 무라벨</title>
      <ErrorState
        status={404}
        title="감상평을 찾을 수 없어요"
        description="지워졌거나 주소가 바뀐 감상평일 수 있어요."
        actions={<ButtonRouterLink to={listHref}>감상평 목록 보기</ButtonRouterLink>}
      />
    </>
  );
}

interface LoadErrorProps {
  error: unknown;
  retrying: boolean;
  onRetry: () => void;
}

/** 목록이나 상세를 불러오지 못했다. 기록 API 는 외부 API 를 부르지 않으므로 네트워크 오류와 그 밖의 오류만 나눈다. */
export function RecordsLoadError({ error, retrying, onRetry }: LoadErrorProps) {
  const description =
    isApiError(error) && error.status === 0
      ? '네트워크에 연결되어 있는지 확인한 뒤 다시 시도해 주세요.'
      : '일시적인 오류예요. 잠시 뒤에 다시 시도해 주세요.';
  return (
    <>
      <title>감상평을 불러오지 못했어요 — 무라벨</title>
      <ErrorState
        title="감상평을 불러오지 못했어요"
        description={description}
        actions={
          <Button variant="primary" loading={retrying} onClick={onRetry}>
            다시 시도
          </Button>
        }
      />
    </>
  );
}
