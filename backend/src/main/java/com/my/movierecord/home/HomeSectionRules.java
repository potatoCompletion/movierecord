package com.my.movierecord.home;

/**
 * 홈 섹션 규칙 값. 서버 렌더링 홈({@code HomeController})과 홈 API({@code HomeApiService})가 같은 값을 쓴다.
 * 서버 렌더링 홈을 지울 때(정리 단계) 이 클래스는 홈 API 쪽에 남는다.
 */
public final class HomeSectionRules {

    /** "이 주의 무라벨 명화" 건수. 3건 유지(2026-12-09 결정). */
    public static final int TOP_RATING_LIMIT = 3;

    /** "이 주의 무라벨 명화" 집계 기간(최근 며칠). */
    public static final int TOP_RATING_DAYS = 7;

    private HomeSectionRules() {
    }
}
