import { useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState } from 'react';
import type { NicknameAvailability } from '../../api/generated/model';
import { checkMyNicknameAvailability } from '../../api/generated/my-page/my-page';
import { confirmSameUser } from '../../auth/confirmSameUser';

type NicknameCheck =
  | { status: 'idle' | 'checking' }
  | { status: 'done'; result: NicknameAvailability }
  | { status: 'failed'; error: unknown };

/**
 * 닉네임 중복 확인. 가장 최근에 시작한 확인의 결과만 남긴다. 다시 확인하거나 reset(입력이 바뀜)하면 앞선 요청을 끊고,
 * 이미 오던 응답도 버린다. 로그인이 만료된 채 열려 있었으면 저장할 때처럼 같은 사용자로 다시 로그인했는지부터 본다.
 */
export function useNicknameCheck(userId: number) {
  const queryClient = useQueryClient();
  const [check, setCheck] = useState<NicknameCheck>({ status: 'idle' });
  const latest = useRef<AbortController | null>(null);

  useEffect(
    () => () => {
      latest.current?.abort();
      latest.current = null;
    },
    [],
  );

  function reset() {
    latest.current?.abort();
    latest.current = null;
    setCheck({ status: 'idle' });
  }

  async function start(nickname: string) {
    latest.current?.abort();
    const controller = new AbortController();
    latest.current = controller;
    setCheck({ status: 'checking' });
    let next: NicknameCheck;
    try {
      await confirmSameUser(queryClient, userId);
      next = { status: 'done', result: await checkMyNicknameAvailability({ nickname }, { signal: controller.signal }) };
    } catch (error) {
      next = { status: 'failed', error };
    }
    if (latest.current === controller) setCheck(next);
  }

  return { check, start, reset };
}
