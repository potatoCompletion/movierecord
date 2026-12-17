import { useMutation, useQueryClient } from '@tanstack/react-query';
import type { RecordRequest, RecordResponse } from '../../../api/generated/model';
import { createRecord, updateRecord } from '../../../api/generated/records/records';
import { confirmSameUser } from '../../../auth/confirmSameUser';
import { cacheSavedRecord } from '../recordQueries';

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
      await confirmSameUser(queryClient, authorId);
      return record ? updateRecord(record.id, request) : createRecord(request);
    },
    onSuccess: (saved) => {
      cacheSavedRecord(queryClient, saved, record, authorId);
      onSaved(saved);
    },
    onError: onFailed,
  });
}
