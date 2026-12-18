import { useParams } from 'react-router';
import { useGetTv, useGetTvRatings } from '../../api/generated/content/content';
import type { TvDetailResponse } from '../../api/generated/model';
import type { DetailHeroMeta } from '../../components/DetailHero/DetailHero';
import { parseTmdbId, yearOf } from '../../lib/format';
import { useCarriedPosterTransition, usePosterSettledData } from '../../lib/posterTransition';
import { ContentDetail, ContentSkeleton, toLazyRatings, type ContentDetailModel } from './ContentDetail';
import { ContentError, ContentNotFound } from './ContentError';

export function TvPage() {
  const tvId = parseTmdbId(useParams().tvId);
  if (tvId === null) return <ContentNotFound noun="TV 시리즈" />;
  return <TvView key={tvId} tvId={tvId} />;
}

function TvView({ tvId }: { tvId: number }) {
  const query = useGetTv(tvId);
  // 홈 포스터를 눌러 왔으면 그 포스터를 불러오는 중에도 바로 그려 상세 포스터 자리로 이어지게 한다.
  const carried = useCarriedPosterTransition();
  const data = usePosterSettledData(query.data, carried);
  // OMDb 평점은 본문과 동시에 따로 요청한다(영화와 같음, 다시 보내지 않는다).
  const ratingsQuery = useGetTvRatings(tvId, { query: { retry: false } });

  if (query.isError) {
    return (
      <ContentError
        noun="TV 시리즈"
        error={query.error}
        retrying={query.isFetching}
        onRetry={() => {
          void query.refetch();
        }}
      />
    );
  }
  if (data === undefined) return <ContentSkeleton label="TV 시리즈 정보를 불러오는 중이에요" carried={carried} />;
  // TV 는 예매 링크가 없다(서버 렌더링 화면과 같음).
  return <ContentDetail content={toModel(data)} lazyRatings={toLazyRatings(ratingsQuery)} carried={carried} />;
}

function toModel({ tv, ratings, murabel, records }: TvDetailResponse): ContentDetailModel {
  const meta: DetailHeroMeta[] = [];
  const firstAirYear = yearOf(tv.firstAirDate);
  if (firstAirYear) meta.push({ term: '첫 방영', detail: `${firstAirYear}년` });
  if (tv.numberOfSeasons) meta.push({ term: '시즌', detail: `${String(tv.numberOfSeasons)}시즌` });
  if (tv.numberOfEpisodes) meta.push({ term: '에피소드', detail: `${String(tv.numberOfEpisodes)}화` });
  if (tv.genres.length > 0) meta.push({ term: '장르', detail: tv.genres.join(', ') });
  return {
    mediaType: 'tv',
    tmdbId: tv.id,
    title: tv.name,
    originalTitle: tv.originalName,
    tagline: null,
    overview: tv.overview,
    posterPath: tv.posterPath,
    posterUrl: tv.posterUrl,
    backdropUrl: tv.backdropUrl,
    meta,
    ratings,
    murabel,
    records,
  };
}
