import { useQuery, useQueryClient } from '@tanstack/react-query';
import { getGetMyStatsQueryKey, getMyStats } from '../../api/generated/my-page/my-page';
import { confirmSession } from '../../auth/session';

/**
 * 내 통계. 쿼리 키에 사용자를 넣어 다른 사용자의 통계가 캐시에서 보이지 않게 하고, 부르기 전에 로그인한 사용자를 다시 확인한다
 * (그사이 다른 탭에서 다른 사용자로 로그인했으면 키가 바뀌어 새로 부른다).
 */
export function useMyStats(userId: number) {
  const queryClient = useQueryClient();
  return useQuery({
    queryKey: [...getGetMyStatsQueryKey(), { viewer: userId }],
    queryFn: async ({ signal }) => {
      await confirmSession(queryClient);
      return getMyStats({ signal });
    },
  });
}
