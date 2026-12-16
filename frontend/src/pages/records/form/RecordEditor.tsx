import { useState } from 'react';
import type { RecordResponse } from '../../../api/generated/model';
import { Button } from '../../../components/Button/Button';
import { removeDraft, type DraftSlot } from '../../../lib/draftStorage';
import { loadRecordDraft, type RecordDraft } from './draftValues';
import { linkedContent, sameValues, type RecordFormValues } from './formValues';
import { RecordForm } from './RecordForm';
import styles from './RecordForm.module.css';

interface RecordEditorProps {
  authorId: number;
  expired: boolean;
  record: RecordResponse | null;
  baseline: RecordFormValues;
}

/**
 * 임시 저장이 있으면 폼보다 먼저 이어 쓸지 묻는다. 답하기 전에는 폼을 열지 않으므로 임시 저장을 덮어쓰지 않는다.
 * 호출하는 쪽은 사용자·기록·쿼리가 바뀌면 key 로 새로 시작하게 한다.
 */
export function RecordEditor({ authorId, expired, record, baseline: initialBaseline }: RecordEditorProps) {
  const slot: DraftSlot = { userId: authorId, recordId: record?.id ?? null };
  const [baseline] = useState(initialBaseline);
  const [draft] = useState(() => {
    const found = loadRecordDraft(slot);
    return found && !sameValues(found.values, baseline) ? found : null;
  });
  const [start, setStart] = useState(draft ? null : baseline);

  if (draft && start === null) {
    return (
      <DraftPrompt
        draft={draft}
        baseline={baseline}
        isNew={record === null}
        onContinue={() => {
          setStart(draft.values);
        }}
        onDiscard={() => {
          removeDraft(slot);
          setStart(baseline);
        }}
      />
    );
  }
  return <RecordForm authorId={authorId} expired={expired} record={record} baseline={baseline} start={start ?? baseline} />;
}

interface DraftPromptProps {
  draft: RecordDraft;
  baseline: RecordFormValues;
  isNew: boolean;
  onContinue: () => void;
  onDiscard: () => void;
}

const savedAtFormat = new Intl.DateTimeFormat('ko-KR', { month: 'long', day: 'numeric', hour: 'numeric', minute: '2-digit' });

function DraftPrompt({ draft, baseline, isNew, onContinue, onDiscard }: DraftPromptProps) {
  return (
    <section className={styles.prompt} aria-labelledby="draft-title">
      <title>{`${isNew ? '감상평 등록' : '감상평 수정'} — 무라벨`}</title>
      <h1 id="draft-title" className={styles.promptTitle}>
        작성 중이던 감상평이 있어요
      </h1>
      <p className={styles.promptDraft}>
        <span className={styles.promptWork}>{draft.values.title.trim() === '' ? '제목 없음' : draft.values.title}</span>
        <span className={styles.promptTime}>{savedAtFormat.format(draft.savedAt)}에 임시 저장</span>
      </p>
      <p className={styles.promptText}>{discardText(draft.values, baseline, isNew)}</p>
      <div className={styles.actions}>
        <Button onClick={onDiscard}>새로 쓰기</Button>
        <Button variant="primary" onClick={onContinue}>
          이어서 쓰기
        </Button>
      </div>
    </section>
  );
}

/** "새로 쓰기"를 고르면 무엇이 열리고 무엇이 지워지는지. 다른 작품에서 "감상평 남기기"로 들어왔으면 그 작품 이름을 적는다. */
function discardText(draft: RecordFormValues, baseline: RecordFormValues, isNew: boolean): string {
  if (!isNew) return '새로 쓰기를 누르면 임시 저장을 지우고 저장된 감상평에서 다시 시작해요.';
  const requested = linkedContent(baseline);
  const drafted = linkedContent(draft);
  const isSameWork = requested?.tmdbId === drafted?.tmdbId && requested?.mediaType === drafted?.mediaType;
  return requested && !isSameWork
    ? `새로 쓰기를 누르면 임시 저장을 지우고 「${requested.title}」 감상평을 시작해요.`
    : '새로 쓰기를 누르면 임시 저장을 지우고 처음부터 시작해요.';
}
