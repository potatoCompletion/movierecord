package com.my.movierecord.booking.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** 영화관 체인 사이트 주소. 예매 가능 영화 목록을 읽는 내부 API 의 base URL 로 쓴다. */
@ConfigurationProperties("cinema")
public record CinemaProperties(String lotteBaseUrl, String megaboxBaseUrl) {}
