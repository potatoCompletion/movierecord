import { useCallback, useEffect, useRef, useState } from 'react';
import { removeDraft, writeDraft, type DraftSlot } from '../../../lib/draftStorage';
import { sameValues, type RecordFormValues } from './formValues';

/** 입력이 멈춘 뒤 임시 저장까지의 지연. */
const AUTOSAVE_DELAY_MS = 400;

interface DraftAutosave {
  /** 마지막 임시 저장이 실패했는지(저장소 차단·용량 초과). */
  failed: boolean;
  /** 미뤄 둔 임시 저장을 지금 쓴다. */
  flush: () => void;
  /** 임시 저장을 지우고 더 쓰지 않는다(기록을 저장했거나 이미 저장된 것을 확인한 뒤). */
  discard: () => void;
}

/**
 * 폼의 값을 임시 저장한다. 처음 값(baseline)과 같으면 남길 것이 없으므로 지운다.
 * 화면을 떠나거나 탭을 숨길 때는 지연을 기다리지 않고 쓴다. 임시 저장이 있으면 이어 쓸지 물은 뒤에만 이 훅을 쓴다(RecordEditor).
 */
export function useDraftAutosave(slot: DraftSlot, values: RecordFormValues, baseline: RecordFormValues): DraftAutosave {
  const { userId, recordId } = slot;
  const [openedAt] = useState(() => Date.now());
  const [failed, setFailed] = useState(false);
  const pending = useRef<RecordFormValues | null>(null);
  const stopped = useRef(false);

  const flush = useCallback(() => {
    const next = pending.current;
    pending.current = null;
    if (next === null || stopped.current) return;
    if (sameValues(next, baseline)) {
      removeDraft({ userId, recordId });
      return;
    }
    setFailed(!writeDraft({ userId, recordId }, next, openedAt));
  }, [userId, recordId, baseline, openedAt]);

  useEffect(() => {
    pending.current = values;
    const timer = window.setTimeout(flush, AUTOSAVE_DELAY_MS);
    return () => {
      window.clearTimeout(timer);
    };
  }, [values, flush]);

  useEffect(() => {
    const onHidden = () => {
      if (document.visibilityState === 'hidden') flush();
    };
    window.addEventListener('pagehide', flush);
    document.addEventListener('visibilitychange', onHidden);
    return () => {
      window.removeEventListener('pagehide', flush);
      document.removeEventListener('visibilitychange', onHidden);
      flush();
    };
  }, [flush]);

  const discard = useCallback(() => {
    stopped.current = true;
    removeDraft({ userId, recordId });
  }, [userId, recordId]);

  return { failed, flush, discard };
}
