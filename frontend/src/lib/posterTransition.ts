import { useDeferredValue, useState } from 'react';
import { useLocation } from 'react-router';
import { safeImageUrl } from './imageUrl';
import { usePrefersReducedMotion } from './usePrefersReducedMotion';

/**
 * 홈 포스터가 상세 화면의 포스터 자리로 이어지는 전환(design-direction 2-8 "페이지 전환").
 * React 의 `<ViewTransition name>` 은 같은 이름이 한 번에 하나만 있어야 하므로, 이름에 목록과 홈을 그린 회차(scope)를 넣는다.
 */

/** 포스터 전환을 쓰는 홈 목록. 같은 영화가 여러 목록에 함께 있어도 이름이 겹치지 않게 이름에 넣는다. */
export type PosterRail = 'box-office' | 'now-playing' | 'upcoming';

/** 상세 화면으로 가는 링크의 state 로 넘기는 값. 상세는 이 이름과 포스터로 도착 쪽 포스터를 바로 그린다. */
export interface PosterTransition {
  name: string;
  posterUrl: string;
}

interface PosterTransitionState {
  posterTransition: PosterTransition;
}

/** 공유 전환에 붙이는 view-transition-class. 전역 CSS(styles/viewTransitions.css)가 이 이름으로 길이·가속을 준다. */
export const POSTER_TRANSITION_CLASS = 'poster-move';

const NAME_PATTERN = /^poster-(?:box-office|now-playing|upcoming)-[a-z0-9]+-[0-9]+$/;

export function posterTransitionName(rail: PosterRail, scope: string, key: number): string {
  return `poster-${rail}-${scope}-${String(key)}`;
}

export function posterTransitionState(name: string, posterUrl: string): PosterTransitionState {
  return { posterTransition: { name, posterUrl } };
}

/**
 * 링크 state 에서 포스터 전환 값을 읽는다. history 에 남은 값이라 모양을 다시 검사하고, 포스터 URL 은 TMDB CDN 만 받는다.
 * 맞지 않으면 null(지금처럼 전환 없이 그린다).
 */
export function readPosterTransition(state: unknown): PosterTransition | null {
  if (typeof state !== 'object' || state === null || !('posterTransition' in state)) return null;
  const value = state.posterTransition;
  if (typeof value !== 'object' || value === null || !('name' in value) || !('posterUrl' in value)) return null;
  const { name, posterUrl } = value;
  if (typeof name !== 'string' || !NAME_PATTERN.test(name) || typeof posterUrl !== 'string') return null;
  const safe = safeImageUrl(posterUrl);
  return safe === null ? null : { name, posterUrl: safe };
}

/** 두 TMDB 이미지 URL 이 크기(w342, w500 …)만 다르고 같은 파일인지. 홈(w500)과 상세(w342)는 크기가 다를 수 있다. */
export function sameImageFile(a: string | null | undefined, b: string | null | undefined): boolean {
  const fileA = fileNameOf(a);
  return fileA !== null && fileA === fileNameOf(b);
}

function fileNameOf(value: string | null | undefined): string | null {
  const safe = safeImageUrl(value);
  if (safe === null) return null;
  const file = new URL(safe).pathname.split('/').pop();
  return file ? file : null;
}

let scopeCount = 0;

/**
 * 목록을 그린 회차마다 다른 값. 상세에서 SPA 안의 링크로 홈에 돌아올 때 새 홈 포스터가 상세 포스터와 짝이 되어
 * 거꾸로 움직이지 않게 한다(누른 포스터만 상세로 이어진다).
 */
export function usePosterTransitionScope(): string {
  const [scope] = useState(() => {
    scopeCount += 1;
    return scopeCount.toString(36);
  });
  return scope;
}

/**
 * 상세 화면에서, 홈 포스터를 눌러 왔을 때 넘겨받은 포스터 전환 값. 주소로 바로 들어왔거나(state 없음) 값이 안전하지 않거나
 * 움직임 줄이기를 켰으면 null 이다(지금과 같은 화면).
 */
export function useCarriedPosterTransition(): PosterTransition | null {
  // history 에 남은 값이라 타입을 믿지 않고 unknown 으로 받아 검사한다.
  const state: unknown = useLocation().state;
  const reducedMotion = usePrefersReducedMotion();
  return reducedMotion ? null : readPosterTransition(state);
}

/**
 * 홈 포스터를 눌러 왔을 때 상세 데이터를 그리는 값. 데이터 도착을 Transition(useDeferredValue)으로 그려, 스켈레톤 포스터와
 * 상세 포스터(같은 이름)가 짝이 되게 한다. 넓은 화면의 상세 히어로는 포스터를 제목 영역 아래에 맞춰 위치가 데이터에 따라
 * 달라지므로, 데이터가 늦으면 포스터가 제자리로 한 번 더 부드럽게 내려앉는다(사용자 결정 2026-12-18). 위치가 같으면 움직임이
 * 보이지 않는다. 넘겨받은 값이 없으면(주소로 바로 들어옴, 움직임 줄이기) 지금처럼 바로 그린다.
 */
export function usePosterSettledData<T>(data: T | undefined, carried: PosterTransition | null): T | undefined {
  const deferred = useDeferredValue(data);
  return carried === null ? data : deferred;
}
