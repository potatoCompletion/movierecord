import { useEffect, useState } from 'react';
import { useLocation, useNavigate } from 'react-router';
import { Announcer } from '../../components/Announcer/Announcer';
import { FormMessage } from '../../components/FormMessage/FormMessage';
import { NOTICE_MESSAGES, noticeFrom, withoutNotice, type RecordNotice } from './historyState';
import styles from './RecordNoticeMessage.module.css';

/** 앞 화면에서 한 일(저장·수정·삭제)의 결과를 한 번만 보이고 읽어 준다. 목록과 상세가 함께 쓴다. */
export function RecordNoticeMessage() {
  const notice = useNoticeOnce();
  return (
    <>
      <Announcer message={notice && NOTICE_MESSAGES[notice]} />
      {notice && (
        <div className={styles.notice}>
          <FormMessage tone={notice === 'alreadyDeleted' ? 'info' : 'success'}>{NOTICE_MESSAGES[notice]}</FormMessage>
        </div>
      )}
    </>
  );
}

/**
 * 넘어온 안내를 한 번만 돌려준다. history state 는 새로고침해도 남으므로 읽은 뒤 바로 지운다.
 * 주소(기록이나 목록 조건)가 바뀌면 안내를 거둔다.
 */
function useNoticeOnce(): RecordNotice | null {
  const location = useLocation();
  const navigate = useNavigate();
  const address = location.pathname + location.search;
  const [received] = useState(() => ({ notice: noticeFrom(location.state), address }));
  const pending = noticeFrom(location.state) !== null;

  useEffect(() => {
    if (!pending) return;
    void navigate(address, { replace: true, state: withoutNotice(location.state), preventScrollReset: true });
  }, [pending, navigate, address, location.state]);

  return received.address === address ? received.notice : null;
}
