import { useParams } from 'react-router';
import { useGetPerson } from '../../api/generated/person/person';
import type { PersonDetail } from '../../api/generated/model';
import { isApiError } from '../../api/http';
import { Button, ButtonRouterLink } from '../../components/Button/Button';
import { DetailHero, type DetailHeroMeta } from '../../components/DetailHero/DetailHero';
import { ErrorState } from '../../components/ErrorState/ErrorState';
import { PosterCard } from '../../components/PosterCard/PosterCard';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { departmentLabel, formatBirthday, parseTmdbId } from '../../lib/format';
import styles from './PersonPage.module.css';

const SKELETON_POSTERS = 12;

export function PersonPage() {
  const personId = parseTmdbId(useParams().personId);
  if (personId === null) return <PersonNotFound />;
  // key 로 인물이 바뀔 때 상태(재시도 중 표시 등)를 새로 시작한다.
  return <PersonView key={personId} personId={personId} />;
}

function PersonView({ personId }: { personId: number }) {
  const query = useGetPerson(personId);

  if (query.isError) {
    return (
      <PersonError
        error={query.error}
        retrying={query.isFetching}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }
  if (query.isPending) return <PersonSkeleton />;
  return <PersonContent person={query.data} />;
}

function PersonContent({ person }: { person: PersonDetail }) {
  const meta: DetailHeroMeta[] = [];
  if (person.knownForDepartment) meta.push({ term: '분야', detail: departmentLabel(person.knownForDepartment) });
  if (person.birthday) meta.push({ term: '생년월일', detail: formatBirthday(person.birthday) });

  const paragraphs = (person.biography ?? '')
    .split(/\n\s*\n/)
    .map((paragraph) => paragraph.trim())
    .filter(Boolean);

  return (
    <article>
      <title>{`${person.name} — 무라벨`}</title>
      <DetailHero
        variant="person"
        title={person.name}
        imageUrl={person.profileUrl}
        imageAlt={`${person.name} 프로필 사진`}
        meta={meta}
      >
        {paragraphs.length > 0 && (
          <div className={styles.biography}>
            {paragraphs.map((paragraph, index) => (
              // 소개 문단은 순서가 바뀌지 않는 정적 텍스트라 인덱스를 key 로 쓴다.
              <p key={index}>{paragraph}</p>
            ))}
          </div>
        )}
      </DetailHero>

      {person.filmography.length > 0 && (
        <section className={styles.filmography} aria-labelledby="filmography-title">
          <div className={styles.sectionHeader}>
            <h2 id="filmography-title" className={styles.sectionTitle}>
              필모그래피
            </h2>
            <p className={styles.count}>{person.filmography.length}편</p>
          </div>
          <ul className={styles.grid}>
            {person.filmography.map((item) => (
              <li key={`${item.mediaType}-${item.tmdbId}`}>
                <PosterCard
                  variant="filmography"
                  tmdbId={item.tmdbId}
                  mediaType={item.mediaType}
                  title={item.title}
                  year={item.year}
                  posterUrl={item.posterUrl}
                />
              </li>
            ))}
          </ul>
        </section>
      )}
    </article>
  );
}

function PersonSkeleton() {
  return (
    <div aria-busy="true">
      <p role="status" className="visually-hidden">
        인물 정보를 불러오는 중이에요
      </p>
      <div className={styles.skeletonStage}>
        <div className={styles.skeletonInner}>
          <Skeleton className={styles.skeletonPortrait} />
          <div className={styles.skeletonLines}>
            <Skeleton shape="text" style={{ width: '55%', height: '2.5rem' }} />
            <Skeleton shape="text" style={{ width: '35%' }} />
          </div>
        </div>
      </div>
      <div className={styles.filmography}>
        <div className={styles.sectionHeader}>
          <Skeleton shape="text" style={{ width: '8rem', height: '1.5rem' }} />
        </div>
        <ul className={styles.grid}>
          {Array.from({ length: SKELETON_POSTERS }, (_, index) => (
            <li key={index}>
              <Skeleton className={styles.skeletonPoster} />
            </li>
          ))}
        </ul>
      </div>
    </div>
  );
}

function PersonNotFound() {
  return (
    <>
      <title>인물을 찾을 수 없어요 — 무라벨</title>
      <ErrorState
        status={404}
        title="인물을 찾을 수 없어요"
        description="주소가 바뀌었거나 TMDB에서 삭제된 인물일 수 있어요. 홈에서 다시 검색해 주세요."
        actions={<ButtonRouterLink to="/">홈으로 가기</ButtonRouterLink>}
      />
    </>
  );
}

interface PersonErrorProps {
  error: unknown;
  retrying: boolean;
  onRetry: () => void;
}

function PersonError({ error, retrying, onRetry }: PersonErrorProps) {
  const apiError = isApiError(error) ? error : undefined;

  // 상태 코드만으로 판단하지 않는다. Problem 본문 없는 404(프록시 라우팅 실수 등)는 아래 일반 오류로 보낸다.
  if (apiError?.problem?.code === 'CONTENT_NOT_FOUND') return <PersonNotFound />;

  const retryButton = (
    <Button variant="primary" loading={retrying} onClick={onRetry}>
      다시 시도
    </Button>
  );

  if (apiError?.status === 503) {
    const wait = apiError.retryAfterSeconds;
    return (
      <>
        <title>잠시 후 다시 시도해 주세요 — 무라벨</title>
        <ErrorState
          status={503}
          title="인물 정보를 잠시 불러올 수 없어요"
          description={
            wait !== undefined && wait > 0
              ? `영화 정보 제공처(TMDB)가 응답하지 않고 있어요. ${String(wait)}초 뒤에 다시 시도해 주세요.`
              : '영화 정보 제공처(TMDB)가 응답하지 않고 있어요. 잠시 뒤에 다시 시도해 주세요.'
          }
          actions={retryButton}
        />
      </>
    );
  }

  const description =
    apiError?.status === 0
      ? '네트워크에 연결되어 있는지 확인한 뒤 다시 시도해 주세요.'
      : (apiError?.problem?.detail ?? '일시적인 오류예요. 잠시 뒤에 다시 시도해 주세요.');

  return (
    <>
      <title>인물 정보를 불러오지 못했어요 — 무라벨</title>
      <ErrorState title="인물 정보를 불러오지 못했어요" description={description} actions={retryButton} />
    </>
  );
}
