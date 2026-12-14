import { ButtonRouterLink } from '../../components/Button/Button';
import { ErrorState } from '../../components/ErrorState/ErrorState';

export function NotFoundPage() {
  return (
    <>
      <title>페이지를 찾을 수 없어요 — 무라벨</title>
      <ErrorState
        status={404}
        title="페이지를 찾을 수 없어요"
        description="주소가 맞는지 확인해 주세요."
        actions={<ButtonRouterLink to="/">홈으로 가기</ButtonRouterLink>}
      />
    </>
  );
}
