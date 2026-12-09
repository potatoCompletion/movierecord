import { useEffect, useState } from 'react';

interface AnnouncerProps {
  /** 읽어 줄 문장. null 이면 비운다. */
  message: string | null | undefined;
  /** assertive: 오류(role="alert"), polite: 안내(role="status"). */
  urgency?: 'assertive' | 'polite';
}

/** 라이브 영역이 접근성 트리에 먼저 들어간 뒤 내용을 넣기 위한 지연. */
const ANNOUNCE_DELAY_MS = 50;

/**
 * 화면 밖(visually-hidden)에 항상 있는 라이브 영역. 폼 수준 안내·오류를 스크린리더에 읽히는 유일한 방법이다.
 *
 * 라이브 영역은 내용이 "바뀔 때" 읽힌다. 처음 그릴 때부터 들어 있는 내용(클라이언트 라우팅으로 막 들어온 화면의 쿼리 안내 등)은
 * 읽히지 않으므로, 영역을 빈 채로 먼저 그리고 내용은 다음 틱에 넣는다. 보이는 안내(FormMessage)는 따로 그리고 역할을 두지 않으며
 * 포커스도 옮기지 않는다(같은 문장이 두 번 읽히지 않게).
 */
export function Announcer({ message, urgency = 'polite' }: AnnouncerProps) {
  const [announced, setAnnounced] = useState<string | null>(null);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setAnnounced(message ?? null);
    }, ANNOUNCE_DELAY_MS);
    return () => {
      window.clearTimeout(timer);
    };
  }, [message]);

  return (
    <div className="visually-hidden" role={urgency === 'assertive' ? 'alert' : 'status'}>
      {announced}
    </div>
  );
}
