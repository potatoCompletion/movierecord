import { useMutation, useQueryClient } from '@tanstack/react-query';
import { updateMyNickname } from '../../api/generated/my-page/my-page';
import { confirmSameUser } from '../../auth/confirmSameUser';
import { currentUserQueryKey } from '../../auth/session';
import { invalidateAuthorNames } from '../records/recordQueries';

interface ChangeNicknameOptions {
  userId: number;
  onSaved: () => void;
  onFailed: (error: unknown) => void;
}

/** 닉네임 저장. 응답(바뀐 현재 사용자)으로 /api/me 캐시를 바꿔 헤더에 바로 반영한다. */
export function useChangeNickname({ userId, onSaved, onFailed }: ChangeNicknameOptions) {
  const queryClient = useQueryClient();
  return useMutation({
    networkMode: 'always',
    retry: false,
    mutationFn: async (nickname: string) => {
      await confirmSameUser(queryClient, userId);
      return updateMyNickname({ nickname });
    },
    onSuccess: async (user) => {
      // 저장 전에 보낸 /api/me 가 늦게 와서 예전 닉네임으로 되돌리지 않게 한다.
      await queryClient.cancelQueries({ queryKey: currentUserQueryKey });
      queryClient.setQueryData(currentUserQueryKey, user);
      invalidateAuthorNames(queryClient);
      onSaved();
    },
    onError: onFailed,
  });
}
