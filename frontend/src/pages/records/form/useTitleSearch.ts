import { useQuery } from '@tanstack/react-query';
import { useEffect, useState } from 'react';
import type { TitleSearchItem } from '../../../api/generated/model';
import { getSearchTitlesQueryKey, searchTitles } from '../../../api/generated/search/search';

/** 입력이 멈춘 뒤 검색하기까지의 지연(서버 렌더링 화면과 같다). */
const SEARCH_DELAY_MS = 300;
/** API 가 받는 검색어 길이(api/openapi.yaml). 제목은 200자까지 쓸 수 있어 앞부분만 보낸다. */
const QUERY_MAX = 100;
const RESULT_STALE_MS = 5 * 60 * 1000;

export type TitleOption = TitleSearchItem & { title: string };

export type TitleSearch =
  | { status: 'idle' | 'loading' | 'empty' | 'failed'; options: readonly TitleOption[] }
  | { status: 'found'; options: readonly TitleOption[] };

const NO_OPTIONS: readonly TitleOption[] = [];

function hasTitle(item: TitleSearchItem): item is TitleOption {
  return Boolean(item.title?.trim());
}

/**
 * 제목 검색. 결과는 검색어별 쿼리라, 늦게 온 이전 검색어의 응답이 지금 검색어의 결과를 덮지 않는다.
 * 입력한 글과 검색한 글이 다르면(지연 중) 이전 결과를 보이지 않고 loading 이다.
 */
export function useTitleSearch(text: string, enabled: boolean): TitleSearch {
  const typed = text.trim().slice(0, QUERY_MAX).trim();
  const [searched, setSearched] = useState(typed);

  useEffect(() => {
    const timer = window.setTimeout(() => {
      setSearched(typed);
    }, SEARCH_DELAY_MS);
    return () => {
      window.clearTimeout(timer);
    };
  }, [typed]);

  const params = { q: searched };
  const query = useQuery({
    queryKey: getSearchTitlesQueryKey(params),
    queryFn: ({ signal }) => searchTitles(params, { signal }),
    enabled: enabled && searched !== '' && searched === typed,
    // 외부 API 장애 때도 빈 목록이 오므로 빈 결과는 다음에 다시 찾는다.
    staleTime: ({ state }) => (state.data?.length ? RESULT_STALE_MS : 0),
    // 연결이 끊겼으면 기다리지 않고 실패로 알려, 제목만 적어 저장하게 한다.
    networkMode: 'always',
  });

  if (!enabled || typed === '') return { status: 'idle', options: NO_OPTIONS };
  if (searched !== typed) return { status: 'loading', options: NO_OPTIONS };
  const options = query.data?.filter(hasTitle) ?? NO_OPTIONS;
  if (options.length > 0) return { status: 'found', options };
  if (query.isFetching) return { status: 'loading', options: NO_OPTIONS };
  return { status: query.isError ? 'failed' : 'empty', options: NO_OPTIONS };
}
