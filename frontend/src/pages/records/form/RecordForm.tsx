import { useId, useRef, useState, type KeyboardEvent, type ReactNode, type SubmitEvent } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { Link, useLocation, useNavigate } from 'react-router';
import type { RecordResponse } from '../../../api/generated/model';
import { Announcer } from '../../../components/Announcer/Announcer';
import { Button, ButtonRouterLink } from '../../../components/Button/Button';
import { FormField } from '../../../components/FormField/FormField';
import { TextAreaField } from '../../../components/FormField/TextAreaField';
import { FormMessage } from '../../../components/FormMessage/FormMessage';
import { SegmentedControl } from '../../../components/SegmentedControl/SegmentedControl';
import { StarRatingInput } from '../../../components/StarRatingInput/StarRatingInput';
import { loginHrefReturningTo, recordHref } from '../../../lib/contentLinks';
import { DRAFT_TTL_DAYS } from '../../../lib/draftStorage';
import { fieldErrorsFrom } from '../../../lib/fieldErrors';
import { IMMERSION_LABELS, STORY_LABELS, TASTE_LABELS } from '../../../lib/recordLabels';
import { useFocusAfterRender } from '../../../lib/useFocusAfterRender';
import { listHrefFrom, savedState, withoutNotice } from '../historyState';
import { invalidateRecordViews } from '../recordQueries';
import { EmotionPicker } from './EmotionPicker';
import {
  CONTENT_FIELDS,
  RATING_MAX,
  RATING_STEP,
  RECORD_FIELDS,
  TEXT_MAX,
  toRecordRequest,
  validateRecord,
  type RecordField,
  type RecordFormErrors,
  type RecordFormValues,
} from './formValues';
import styles from './RecordForm.module.css';
import { RecordPreview } from './RecordPreview';
import { saveFailureFrom, type SaveFailure } from './saveFailure';
import { ExpiredNotice, failureText, MY_RECORDS_HREF, SaveFailureNotice } from './SaveFailureNotice';
import { TitlePicker } from './TitlePicker';
import { useDraftAutosave } from './useDraftAutosave';
import { useSaveRecord } from './useSaveRecord';

export const LEGACY_LINK_MESSAGE =
  '이 감상평은 지금 쓰지 않는 예전 방식으로 작품에 연결되어 있어요. 저장하면 작품 연결이 풀리고 포스터가 사라져요. 작품을 다시 고르면 새로 연결돼요.';

interface RecordFormProps {
  authorId: number;
  /** 쓰는 동안 로그인이 만료됐는지. 폼은 그대로 두고 안내만 한다. */
  expired: boolean;
  /** 수정할 기록. 새로 쓰면 null. */
  record: RecordResponse | null;
  /** 임시 저장과 비교할 처음 값(빈 폼이나 저장된 기록) */
  baseline: RecordFormValues;
  /** 화면에 채울 값(baseline 이나 이어 쓸 임시 저장) */
  start: RecordFormValues;
}

/**
 * 감상평 작성·수정 폼(design-direction 4-2 "티켓 발권"). 기억나는 순서로 묻고, 넓은 화면에서는 옆의 티켓이 함께 채워진다.
 * 클라이언트 검사는 바로 알려 주기 위한 것이고 최종 판단은 서버다.
 */
export function RecordForm({ authorId, expired, record, baseline, start }: RecordFormProps) {
  const location = useLocation();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const ratingLabelId = useId();
  const titleLabelId = useId();
  const moreId = useId();
  const formRef = useRef<HTMLFormElement>(null);
  const submitRef = useRef<HTMLButtonElement>(null);
  // 같은 렌더 안의 연속 제출은 saving 이 아직 false 라 ref 로 막는다.
  const submitting = useRef(false);
  const focusAfterRender = useFocusAfterRender();

  const [values, setValues] = useState(start);
  const [errors, setErrors] = useState<RecordFormErrors>({});
  const [failure, setFailure] = useState<SaveFailure | null>(null);
  const [saving, setSaving] = useState(false);
  const [moreOpen, setMoreOpen] = useState(start.goodPoints !== '' || start.badPoints !== '');
  const draft = useDraftAutosave({ userId: authorId, recordId: record?.id ?? null }, values, baseline);

  const isNew = record === null;
  /** 그만두면 갈 곳: 새로 쓰면 보던 목록, 수정이면 그 감상평. */
  const leaveLink = { to: isNew ? listHrefFrom(location.state) : recordHref(record.id), state: withoutNotice(location.state) };
  const loginHref = loginHrefReturningTo(location.pathname + location.search);
  const errorCount = RECORD_FIELDS.filter((field) => errors[field]).length;

  const save = useSaveRecord({
    authorId,
    record,
    onSaved: (saved) => {
      draft.discard();
      // 폼을 저장한 기록으로 바꿔 놓아 뒤로 가기로 저장된 폼이 다시 열리지 않게 한다.
      void navigate(recordHref(saved.id), { replace: true, state: savedState(isNew ? 'created' : 'updated', location.state) });
    },
    onFailed: (error) => {
      submitting.current = false;
      setSaving(false);
      const fieldErrors = fieldErrorsFrom<RecordField>(error, RECORD_FIELDS);
      if (fieldErrors) {
        showFieldErrors(fieldErrors);
        return;
      }
      const next = saveFailureFrom(error, isNew);
      if (next.next === 'login') draft.flush();
      if (next.next === 'writeNew') invalidateRecordViews(queryClient, [record?.content ?? null]);
      setFailure(next);
      // 저장하는 동안 비활성이라 포커스를 잃은 버튼으로 돌려준다.
      focusAfterRender(() => submitRef.current);
    },
  });

  function showFieldErrors(next: RecordFormErrors) {
    setErrors(next);
    if (next.goodPoints || next.badPoints) setMoreOpen(true);
    const first = RECORD_FIELDS.find((field) => next[field]?.length);
    if (!first) return;
    const target = CONTENT_FIELDS.some((field) => field === first) ? 'title' : first;
    focusAfterRender(() => formRef.current?.querySelector<HTMLElement>(`[data-field="${target}"]`) ?? null);
  }

  /** 값을 바꾸고, 바꾼 필드의 오류를 지운다. 다시 저장할 때 다시 검사한다. */
  function update(patch: Partial<RecordFormValues>, fields: readonly RecordField[]) {
    setValues((current) => ({ ...current, ...patch }));
    setErrors((current) =>
      fields.some((field) => current[field])
        ? (Object.fromEntries(Object.entries(current).filter(([field]) => !fields.some((changed) => changed === field))))
        : current,
    );
  }

  function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitting.current) return;
    setFailure(null);
    const clientErrors = validateRecord(values);
    const request = toRecordRequest(values);
    if (request === null || Object.keys(clientErrors).length > 0) {
      showFieldErrors(clientErrors);
      return;
    }
    setErrors({});
    submitting.current = true;
    setSaving(true);
    save.mutate(request);
  }

  /** 한 줄 입력·선택지에서 누른 Enter 로 쓰던 폼이 저장되지 않게 한다. 저장은 저장 버튼으로만 한다. */
  function handleKeyDown(event: KeyboardEvent<HTMLFormElement>) {
    if (event.key === 'Enter' && event.target instanceof HTMLInputElement) event.preventDefault();
  }

  /** 응답을 받지 못했지만 저장된 것을 확인했다. 임시 저장이 남으면 다음에 같은 글을 또 저장하게 되므로 지운다. */
  function leaveAsSaved() {
    draft.discard();
    invalidateRecordViews(queryClient, [values.content]);
    void navigate(MY_RECORDS_HREF, { replace: true });
  }

  const text = (name: 'oneLiner' | 'goodPoints' | 'badPoints') => ({
    name,
    'data-field': name,
    value: values[name],
    limit: TEXT_MAX,
    errors: errors[name],
    onChange: (event: { target: { value: string } }) => {
      update({ [name]: event.target.value }, [name]);
    },
  });

  const contentErrors = CONTENT_FIELDS.flatMap((field) => errors[field] ?? []);
  const alert = failure ? failureText(failure, draft.failed) : errorCount > 0 ? `확인할 항목이 ${String(errorCount)}개 있어요.` : null;

  return (
    <div className={styles.page}>
      <title>{`${isNew ? '감상평 등록' : '감상평 수정'} — 무라벨`}</title>
      <Link className={styles.back} {...leaveLink}>
        {isNew ? '목록으로' : '감상평으로'}
      </Link>
      <h1 className={styles.pageTitle}>{isNew ? '감상평 등록' : '감상평 수정'}</h1>
      <Announcer urgency="assertive" message={alert} />
      <Announcer message={expired && !failure ? '로그인이 만료됐어요. 화면 위쪽의 안내를 확인해 주세요.' : null} />
      {expired && !failure && <ExpiredNotice loginHref={loginHref} draftFailed={draft.failed} />}

      <div className={styles.columns}>
        <form ref={formRef} className={styles.form} noValidate onSubmit={handleSubmit} onKeyDown={handleKeyDown}>
          <fieldset className={styles.fields} disabled={saving}>
            <legend className="visually-hidden">감상평 내용</legend>
            <section className={styles.step}>
              <Question number={1} id={titleLabelId}>
                어떤 작품을 봤나요?
              </Question>
              {record && !record.content && record.thumbnailUrl && !values.content && (
                <FormMessage tone="info">{LEGACY_LINK_MESSAGE}</FormMessage>
              )}
              <TitlePicker
                value={values}
                labelledBy={titleLabelId}
                errors={contentErrors}
                onChange={(next) => {
                  update(next, CONTENT_FIELDS);
                }}
              />
            </section>

            <section className={styles.step}>
              <Question number={2} id={ratingLabelId}>
                별점을 준다면?
              </Question>
              <StarRatingInput
                labelledBy={ratingLabelId}
                name="rating"
                value={values.rating}
                max={RATING_MAX}
                step={RATING_STEP}
                errors={errors.rating}
                onChange={(rating) => {
                  update({ rating }, ['rating']);
                }}
              />
            </section>

            <section className={styles.step}>
              <EmotionPicker
                legend={<Question number={3}>어떤 감정이 남았나요?</Question>}
                value={values.emotions}
                errors={errors.emotions}
                onChange={(emotions) => {
                  update({ emotions }, ['emotions']);
                }}
              />
            </section>

            <section className={styles.step}>
              <Question number={4}>보는 동안은 어땠나요?</Question>
              <div className={styles.scales}>
                <SegmentedControl
                  legend="몰입감"
                  name="immersion"
                  options={IMMERSION_LABELS}
                  value={values.immersion}
                  errors={errors.immersion}
                  onChange={(immersion) => {
                    update({ immersion }, ['immersion']);
                  }}
                />
                <SegmentedControl
                  legend="스토리"
                  name="story"
                  options={STORY_LABELS}
                  value={values.story}
                  errors={errors.story}
                  onChange={(story) => {
                    update({ story }, ['story']);
                  }}
                />
                <SegmentedControl
                  legend="내 취향"
                  name="taste"
                  options={TASTE_LABELS}
                  value={values.taste}
                  errors={errors.taste}
                  onChange={(taste) => {
                    update({ taste }, ['taste']);
                  }}
                />
              </div>
            </section>

            <section className={styles.step}>
              <TextAreaField
                {...text('oneLiner')}
                label={
                  <Question number={5} optional>
                    한 줄로 남긴다면?
                  </Question>
                }
                rows={2}
              />
              <div>
                <button
                  type="button"
                  className={styles.more}
                  aria-expanded={moreOpen}
                  aria-controls={moreId}
                  onClick={() => {
                    setMoreOpen((open) => !open);
                  }}
                >
                  더 쓰기<span className={styles.moreHint}>좋았던 점, 아쉬웠던 점</span>
                </button>
                <div id={moreId} className={styles.moreFields} hidden={!moreOpen}>
                  <TextAreaField {...text('goodPoints')} label="좋았던 점" placeholder="인상 깊었던 장면, 대사, 연출" rows={4} />
                  <TextAreaField {...text('badPoints')} label="아쉬웠던 점" placeholder="조금 더 나았으면 했던 부분" rows={4} />
                </div>
              </div>
            </section>

            <section className={`${styles.step ?? ''} ${styles.date ?? ''}`}>
              <FormField
                label="감상일"
                type="date"
                name="watchedDate"
                data-field="watchedDate"
                min="1000-01-01"
                max="9999-12-31"
                aria-required="true"
                value={values.watchedDate}
                errors={errors.watchedDate}
                onChange={(event) => {
                  update({ watchedDate: event.target.value }, ['watchedDate']);
                }}
              />
            </section>
          </fieldset>

          <div className={styles.footer}>
            {failure && (
              <SaveFailureNotice
                failure={failure}
                recordId={record?.id ?? null}
                loginHref={loginHref}
                draftFailed={draft.failed}
                onAlreadySaved={leaveAsSaved}
              />
            )}
            <p className={styles.draftNote}>
              {draft.failed
                ? '이 브라우저에는 임시 저장할 수 없어요. 저장하기 전에 나가면 쓰던 내용이 사라져요.'
                : `쓰던 내용은 이 기기에 ${String(DRAFT_TTL_DAYS)}일 동안 임시 저장돼요. 로그아웃하면 지워져요.`}
            </p>
            <div className={styles.actions}>
              <ButtonRouterLink {...leaveLink}>취소</ButtonRouterLink>
              <Button ref={submitRef} type="submit" variant="primary" loading={saving}>
                {failure ? '다시 저장' : isNew ? '감상평 저장' : '수정한 내용 저장'}
              </Button>
            </div>
          </div>
        </form>
        <RecordPreview values={values} />
      </div>
    </div>
  );
}

interface QuestionProps {
  number: number;
  id?: string;
  optional?: boolean;
  children: ReactNode;
}

/** 단계의 질문. 번호는 실제 순서라 보이지만, 읽을 때는 질문만 읽히게 한다. */
function Question({ number, id, optional = false, children }: QuestionProps) {
  return (
    <span className={styles.question}>
      <span className={styles.number} aria-hidden="true">
        {number}
      </span>
      <span id={id}>{children}</span>
      {optional && <span className={styles.optional}>(선택)</span>}
    </span>
  );
}
