import { Button } from '../../components/Button/Button';
import { SectionNote } from './HomeSection';

interface RetryableQuery {
  isFetching: boolean;
  refetch: () => Promise<unknown>;
}

/**
 * 섹션 API 자체가 실패했을 때(네트워크 오류, 서버 오류). 홈 API 는 외부 장애를 빈 목록으로 바꿔 주므로 드문 경우다.
 * 이 섹션만 안내하고 다시 시도하게 한다. 다른 섹션은 그대로 둔다.
 */
export function SectionRetry({ what, query }: { what: string; query: RetryableQuery }) {
  return (
    <SectionNote>
      <span>{what} 정보를 불러오지 못했어요.</span>
      <Button
        loading={query.isFetching}
        onClick={() => {
          void query.refetch();
        }}
      >
        다시 시도
      </Button>
    </SectionNote>
  );
}
