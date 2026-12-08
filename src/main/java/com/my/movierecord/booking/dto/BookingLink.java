package com.my.movierecord.booking.dto;

/**
 * 상세 페이지 "예매하기" 드롭다운의 한 줄.
 *
 * @param cinema 표시 이름 (CGV, 롯데시네마 …)
 * @param url    외부 예매 페이지 주소
 * @param kind   이 영화가 미리 선택되는 링크인지, 예매 메인인지, 검색인지
 */
public record BookingLink(String cinema, String url, Kind kind) {

    public enum Kind {
        /** 이 영화가 선택된 채로 예매 화면이 열린다. */
        DIRECT("이 영화로 바로 예매"),
        /** 영화관 예매 메인. 사용자가 영화를 다시 고른다. */
        MAIN("예매 페이지에서 선택"),
        /** 여러 영화관 상영 시간을 모아 보여 주는 검색 결과. */
        SEARCH("네이버에서 상영관 찾기");

        private final String hint;

        Kind(String hint) {
            this.hint = hint;
        }

        public String hint() {
            return hint;
        }
    }

    public boolean direct() {
        return kind == Kind.DIRECT;
    }
}
