import { isApiError } from '../../api/http';
import { Button, ButtonRouterLink } from '../../components/Button/Button';
import { ErrorState } from '../../components/ErrorState/ErrorState';

/** 화면 문구에 쓰는 작품 종류 이름. */
export type ContentNoun = '영화' | 'TV 시리즈';

export function ContentNotFound({ noun }: { noun: ContentNoun }) {
  return (
    <>
      <title>{`${noun}를 찾을 수 없어요 — 무라벨`}</title>
      <ErrorState
        status={404}
        title={`${noun}를 찾을 수 없어요`}
        description="주소가 바뀌었거나 TMDB에서 삭제된 작품일 수 있어요. 검색해서 다시 찾아 주세요."
        actions={<ButtonRouterLink to="/search">검색하러 가기</ButtonRouterLink>}
      />
    </>
  );
}

interface ContentErrorProps {
  noun: ContentNoun;
  error: unknown;
  retrying: boolean;
  onRetry: () => void;
}

/** 인물 상세(PersonPage)와 같은 규칙: CONTENT_NOT_FOUND 만 404 화면, 503 은 Retry-After 안내, 나머지는 일반 오류. */
export function ContentError({ noun, error, retrying, onRetry }: ContentErrorProps) {
  const apiError = isApiError(error) ? error : undefined;

  // 상태 코드만으로 판단하지 않는다. Problem 본문 없는 404(프록시 라우팅 실수 등)는 아래 일반 오류로 보낸다.
  if (apiError?.problem?.code === 'CONTENT_NOT_FOUND') return <ContentNotFound noun={noun} />;

  const retryButton = (
    <Button variant="primary" loading={retrying} onClick={onRetry}>
      다시 시도
    </Button>
  );

  if (apiError?.status === 503) {
    const wait = apiError.retryAfterSeconds;
    return (
      <>
        <title>잠시 후 다시 시도해 주세요 — 무라벨</title>
        <ErrorState
          status={503}
          title={`${noun} 정보를 잠시 불러올 수 없어요`}
          description={
            wait !== undefined && wait > 0
              ? `영화 정보 제공처(TMDB)가 응답하지 않고 있어요. ${String(wait)}초 뒤에 다시 시도해 주세요.`
              : '영화 정보 제공처(TMDB)가 응답하지 않고 있어요. 잠시 뒤에 다시 시도해 주세요.'
          }
          actions={retryButton}
        />
      </>
    );
  }

  const description =
    apiError?.status === 0
      ? '네트워크에 연결되어 있는지 확인한 뒤 다시 시도해 주세요.'
      : (apiError?.problem?.detail ?? '일시적인 오류예요. 잠시 뒤에 다시 시도해 주세요.');

  return (
    <>
      <title>{`${noun} 정보를 불러오지 못했어요 — 무라벨`}</title>
      <ErrorState title={`${noun} 정보를 불러오지 못했어요`} description={description} actions={retryButton} />
    </>
  );
}
