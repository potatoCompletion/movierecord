package com.my.movierecord.content.controller;

import com.my.movierecord.booking.dto.BookingLink;
import com.my.movierecord.booking.service.BookingLinkService;
import com.my.movierecord.omdb.client.OmdbClient;
import com.my.movierecord.omdb.dto.OmdbRating;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.tmdb.client.TmdbClient;
import com.my.movierecord.tmdb.dto.TmdbMovieDetail;
import com.my.movierecord.tmdb.dto.TmdbTvDetail;
import jakarta.persistence.EntityNotFoundException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@RequiredArgsConstructor
@Controller
@Slf4j
public class ContentDetailController {

    private final TmdbClient tmdbClient;
    private final WatchRecordRepository watchRecordRepository;
    private final OmdbClient omdbClient;
    private final BookingLinkService bookingLinkService;

    /**
     * TMDB 의 영화·TV id 범위. 밖이면 있을 수 없는 작품이라 TMDB 를 부르지 않고 404 로 끝낸다.
     * 경로 값은 문자열로 받아 직접 읽는다. {@code Long} 으로 받으면 숫자가 아니거나 너무 큰 값의 변환 실패가 500 이 된다.
     */
    private static final long MIN_TMDB_ID = 1L;
    private static final long MAX_TMDB_ID = Integer.MAX_VALUE;
    /** 10진 숫자만(부호·0x 등은 받지 않음). Integer.MAX_VALUE 가 10자리라 그보다 긴 값은 범위 밖이다. */
    private static final Pattern TMDB_ID = Pattern.compile("[0-9]{1,10}");

    @GetMapping("/movie/{id}")
    public String movieDetail(@PathVariable("id") String rawId, Model model) {
        long id = requireTmdbId(rawId);
        TmdbMovieDetail detail = tmdbClient.getMovieDetail(id);
        if (detail == null) {
            return "redirect:/search";
        }
        List<WatchRecord> records = watchRecordRepository.findByContent(id, "movie");
        double murabelAvg = records.stream().mapToDouble(r -> r.getRating().doubleValue()).average().orElse(0.0);
        List<OmdbRating> ratings = new ArrayList<>();
        if (detail.voteAverage() != null) {
            String count = detail.voteCount() != null
                    ? String.format("(%,d)", detail.voteCount())
                    : null;
            ratings.add(new OmdbRating("TMDB", String.format("%.1f", detail.voteAverage()), "rating-tmdb", "/10", count));
        }
        ratings.addAll(omdbClient.getRatings(detail.imdbId()));
        model.addAttribute("detail", detail);
        model.addAttribute("records", records);
        model.addAttribute("ratings", ratings);
        model.addAttribute("murabelAvg", murabelAvg);
        model.addAttribute("bookingLinks", bookingLinks(detail));
        return "content/movie-detail";
    }

    private static long requireTmdbId(String rawId) {
        if (!TMDB_ID.matcher(rawId).matches()) {
            throw new EntityNotFoundException("Not a TMDB id");
        }
        long id = Long.parseLong(rawId);
        if (id < MIN_TMDB_ID || id > MAX_TMDB_ID) {
            throw new EntityNotFoundException("TMDB id out of range: " + id);
        }
        return id;
    }

    /** 예매 링크는 부가 기능이라, 캐시(Redis) 장애 등으로 실패해도 버튼만 숨기고 상세 페이지는 그린다. */
    private List<BookingLink> bookingLinks(TmdbMovieDetail detail) {
        try {
            return bookingLinkService.linksFor(detail.id(), detail.title(), detail.originalTitle());
        } catch (RuntimeException e) {
            log.warn("Booking links failed for movie {}: {}", detail.id(), e.toString());
            return List.of();
        }
    }

    @GetMapping("/tv/{id}")
    public String tvDetail(@PathVariable("id") String rawId, Model model) {
        long id = requireTmdbId(rawId);
        TmdbTvDetail detail = tmdbClient.getTvDetail(id);
        if (detail == null) {
            return "redirect:/search";
        }
        String imdbId = tmdbClient.getTvExternalIds(id);
        List<WatchRecord> records = watchRecordRepository.findByContent(id, "tv");
        double murabelAvg = records.stream().mapToDouble(r -> r.getRating().doubleValue()).average().orElse(0.0);
        List<OmdbRating> ratings = new ArrayList<>();
        if (detail.voteAverage() != null) {
            String count = detail.voteCount() != null
                    ? String.format("(%,d)", detail.voteCount())
                    : null;
            ratings.add(new OmdbRating("TMDB", String.format("%.1f", detail.voteAverage()), "rating-tmdb", "/10", count));
        }
        ratings.addAll(omdbClient.getRatings(imdbId));
        model.addAttribute("detail", detail);
        model.addAttribute("records", records);
        model.addAttribute("ratings", ratings);
        model.addAttribute("murabelAvg", murabelAvg);
        return "content/tv-detail";
    }
}
