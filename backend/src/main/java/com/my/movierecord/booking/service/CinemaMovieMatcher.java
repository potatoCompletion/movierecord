package com.my.movierecord.booking.service;

import com.my.movierecord.booking.dto.CinemaMovie;
import java.text.Normalizer;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * TMDB 제목으로 영화관 체인의 영화 번호를 찾는다.
 *
 * <p>체인마다 표기가 조금씩 달라("듄: 파트 3" / "듄 파트3", 전각 괄호 ＜＞ 등) 제목을 정규화해 비교한다.
 * NFKC 로 전각 문자를 반각으로 바꾸고, 소문자로 맞춘 뒤 글자·숫자만 남긴다.
 * 개봉일은 비교하지 않는다. 체인 목록의 개봉일은 재개봉일이라 TMDB 최초 개봉일과 맞지 않기 때문이다.
 */
final class CinemaMovieMatcher {

    /** 체인 코드는 외부 응답에서 오고 URL 쿼리에 들어가므로 숫자만 허용한다. */
    private static final Pattern VALID_CODE = Pattern.compile("\\d{1,12}");

    private CinemaMovieMatcher() {}

    static Optional<String> findCode(List<CinemaMovie> movies, Collection<String> titles) {
        List<String> wanted = titles.stream()
                .filter(Objects::nonNull)
                .map(CinemaMovieMatcher::normalize)
                .filter(t -> !t.isEmpty())
                .toList();
        if (wanted.isEmpty()) {
            return Optional.empty();
        }
        return movies.stream()
                .filter(m -> m.code() != null && VALID_CODE.matcher(m.code()).matches())
                .filter(m -> m.title() != null && wanted.contains(normalize(m.title())))
                .map(CinemaMovie::code)
                .findFirst();
    }

    static String normalize(String title) {
        String folded = Normalizer.normalize(title, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder(folded.length());
        folded.codePoints()
                .filter(Character::isLetterOrDigit)
                .forEach(sb::appendCodePoint);
        return sb.toString();
    }
}
