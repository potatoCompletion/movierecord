import { useRef, type SubmitEvent } from 'react';
import { useNavigate, useSearchParams } from 'react-router';
import { useSearch } from '../../api/generated/search/search';
import type { SearchResultItem } from '../../api/generated/model';
import { isApiError } from '../../api/http';
import { Button } from '../../components/Button/Button';
import { ErrorState } from '../../components/ErrorState/ErrorState';
import { PosterCard } from '../../components/PosterCard/PosterCard';
import { Skeleton } from '../../components/Skeleton/Skeleton';
import { searchHref } from '../../lib/contentLinks';
import { formatCount, yearOf } from '../../lib/format';
import styles from './SearchPage.module.css';

/** API(`GET /api/search`)가 받는 검색어 길이 상한. 넘으면 서버가 400 이므로 보내지 않는다. */
export const MAX_QUERY_LENGTH = 100;
const SKELETON_POSTERS = 12;

/**
 * 통합 검색(`/search?q=`). 서버 렌더링 검색 화면과 같은 주소·파라미터다(헤더 검색, 서버 렌더링 화면의 자동완성 "전체 결과"가 이리로 온다).
 * 검색어는 앞뒤 공백을 지우고 쓴다. 비어 있으면 검색하지 않고 입력란만 둔다.
 */
export function SearchPage() {
  const [params] = useSearchParams();
  const rawQuery = params.get('q') ?? '';
  const query = rawQuery.trim();

  return (
    <div className={styles.page}>
      {/* key: 다른 검색어로 이동하면(뒤로 가기 포함) 입력란 값을 그 검색어로 맞춘다. */}
      <SearchForm key={query} initialQuery={query} />
      {query === '' ? (
        <>
          <title>검색 — 무라벨</title>
          <h1 className={styles.heading}>검색</h1>
          <p className={styles.hint}>영화, TV 시리즈, 인물 이름으로 찾아보세요.</p>
        </>
      ) : query.length > MAX_QUERY_LENGTH ? (
        <>
          <title>검색 — 무라벨</title>
          <ErrorState
            title="검색어가 너무 길어요"
            description={`검색어는 ${String(MAX_QUERY_LENGTH)}자까지 쓸 수 있어요. 줄여서 다시 검색해 주세요.`}
          />
        </>
      ) : (
        <SearchResults key={query} query={query} />
      )}
    </div>
  );
}

function SearchForm({ initialQuery }: { initialQuery: string }) {
  const inputRef = useRef<HTMLInputElement>(null);
  const navigate = useNavigate();

  function handleSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    const input = inputRef.current;
    if (!input) return;
    const value = input.value.trim();
    if (value === '') {
      input.focus();
      return;
    }
    input.value = value;
    void navigate(searchHref(value));
  }

  return (
    <form
      className={styles.form}
      role="search"
      aria-label="검색 페이지"
      action="/search"
      method="get"
      onSubmit={handleSubmit}
    >
      <input
        ref={inputRef}
        className={styles.input}
        type="search"
        name="q"
        defaultValue={initialQuery}
        maxLength={MAX_QUERY_LENGTH}
        placeholder="영화, TV, 인물 검색..."
        autoComplete="off"
        aria-label="검색어"
      />
      <Button variant="primary" type="submit">
        검색
      </Button>
    </form>
  );
}

function SearchResults({ query }: { query: string }) {
  const result = useSearch({ q: query });

  if (result.isError) {
    return (
      <SearchError
        error={result.error}
        retrying={result.isFetching}
        onRetry={() => {
          void result.refetch();
        }}
      />
    );
  }

  const heading = (
    <>
      <title>{`${query} 검색 결과 — 무라벨`}</title>
      <h1 id="search-results-heading" className={styles.heading}>
        <span className={styles.query}>“{query}”</span> 검색 결과
      </h1>
    </>
  );

  if (result.isPending) {
    return (
      <div aria-busy="true">
        {heading}
        <p role="status" className="visually-hidden">
          검색하는 중이에요
        </p>
        <ul className={styles.grid}>
          {Array.from({ length: SKELETON_POSTERS }, (_, index) => (
            <li key={index}>
              <Skeleton className={styles.skeletonPoster} />
            </li>
          ))}
        </ul>
      </div>
    );
  }

  const items = result.data;
  return (
    <section aria-labelledby="search-results-heading">
      {heading}
      {items.length === 0 ? (
        <p className={styles.empty} role="status">
          “{query}”에 대한 검색 결과가 없어요. 다른 이름이나 원제로 찾아보세요.
        </p>
      ) : (
        <>
          <p className={styles.count} role="status">
            <strong>{formatCount(items.length)}</strong>개의 결과
          </p>
          <ul className={styles.grid}>
            {items.map((item) => (
              <li key={`${item.mediaType}-${String(item.id)}`}>
                <SearchCard item={item} />
              </li>
            ))}
          </ul>
        </>
      )}
    </section>
  );
}

function SearchCard({ item }: { item: SearchResultItem }) {
  return (
    <PosterCard
      variant="search"
      tmdbId={item.id}
      mediaType={item.mediaType}
      title={item.title}
      year={yearOf(item.releaseDate)}
      posterUrl={item.posterUrl}
    />
  );
}

interface SearchErrorProps {
  error: unknown;
  retrying: boolean;
  onRetry: () => void;
}

/** 검색 결과는 핵심 콘텐츠라 TMDB 장애를 빈 결과로 숨기지 않는다(503 안내 + 다시 시도). */
function SearchError({ error, retrying, onRetry }: SearchErrorProps) {
  const apiError = isApiError(error) ? error : undefined;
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
          title="검색 결과를 잠시 불러올 수 없어요"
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
      <title>검색 결과를 불러오지 못했어요 — 무라벨</title>
      <ErrorState title="검색 결과를 불러오지 못했어요" description={description} actions={retryButton} />
    </>
  );
}
