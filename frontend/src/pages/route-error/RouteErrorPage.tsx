import { useEffect } from 'react';
import { useRouteError } from 'react-router';
import { Button } from '../../components/Button/Button';
import { ErrorState } from '../../components/ErrorState/ErrorState';

/** 렌더링 중 예외가 나면 라우터가 이 화면을 그린다(루트 라우트의 errorElement). */
export function RouteErrorPage() {
  const error = useRouteError();

  useEffect(() => {
    console.error('화면 렌더링 중 오류', error);
  }, [error]);

  return (
    <>
      <title>화면을 표시하지 못했어요 — 무라벨</title>
      <ErrorState
        title="화면을 표시하지 못했어요"
        description="페이지를 새로고침해 주세요. 같은 문제가 계속되면 잠시 뒤에 다시 시도해 주세요."
        actions={
          <Button
            variant="primary"
            onClick={() => {
              window.location.reload();
            }}
          >
            새로고침
          </Button>
        }
      />
    </>
  );
}
