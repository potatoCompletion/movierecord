import { useParams } from 'react-router';
import { useGetMovie, useGetMovieRatings } from '../../api/generated/content/content';
import type { MovieDetailResponse } from '../../api/generated/model';
import { BookingMenu } from '../../components/BookingMenu/BookingMenu';
import type { DetailHeroMeta } from '../../components/DetailHero/DetailHero';
import { formatKoreanDate, parseTmdbId } from '../../lib/format';
import { useCarriedPosterTransition, usePosterSettledData } from '../../lib/posterTransition';
import { ContentDetail, ContentSkeleton, toLazyRatings, type ContentDetailModel } from './ContentDetail';
import { ContentError, ContentNotFound } from './ContentError';

export function MoviePage() {
  const movieId = parseTmdbId(useParams().movieId);
  if (movieId === null) return <ContentNotFound noun="영화" />;
  // key 로 영화가 바뀔 때 상태(재시도 중 표시, 예매 메뉴 열림 등)를 새로 시작한다.
  return <MovieView key={movieId} movieId={movieId} />;
}

function MovieView({ movieId }: { movieId: number }) {
  const query = useGetMovie(movieId);
  // 홈 포스터를 눌러 왔으면 그 포스터를 불러오는 중에도 바로 그려 상세 포스터 자리로 이어지게 한다.
  const carried = useCarriedPosterTransition();
  const data = usePosterSettledData(query.data, carried);
  // OMDb 평점은 본문과 동시에 따로 요청한다(OMDb 가 느려도 본문이 먼저 그려지게). 서버가 실패를 빈 목록(200)으로 주므로
  // 요청 실패는 네트워크·프록시 문제다. OMDb 일일 호출 한도가 있어 다시 보내지 않는다.
  const ratingsQuery = useGetMovieRatings(movieId, { query: { retry: false } });

  if (query.isError) {
    return (
      <ContentError
        noun="영화"
        error={query.error}
        retrying={query.isFetching}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }
  if (data === undefined) return <ContentSkeleton label="영화 정보를 불러오는 중이에요" carried={carried} />;
  // 예매 링크는 상세와 따로 불러온다(최대 몇 초 걸릴 수 있어 본문을 붙잡지 않게). 상세가 그려진 뒤 버튼이 나타난다.
  return (
    <ContentDetail
      content={toModel(data)}
      lazyRatings={toLazyRatings(ratingsQuery)}
      extraAction={<BookingMenu movieId={movieId} />}
      carried={carried}
    />
  );
}

function toModel({ movie, ratings, murabel, records }: MovieDetailResponse): ContentDetailModel {
  const meta: DetailHeroMeta[] = [];
  if (movie.releaseDate) meta.push({ term: '개봉', detail: formatKoreanDate(movie.releaseDate) });
  if (movie.runtime) meta.push({ term: '상영 시간', detail: `${String(movie.runtime)}분` });
  if (movie.genres.length > 0) meta.push({ term: '장르', detail: movie.genres.join(', ') });
  return {
    mediaType: 'movie',
    tmdbId: movie.id,
    title: movie.title,
    originalTitle: movie.originalTitle,
    tagline: movie.tagline,
    overview: movie.overview,
    posterPath: movie.posterPath,
    posterUrl: movie.posterUrl,
    backdropUrl: movie.backdropUrl,
    meta,
    ratings,
    murabel,
    records,
  };
}
