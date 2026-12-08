package com.my.movierecord.common.api;

/** API에서 요청한 콘텐츠(인물, 작품 등)가 없을 때. 404 {@code CONTENT_NOT_FOUND}로 응답한다. */
public class ContentNotFoundException extends RuntimeException {

    public ContentNotFoundException() {
        super("content not found");
    }
}
