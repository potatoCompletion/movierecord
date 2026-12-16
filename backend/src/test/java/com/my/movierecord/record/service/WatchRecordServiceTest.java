package com.my.movierecord.record.service;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.movie.service.ContentService;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.dto.RecordPageDto;
import com.my.movierecord.record.exception.RecordAccessDeniedException;
import com.my.movierecord.record.repository.WatchRecordRepository;
import com.my.movierecord.support.WatchRecordFixture;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import jakarta.persistence.EntityNotFoundException;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

@ExtendWith(MockitoExtension.class)
class WatchRecordServiceTest {

    @Mock
    WatchRecordRepository watchRecordRepository;

    @Mock
    ContentService contentService;

    @Mock
    UserRepository userRepository;

    @Mock
    TmdbImageUrlProvider images;

    @InjectMocks
    WatchRecordService watchRecordService;

    /** {@link WatchRecordFixture} 의 기록 작성자 id. */
    private static final Long OWNER_ID = 1L;
    private static final Long OTHER_ID = 2L;
    private static final Long ADMIN_ID = 3L;

    @Test
    void list_repository_위임() {
        Pageable pageable = PageRequest.of(0, 20);
        Page<WatchRecord> page = new PageImpl<>(List.of(WatchRecordFixture.createWatchRecordWithId(1L)), pageable, 1);
        given(watchRecordRepository.findAll(pageable)).willReturn(page);

        RecordPageDto result = watchRecordService.list(pageable);

        assertThat(result.getPage()).isEqualTo(page);
        then(watchRecordRepository).should().findAll(pageable);
        assertThat(result.getItems().getFirst().detail().nickname()).isEqualTo("관객");
    }

    @Test
    void listByUser_본인_목록은_저장된_이름_그대로() {
        Pageable pageable = PageRequest.of(0, 20);
        Page<WatchRecord> page = new PageImpl<>(List.of(WatchRecordFixture.createWatchRecordWithId(1L)), pageable, 1);
        given(watchRecordRepository.findByUserId(OWNER_ID, pageable)).willReturn(page);

        RecordPageDto result = watchRecordService.listByUser(OWNER_ID, pageable);

        assertThat(result.getItems().getFirst().detail().nickname()).isEqualTo("user");
    }

    @Test
    void get_존재하는_id_반환() {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(1L);
        given(watchRecordRepository.findByIdWithFetch(1L)).willReturn(Optional.of(record));

        WatchRecord result = watchRecordService.get(1L);

        assertThat(result.getTitle()).isEqualTo(record.getTitle());
    }

    @Test
    void get_없는_id_EntityNotFoundException() {
        given(watchRecordRepository.findByIdWithFetch(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> watchRecordService.get(99L))
                .isInstanceOf(EntityNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    void create_save_호출_및_반환() {
        WatchRecordSaveCommand command = WatchRecordFixture.createCommand();
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(1L);
        given(userRepository.getReferenceById(1L)).willReturn(org.mockito.Mockito.mock(User.class));
        given(watchRecordRepository.save(any(WatchRecord.class))).willReturn(record);

        WatchRecord result = watchRecordService.create(command);

        then(watchRecordRepository).should().save(any(WatchRecord.class));
        assertThat(result).isEqualTo(record);
    }

    @Test
    void update_작성자면_성공() {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(1L);
        given(watchRecordRepository.findByIdWithFetch(1L)).willReturn(Optional.of(record));

        WatchRecord result = watchRecordService.update(1L, OWNER_ID, WatchRecordFixture.createCommand());

        assertThat(result.getTitle()).isEqualTo("테스트 영화");
        then(userRepository).should(never()).findById(any());
    }

    @Test
    void update_다른_사용자면_거부하고_바꾸지_않는다() {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(1L);
        given(watchRecordRepository.findByIdWithFetch(1L)).willReturn(Optional.of(record));
        given(userRepository.findById(OTHER_ID)).willReturn(Optional.of(user(OTHER_ID, "ROLE_USER")));
        WatchRecordSaveCommand command = new WatchRecordSaveCommand(
                "바뀐 제목", null, 1L, "movie", null, null, null, null, null, null, null, null, null, OTHER_ID);

        assertThatThrownBy(() -> watchRecordService.update(1L, OTHER_ID, command))
                .isInstanceOf(RecordAccessDeniedException.class);

        assertThat(record.getTitle()).isEqualTo("테스트 영화");
        then(contentService).shouldHaveNoInteractions();
    }

    @Test
    void update_관리자면_다른_사용자_기록도_수정한다() {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(1L);
        given(watchRecordRepository.findByIdWithFetch(1L)).willReturn(Optional.of(record));
        given(userRepository.findById(ADMIN_ID)).willReturn(Optional.of(user(ADMIN_ID, "ROLE_ADMIN")));

        WatchRecord result = watchRecordService.update(1L, ADMIN_ID, WatchRecordFixture.createCommand());

        assertThat(result).isSameAs(record);
    }

    @Test
    void update_사용자_없으면_거부() {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(1L);
        given(watchRecordRepository.findByIdWithFetch(1L)).willReturn(Optional.of(record));

        assertThatThrownBy(() -> watchRecordService.update(1L, null, WatchRecordFixture.createCommand()))
                .isInstanceOf(RecordAccessDeniedException.class);
    }

    @Test
    void getForEdit_다른_사용자면_거부() {
        given(watchRecordRepository.findByIdWithFetch(1L))
                .willReturn(Optional.of(WatchRecordFixture.createWatchRecordWithId(1L)));
        given(userRepository.findById(OTHER_ID)).willReturn(Optional.of(user(OTHER_ID, "ROLE_USER")));

        assertThatThrownBy(() -> watchRecordService.getForEdit(1L, OTHER_ID))
                .isInstanceOf(RecordAccessDeniedException.class);
    }

    @Test
    void delete_작성자면_성공() {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(1L);
        given(watchRecordRepository.findByIdWithFetch(1L)).willReturn(Optional.of(record));

        watchRecordService.delete(1L, OWNER_ID);

        then(watchRecordRepository).should().delete(record);
    }

    @Test
    void delete_다른_사용자면_거부하고_지우지_않는다() {
        given(watchRecordRepository.findByIdWithFetch(1L))
                .willReturn(Optional.of(WatchRecordFixture.createWatchRecordWithId(1L)));
        given(userRepository.findById(OTHER_ID)).willReturn(Optional.of(user(OTHER_ID, "ROLE_USER")));

        assertThatThrownBy(() -> watchRecordService.delete(1L, OTHER_ID))
                .isInstanceOf(RecordAccessDeniedException.class);

        then(watchRecordRepository).should(never()).delete(any(WatchRecord.class));
    }

    @Test
    void delete_없는_id_예외_전파() {
        given(watchRecordRepository.findByIdWithFetch(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> watchRecordService.delete(99L, OWNER_ID))
                .isInstanceOf(EntityNotFoundException.class);
    }

    private static User user(Long id, String role) {
        User user = User.builder().username("u" + id).password("password").name("사용자").role(role).build();
        org.springframework.test.util.ReflectionTestUtils.setField(user, "id", id);
        return user;
    }
}
