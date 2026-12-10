package com.my.movierecord.content.service;

import com.my.movierecord.movie.domain.Content;
import com.my.movierecord.movie.domain.ContentId;
import com.my.movierecord.movie.repository.ContentRepository;
import com.my.movierecord.movie.service.ContentService;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
class ContentServiceTest {

    @Mock
    ContentRepository contentRepository;

    @InjectMocks
    ContentService contentService;

    @Test
    void findOrCreate_기존_레코드가_있으면_그대로_반환하고_저장하지_않는다() {
        Content existing = Content.of(1L, "movie");
        given(contentRepository.findById(ContentId.of(1L, "movie"))).willReturn(Optional.of(existing));

        Content result = contentService.findOrCreate(1L, "movie", "/abc123.jpg");

        assertThat(result).isSameAs(existing);
        assertThat(result.getPosterPath()).isNull();
        then(contentRepository).should(never()).save(any());
    }

    @Test
    void findOrCreate_신규_레코드는_posterPath만_저장한다() {
        ContentId id = ContentId.of(2L, "tv");
        Content inserted = Content.of(2L, "tv");
        inserted.updatePosterPath("/abc123.jpg");
        given(contentRepository.findById(id)).willReturn(Optional.empty());
        given(contentRepository.findLatestById(id)).willReturn(Optional.of(inserted));

        Content result = contentService.findOrCreate(2L, "tv", "/abc123.jpg");

        then(contentRepository).should().insertIfAbsent(2L, "tv", "/abc123.jpg");
        assertThat(result).isSameAs(inserted);
    }

    @Test
    void findOrCreate_posterPath가_비어있으면_null로_저장한다() {
        ContentId id = ContentId.of(4L, "movie");
        given(contentRepository.findById(id)).willReturn(Optional.empty());
        given(contentRepository.findLatestById(id)).willReturn(Optional.of(Content.of(4L, "movie")));

        contentService.findOrCreate(4L, "movie", "  ");

        then(contentRepository).should().insertIfAbsent(4L, "movie", null);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"/abc.jpg)", "/dir/abc.jpg", "https://cdn.example.com/abc.jpg", "/abc"})
    void findOrCreate_TMDB_경로_형식이_아니면_posterPath를_저장하지_않는다(String posterPath) {
        ContentId id = ContentId.of(5L, "movie");
        given(contentRepository.findById(id)).willReturn(Optional.empty());
        given(contentRepository.findLatestById(id)).willReturn(Optional.of(Content.of(5L, "movie")));

        contentService.findOrCreate(5L, "movie", posterPath);

        then(contentRepository).should().insertIfAbsent(5L, "movie", null);
    }

    @Test
    void findOrCreate_다른_요청이_먼저_저장했으면_그_행을_반환한다() {
        // 처음 조회 때는 없었지만, 넣기 직전에 다른 요청이 같은 키를 먼저 저장한 상황: 넣기는 아무것도 하지 않고(0),
        // 다시 읽은 행(다른 요청이 넣은 것)을 그대로 쓴다.
        ContentId id = ContentId.of(6L, "movie");
        Content theirs = Content.of(6L, "movie");
        theirs.updatePosterPath("/theirs.jpg");
        given(contentRepository.findById(id)).willReturn(Optional.empty());
        given(contentRepository.insertIfAbsent(6L, "movie", "/mine.jpg")).willReturn(0);
        given(contentRepository.findLatestById(id)).willReturn(Optional.of(theirs));

        Content result = contentService.findOrCreate(6L, "movie", "/mine.jpg");

        assertThat(result).isSameAs(theirs);
        assertThat(result.getPosterPath()).isEqualTo("/theirs.jpg");
        then(contentRepository).should(never()).save(any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullAndEmptySource
    @org.junit.jupiter.params.provider.ValueSource(strings = {"Movie", "TV", "person", "https://example.com"})
    void findOrCreate_허용되지_않은_mediaType이면_저장하지_않고_거부한다(String mediaType) {
        assertThatThrownBy(() -> contentService.findOrCreate(7L, mediaType, "/abc.jpg"))
                .isInstanceOf(IllegalArgumentException.class);

        then(contentRepository).shouldHaveNoInteractions();
    }
}
