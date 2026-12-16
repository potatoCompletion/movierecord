import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Link, useLocation, useNavigate, useParams } from 'react-router';
import type { RecordResponse } from '../../api/generated/model';
import { deleteRecord, getGetRecordQueryKey } from '../../api/generated/records/records';
import { problemCode } from '../../api/http';
import { useSession } from '../../auth/session';
import { Button, ButtonRouterLink } from '../../components/Button/Button';
import { EmotionBadges } from '../../components/EmotionBadges/EmotionBadges';
import { StubPoster } from '../../components/RecordStub/StubPoster';
import paper from '../../components/RecordStub/stubPaper.module.css';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { detailHref, loginHrefReturningTo, recordEditHref } from '../../lib/contentLinks';
import { formatKoreanDate, formatRating, parseRecordId } from '../../lib/format';
import { IMMERSION_LABELS, STORY_LABELS, TASTE_LABELS } from '../../lib/recordLabels';
import { DeleteRecordDialog } from './DeleteRecordDialog';
import { listHrefFrom, noticeFrom, noticeState, withoutNotice, type RecordNotice } from './historyState';
import { RecordNotFound, RecordsLoadError } from './RecordErrors';
import { RecordNoticeMessage } from './RecordNoticeMessage';
import { invalidateRecordViews, useRecord } from './recordQueries';
import styles from './RecordPage.module.css';

/** 감상평 상세(`/records/:recordId`). */
export function RecordPage() {
  const recordId = parseRecordId(useParams().recordId);
  const listHref = listHrefFrom(useLocation().state);
  if (recordId === null) return <RecordNotFound listHref={listHref} />;
  // key 로 기록이 바뀔 때 삭제 확인 창 같은 상태를 새로 시작한다.
  return <RecordView key={recordId} recordId={recordId} listHref={listHref} />;
}

/** 삭제 확인 창을 연 기록과, 닫으면 포커스를 돌려줄 버튼. */
interface DeleteTarget {
  record: RecordResponse;
  trigger: HTMLElement;
}

function RecordView({ recordId, listHref }: { recordId: number; listHref: string }) {
  const query = useRecord(recordId, useSession());
  const [deleteTarget, setDeleteTarget] = useState<DeleteTarget | null>(null);

  return (
    <>
      <div className={styles.noticeRow}>
        <RecordNoticeMessage />
      </div>
      <RecordBody
        query={query}
        listHref={listHref}
        onDelete={(record, trigger) => {
          setDeleteTarget({ record, trigger });
        }}
      />
      {/* 삭제 중 로그인이 만료되면 위 조회가 비로그인으로 다시 시작되므로, 확인 창은 조회 상태와 관계없이 여기 둔다. */}
      {deleteTarget && (
        <DeleteRecord
          target={deleteTarget}
          listHref={listHref}
          onClose={() => {
            setDeleteTarget(null);
          }}
        />
      )}
    </>
  );
}

interface RecordBodyProps {
  query: ReturnType<typeof useRecord>;
  listHref: string;
  onDelete: (record: RecordResponse, trigger: HTMLElement) => void;
}

function RecordBody({ query, listHref, onDelete }: RecordBodyProps) {
  if (query.isError) {
    // 상태 코드만으로 판단하지 않는다. Problem 본문 없는 404(프록시 라우팅 실수 등)는 일반 오류로 보낸다.
    if (problemCode(query.error) === 'RECORD_NOT_FOUND') return <RecordNotFound listHref={listHref} />;
    return (
      <RecordsLoadError
        error={query.error}
        retrying={query.isFetching}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }
  if (query.isPending) return <RecordSkeleton />;
  return <RecordDetail record={query.data} listHref={listHref} onDelete={onDelete} />;
}

function DeleteRecord({ target, listHref, onClose }: { target: DeleteTarget; listHref: string; onClose: () => void }) {
  const { record, trigger } = target;
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const location = useLocation();
  const removed = useRef(false);

  function leaveTo(notice: RecordNotice) {
    removed.current = true;
    invalidateRecordViews(queryClient, [record.content]);
    // 지운 상세를 목록으로 바꿔 놓아 뒤로 가기로 돌아오지 않게 한다.
    void navigate(listHref, { replace: true, state: noticeState(notice) });
  }

  const mutation = useMutation({
    mutationFn: () => deleteRecord(record.id),
    onSuccess: () => {
      leaveTo('deleted');
    },
    onError: (error) => {
      const code = problemCode(error);
      if (code === 'RECORD_NOT_FOUND') leaveTo('alreadyDeleted');
      // 권한이 바뀐 것이므로 상세를 다시 받아 수정·삭제 버튼을 지금 상태에 맞춘다.
      if (code === 'RECORD_FORBIDDEN') void queryClient.invalidateQueries({ queryKey: getGetRecordQueryKey(record.id) });
    },
  });

  // 상세가 화면에서 사라진 뒤에 캐시를 지운다(보이는 동안 지우면 없는 기록을 다시 요청한다).
  useEffect(
    () => () => {
      if (removed.current) queryClient.removeQueries({ queryKey: getGetRecordQueryKey(record.id) });
    },
    [queryClient, record.id],
  );

  return (
    <DeleteRecordDialog
      title={record.title}
      // 이미 지워진 기록(404)은 목록으로 가는 중이라 오류로 보이지 않는다.
      error={problemCode(mutation.error) === 'RECORD_NOT_FOUND' ? null : mutation.error}
      deleting={mutation.isPending || mutation.isSuccess || problemCode(mutation.error) === 'RECORD_NOT_FOUND'}
      loginHref={loginHrefReturningTo(location.pathname + location.search)}
      returnFocus={trigger}
      onConfirm={() => {
        mutation.mutate();
      }}
      onClose={onClose}
    />
  );
}

interface RecordDetailProps {
  record: RecordResponse;
  listHref: string;
  onDelete: (record: RecordResponse, trigger: HTMLElement) => void;
}

/** 기록 한 장. 고른 값은 티켓에, 직접 쓴 글은 그 아래에 둔다. 값이 없는 글은 자리를 두지 않는다. */
function RecordDetail({ record, listHref, onDelete }: RecordDetailProps) {
  const location = useLocation();
  // 방금 새로 저장했으면 감상일을 날인처럼 찍는다(움직임 줄이기면 하지 않는다. RecordPage.module.css).
  const [justSaved] = useState(() => noticeFrom(location.state) === 'created');
  return (
    <article className={styles.page}>
      <title>{`${record.title} 감상평 — 무라벨`}</title>
      <Link className={styles.back} to={listHref}>
        목록으로
      </Link>
      <div className={`${paper.ticket} ${styles.ticket}`} data-emotion={record.emotions[0]}>
        <div className={`${paper.posterPart} ${styles.posterPart}`}>
          <StubPoster url={record.thumbnailUrl} loading="eager" />
        </div>
        <div className={`${paper.bodyPart} ${styles.body}`}>
          <h1 className={styles.title}>{record.title}</h1>
          <p className={styles.rating}>
            <span className={styles.star} aria-hidden="true">
              ★
            </span>
            <span className="visually-hidden">별점 </span>
            {formatRating(record.rating)}
            <span className={styles.ratingMax}>
              <span aria-hidden="true">/5</span>
              <span className="visually-hidden"> (5점 만점)</span>
            </span>
          </p>
          <EmotionBadges emotions={record.emotions} />
          <dl className={styles.facts}>
            <Fact term="감상일">
              <time className={styles.watchedDate} data-stamped={justSaved || undefined} dateTime={record.watchedDate}>
                {formatKoreanDate(record.watchedDate)}
              </time>
            </Fact>
            <Fact term="작성자">{record.nickname}</Fact>
            <Fact term="몰입감">{IMMERSION_LABELS[record.immersion]}</Fact>
            <Fact term="스토리">{STORY_LABELS[record.story]}</Fact>
            <Fact term="내 취향">{TASTE_LABELS[record.taste]}</Fact>
          </dl>
        </div>
      </div>

      <div className={styles.words}>
        <Words title="한줄평" text={record.oneLiner} lead />
        <Words title="좋았던 점" text={record.goodPoints} />
        <Words title="아쉬웠던 점" text={record.badPoints} />
      </div>

      {(record.content || record.editable) && (
        <div className={styles.actions}>
          {record.content && (
            <ButtonRouterLink to={detailHref(record.content.mediaType, record.content.tmdbId)}>작품 상세 보기</ButtonRouterLink>
          )}
          {record.editable && (
            <span className={styles.ownerActions}>
              <ButtonRouterLink to={recordEditHref(record.id)} state={withoutNotice(location.state)}>
                수정
              </ButtonRouterLink>
              <Button
                variant="danger"
                aria-haspopup="dialog"
                onClick={(event) => {
                  onDelete(record, event.currentTarget);
                }}
              >
                삭제
              </Button>
            </span>
          )}
        </div>
      )}
    </article>
  );
}

function Fact({ term, children }: { term: string; children: ReactNode }) {
  return (
    <div className={styles.fact}>
      <dt>{term}</dt>
      <dd>{children}</dd>
    </div>
  );
}

/** 사용자가 쓴 글. 텍스트로만 그리고(HTML 로 해석하지 않는다) 줄바꿈은 그대로 둔다. 없으면 그리지 않는다. */
function Words({ title, text, lead = false }: { title: string; text: string | null | undefined; lead?: boolean }) {
  if (!text) return null;
  return (
    <section className={styles.wordsSection} data-lead={lead || undefined}>
      <h2 className={styles.wordsTitle}>{title}</h2>
      <p className={styles.wordsText}>{text}</p>
    </section>
  );
}

function RecordSkeleton() {
  return (
    <div className={styles.page} aria-busy="true">
      <title>불러오는 중 — 무라벨</title>
      <p role="status" className="visually-hidden">
        감상평을 불러오는 중이에요
      </p>
      <div className={styles.back}>
        <Skeleton shape="text" style={{ width: '4rem' }} />
      </div>
      <Skeleton className={styles.ticketSkeleton} />
      <div className={styles.words}>
        <Skeleton shape="text" style={{ width: '60%', height: '1.75rem' }} />
        <Skeleton shape="text" style={{ width: '40%' }} />
      </div>
    </div>
  );
}
