import { useMutation, useQueryClient, type QueryClient } from '@tanstack/react-query';
import type { CurrentUser, RecordRequest, RecordResponse } from '../../../api/generated/model';
import { createRecord, updateRecord } from '../../../api/generated/records/records';
import { ApiError } from '../../../api/http';
import { currentUserQueryKey, fetchCurrentUser } from '../../../auth/session';
import { cacheSavedRecord } from '../recordQueries';
import { NotSentError } from './saveFailure';

/**
 * 로그인이 만료된 채 열려 있던 폼을 다른 탭에서 로그인한 뒤 저장할 때, 같은 사용자인지 먼저 확인한다. 확인하지 않으면 그사이 로그인한
 * 다른 사용자의 기록으로 저장된다. 만료되지 않았으면 요청을 더하지 않는다.
 */
async function confirmAuthor(queryClient: QueryClient, authorId: number): Promise<void> {
  if (queryClient.getQueryData<CurrentUser | null>(currentUserQueryKey) !== null) return;
  let user: CurrentUser | null;
  try {
    user = await queryClient.query({
      queryKey: currentUserQueryKey,
      queryFn: ({ signal }) => fetchCurrentUser(signal),
      staleTime: 0,
    });
  } catch (cause) {
    throw new NotSentError('로그인 상태를 확인하지 못했습니다', { cause });
  }
  if (user?.id !== authorId) throw new ApiError(401, undefined);
}

interface SaveOptions {
  authorId: number;
  /** 수정할 기록. 새로 쓰면 null. */
  record: RecordResponse | null;
  onSaved: (saved: RecordResponse) => void;
  onFailed: (error: unknown) => void;
}

/** 기록 저장. 자동으로 다시 보내지 않고, 연결이 끊겼으면 기다렸다 보내지 않고 바로 실패로 알린다(networkMode). */
export function useSaveRecord({ authorId, record, onSaved, onFailed }: SaveOptions) {
  const queryClient = useQueryClient();
  return useMutation({
    networkMode: 'always',
    retry: false,
    mutationFn: async (request: RecordRequest) => {
      await confirmAuthor(queryClient, authorId);
      return record ? updateRecord(record.id, request) : createRecord(request);
    },
    onSuccess: (saved) => {
      cacheSavedRecord(queryClient, saved, record, authorId);
      onSaved(saved);
    },
    onError: onFailed,
  });
}
