package com.my.movierecord.record.controller;

import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.common.web.CookieFlashMapManager;
import com.my.movierecord.config.SecurityConfig;
import com.my.movierecord.kobis.service.KobisService;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.dto.RecordForm;
import com.my.movierecord.record.dto.RecordListItem;
import com.my.movierecord.record.dto.RecordPageDto;
import com.my.movierecord.record.dto.SortOption;
import com.my.movierecord.record.exception.RecordAccessDeniedException;
import com.my.movierecord.record.service.WatchRecordSaveCommand;
import com.my.movierecord.record.service.WatchRecordService;
import com.my.movierecord.support.SecurityTestConfig;
import com.my.movierecord.support.WatchRecordFixture;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

@WebMvcTest(RecordController.class)
@Import({SecurityConfig.class, SecurityTestConfig.class, TmdbImageUrlProvider.class})
@ActiveProfiles("test")
class RecordControllerTest {

    /** {@link WatchRecordFixture#createUser()} 의 id(로그인 사용자). */
    private static final Long USER_ID = 1L;

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    WatchRecordService watchRecordService;

    @MockitoBean
    UserRepository userRepository;

    @MockitoBean
    KobisService kobisService;

    @MockitoBean
    CustomOAuth2UserService customOAuth2UserService;

    @Autowired
    TmdbImageUrlProvider images;

    @BeforeEach
    void setUp() {
        given(userRepository.findByUsername(any(String.class)))
                .willReturn(Optional.of(WatchRecordFixture.createUser()));
    }

    // ===== GET /contents =====

    @Test
    void GET_contents_미인증_로그인_리다이렉트() throws Exception {
        mockMvc.perform(get("/records").queryParam("filter", "mine"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/auth/login?next=%2Frecords%3Ffilter%3Dmine"));
    }

    @Test
    void GET_contents_200_목록_반환() throws Exception {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(1L);
        PageImpl<WatchRecord> page = new PageImpl<>(List.of(record), PageRequest.of(0, 20), 1);
        given(watchRecordService.list(any(Pageable.class)))
                .willReturn(RecordPageDto.of(page, page.map(wr -> RecordListItem.from(wr, images)).toList()));

        mockMvc.perform(get("/records").with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(view().name("records/list"))
                .andExpect(model().attributeExists("items", "page", "currentSort", "sortOptions"))
                .andExpect(result -> {
                    String html = result.getResponse().getContentAsString();
                    assertThat(html).contains(
                            "id=\"movieModal\"",
                            "src=\"/js/app.js\"",
                            "data-id=\"1\"",
                            "data-owner-id=\"1\"",
                            "data-nickname=\"관객\"",
                            "by <span>관객</span>",
                            "data-rating=\"4.5\"");
                    assertThat(html).doesNotContain("location.href='/records/1'");
                    // 모달 삭제 폼은 action 을 JS 가 채우므로 _csrf hidden 필드가 명시적으로 있어야 한다.
                    int modalForm = html.indexOf("id=\"modalDeleteForm\"");
                    assertThat(modalForm).isPositive();
                    assertThat(html.substring(modalForm)).contains("name=\"_csrf\"");
                });
    }

    @Test
    void GET_contents_sort_파라미터_적용() throws Exception {
        PageImpl<WatchRecord> emptyPage = new PageImpl<>(List.of());
        given(watchRecordService.list(any(Pageable.class)))
                .willReturn(RecordPageDto.of(emptyPage, List.of()));

        mockMvc.perform(get("/records").param("sort", "rating").with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(model().attribute("currentSort", SortOption.RATING));
    }

    @Test
    void GET_contents_잘못된_sort_LATEST_기본값() throws Exception {
        PageImpl<WatchRecord> emptyPage = new PageImpl<>(List.of());
        given(watchRecordService.list(any(Pageable.class)))
                .willReturn(RecordPageDto.of(emptyPage, List.of()));

        mockMvc.perform(get("/records").param("sort", "unknown").with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(model().attribute("currentSort", SortOption.LATEST));
    }

    @Test
    void GET_contents_id_작성자는_공개_이름으로_보인다() throws Exception {
        given(watchRecordService.get(1L)).willReturn(WatchRecordFixture.createWatchRecordWithId(1L));

        mockMvc.perform(get("/records/1"))
                .andExpect(status().isOk())
                .andExpect(view().name("records/detail"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("<dt>작성자</dt><dd>관객</dd>"));
    }

    // ===== GET /contents/new =====

    @Test
    void GET_contents_new_폼_초기화() throws Exception {
        mockMvc.perform(get("/records/new").with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(model().attribute("mode", "create"))
                .andExpect(model().attributeExists("movieForm", "immersionOptions", "storyOptions", "emotionOptions", "tasteOptions"));
    }

    @Test
    void GET_contents_new_posterPath_있으면_TMDB_썸네일_URL() throws Exception {
        mockMvc.perform(get("/records/new").param("posterPath", "/abc.jpg").with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(model().attribute("existingThumbnailUrl", "https://image.tmdb.org/t/p/w342/abc.jpg"));
    }

    // ===== GET /contents/{id}/edit =====

    @Test
    void GET_contents_id_edit_기존값_채워짐() throws Exception {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithContent(1L, "/abc.jpg");
        given(watchRecordService.getForEdit(1L, USER_ID)).willReturn(record);

        mockMvc.perform(get("/records/1/edit").with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(model().attribute("mode", "edit"))
                .andExpect(model().attribute("movieId", 1L))
                .andExpect(model().attribute("existingThumbnailUrl", "https://image.tmdb.org/t/p/w342/abc.jpg"));
    }

    @Test
    void GET_contents_id_edit_숨은_posterPath_필드에_기존_포스터_경로() throws Exception {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithContent(1L, "/abc.jpg");
        given(watchRecordService.getForEdit(1L, USER_ID)).willReturn(record);

        mockMvc.perform(get("/records/1/edit").with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    RecordForm form = (RecordForm) result.getModelAndView().getModel().get("movieForm");
                    assertThat(form.getPosterPath()).isEqualTo("/abc.jpg");
                    String html = result.getResponse().getContentAsString();
                    int field = html.indexOf("id=\"posterPath\"");
                    assertThat(field).isPositive();
                    assertThat(html.substring(field, html.indexOf('>', field))).contains("value=\"/abc.jpg\"");
                });
    }

    @Test
    void GET_contents_id_edit_썸네일_없으면_url_null() throws Exception {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithId(1L);
        given(watchRecordService.getForEdit(1L, USER_ID)).willReturn(record);

        mockMvc.perform(get("/records/1/edit").with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(result ->
                        assertThat(result.getModelAndView().getModel().get("existingThumbnailUrl")).isNull());
    }

    // ===== POST /contents (등록) =====

    @Test
    void POST_contents_csrf_없으면_403() throws Exception {
        mockMvc.perform(post("/records")
                .with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("title", "영화"))
                .andExpect(status().isForbidden());
    }

    @Test
    void POST_contents_유효한_폼_등록_리다이렉트() throws Exception {
        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(validFormParams()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/records"))
                .andExpect(flash().attribute("success", "감상평이 등록되었습니다."));
    }

    @Test
    void POST_contents_제목_공백_검증_실패() throws Exception {
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.set("title", "");

        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(model().attributeHasFieldErrors("movieForm", "title"));
    }

    /**
     * 저장·삭제 뒤의 {@code GET /records}는 운영에서 SPA 가 그려 안내 쿠키가 소비되지 않고 남는다. 안내의 대상 경로가
     * {@code /records}라 다음 작성 요청({@code POST /records})과 짝이 맞지만, 그 입력 오류 화면에 지난 안내가 보이면 안 된다.
     */
    @Test
    void POST_contents_검증_실패_화면에_지난_안내를_보이지_않고_쿠키를_지운다() throws Exception {
        Cookie leftover = mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(validFormParams()))
                .andExpect(redirectedUrl("/records"))
                .andReturn().getResponse().getCookie(CookieFlashMapManager.COOKIE_NAME);
        assertThat(leftover).isNotNull();
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.set("title", "");

        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .cookie(leftover)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(cookie().maxAge(CookieFlashMapManager.COOKIE_NAME, 0))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain("감상평이 등록되었습니다."));
    }

    @Test
    void POST_contents_별점_범위_초과_검증_실패() throws Exception {
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.set("rating", "6.0");

        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(model().attributeHasFieldErrors("movieForm", "rating"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "0.0, 별점은 0.5점 이상이어야 합니다.", "0.7, 별점은 0.5점 단위로 선택해주세요.",
            "4.25, 별점은 0.5점 단위로 선택해주세요.", "5.5, 별점은 5점 이하여야 합니다."})
    void POST_contents_별점_규칙_위반은_폼에_문구로_보인다(String rating, String message) throws Exception {
        given(watchRecordService.getForEdit(1L, USER_ID)).willReturn(WatchRecordFixture.createWatchRecordWithId(1L));
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.set("rating", rating);

        for (String path : List.of("/records", "/records/1")) {
            mockMvc.perform(post(path)
                    .with(csrf()).with(user(mockPrincipal()))
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .params(params))
                    .andExpect(status().isOk())
                    .andExpect(view().name("records/form"))
                    .andExpect(model().attributeHasFieldErrors("movieForm", "rating"))
                    .andExpect(result -> assertThat(result.getResponse().getContentAsString()).contains(message));
        }

        then(watchRecordService).should(org.mockito.Mockito.never()).create(any());
        then(watchRecordService).should(org.mockito.Mockito.never()).update(any(), any(), any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"0.5", "5.0"})
    void POST_contents_별점_경계값은_저장된다(String rating) throws Exception {
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.set("rating", rating);

        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().is3xxRedirection());

        then(watchRecordService).should().create(any(WatchRecordSaveCommand.class));
    }

    @Test
    void POST_contents_빈_감정이_섞이면_폼_오류() throws Exception {
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.add("emotions", "");

        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(model().attributeHasFieldErrors("movieForm", "emotions"));

        then(watchRecordService).shouldHaveNoInteractions();
    }

    @Test
    void POST_contents_검증_실패_posterPath_있으면_썸네일_유지() throws Exception {
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.set("title", "");
        params.add("tmdbId", "12345");
        params.add("mediaType", "movie");
        params.add("posterPath", "/abc.jpg");

        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(model().attribute("mode", "create"))
                .andExpect(model().attribute("existingThumbnailUrl", "https://image.tmdb.org/t/p/w342/abc.jpg"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("background-image:url(https://image.tmdb.org/t/p/w342/abc.jpg)")
                        .contains("value=\"/abc.jpg\""));

        then(watchRecordService).shouldHaveNoInteractions();
    }

    @Test
    void POST_contents_검증_실패_posterPath_없으면_썸네일_null() throws Exception {
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.set("title", "");

        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(result ->
                        assertThat(result.getModelAndView().getModel().get("existingThumbnailUrl")).isNull());
    }

    @Test
    void POST_contents_create_service_호출() throws Exception {
        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(validFormParams()))
                .andExpect(status().is3xxRedirection());

        then(watchRecordService).should().create(any(WatchRecordSaveCommand.class));
    }

    // ===== POST /contents/{id} (수정) =====

    @Test
    void POST_contents_id_수정_성공_리다이렉트() throws Exception {

        mockMvc.perform(post("/records/1")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(validFormParams()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/records"))
                .andExpect(flash().attribute("success", "감상평이 수정되었습니다."));
    }

    @Test
    void POST_contents_id_수정_service_호출() throws Exception {

        mockMvc.perform(post("/records/1")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(validFormParams()))
                .andExpect(status().is3xxRedirection());

        then(watchRecordService).should().update(eq(1L), eq(USER_ID), any(WatchRecordSaveCommand.class));
    }

    @Test
    void POST_contents_id_수정_검증_실패_existingThumbnailUrl_복원() throws Exception {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithContent(1L, "/abc.jpg");
        given(watchRecordService.getForEdit(1L, USER_ID)).willReturn(record);

        // 수정 폼은 기존 작품의 posterPath 를 숨은 필드로 함께 보낸다(RecordForm.fromEntity).
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.set("title", "");
        params.add("tmdbId", "12345");
        params.add("mediaType", "movie");
        params.add("posterPath", "/abc.jpg");

        mockMvc.perform(post("/records/1")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(model().attribute("existingThumbnailUrl", "https://image.tmdb.org/t/p/w342/abc.jpg"));

        then(watchRecordService).should().getForEdit(1L, USER_ID);
    }

    @Test
    void POST_contents_id_수정_검증_실패_다른_작품을_골랐으면_그_작품_썸네일() throws Exception {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithContent(1L, "/abc.jpg");
        given(watchRecordService.getForEdit(1L, USER_ID)).willReturn(record);

        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.set("title", "");
        params.add("tmdbId", "67890");
        params.add("mediaType", "tv");
        params.add("posterPath", "/other.jpg");

        mockMvc.perform(post("/records/1")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(model().attribute("existingThumbnailUrl", "https://image.tmdb.org/t/p/w342/other.jpg"));

        then(watchRecordService).should(org.mockito.Mockito.never()).update(any(), any(), any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"/abc.jpg)", "/dir/abc.jpg", "https://cdn.example.com/abc.jpg", "/abc"})
    void POST_contents_posterPath_형식이_아니면_폼_오류(String posterPath) throws Exception {
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.add("tmdbId", "12345");
        params.add("mediaType", "movie");
        params.add("posterPath", posterPath);

        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(model().attributeHasFieldErrors("movieForm", "posterPath"))
                .andExpect(result -> {
                    assertThat(result.getModelAndView().getModel().get("existingThumbnailUrl")).isNull();
                    assertThat(result.getResponse().getContentAsString())
                            .contains("포스터 정보가 올바르지 않습니다.")
                            .doesNotContain("background-image:url(");
                });

        then(watchRecordService).shouldHaveNoInteractions();
    }

    @Test
    void POST_contents_id_posterPath_형식이_아니면_폼_오류() throws Exception {
        given(watchRecordService.getForEdit(1L, USER_ID)).willReturn(WatchRecordFixture.createWatchRecordWithContent(1L, "/abc.jpg"));

        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.add("tmdbId", "12345");
        params.add("mediaType", "movie");
        params.add("posterPath", "/abc.jpg)");

        mockMvc.perform(post("/records/1")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(model().attributeHasFieldErrors("movieForm", "posterPath"))
                .andExpect(result ->
                        assertThat(result.getModelAndView().getModel().get("existingThumbnailUrl")).isNull());

        then(watchRecordService).should(org.mockito.Mockito.never()).update(any(), any(), any());
    }

    @Test
    void POST_contents_posterPath_빈_값은_포스터_없음으로_허용() throws Exception {
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.add("tmdbId", "");
        params.add("mediaType", "");
        params.add("posterPath", "");

        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/records"));

        then(watchRecordService).should().create(any(WatchRecordSaveCommand.class));
    }

    @Test
    void GET_contents_new_posterPath_형식이_아니면_썸네일과_숨은_필드_비움() throws Exception {
        mockMvc.perform(get("/records/new").param("posterPath", "/abc.jpg)").with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    assertThat(result.getModelAndView().getModel().get("existingThumbnailUrl")).isNull();
                    RecordForm form = (RecordForm) result.getModelAndView().getModel().get("movieForm");
                    assertThat(form.getPosterPath()).isNull();
                });
    }

    @Test
    void 저장된_posterPath가_형식이_아니면_상세_수정_화면에서_포스터_없음() throws Exception {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithContent(1L, "/abc.jpg)");
        given(watchRecordService.get(1L)).willReturn(record);
        given(watchRecordService.getForEdit(1L, USER_ID)).willReturn(record);

        mockMvc.perform(get("/records/1").with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain("background-image:url("));

        mockMvc.perform(get("/records/1/edit").with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    assertThat(result.getModelAndView().getModel().get("existingThumbnailUrl")).isNull();
                    RecordForm form = (RecordForm) result.getModelAndView().getModel().get("movieForm");
                    assertThat(form.getPosterPath()).isNull();
                    assertThat(result.getResponse().getContentAsString()).doesNotContain("background-image:url(");
                });
    }

    // ===== POST /contents/{id}/delete =====

    @Test
    void POST_contents_id_delete_성공_리다이렉트() throws Exception {

        mockMvc.perform(post("/records/1/delete")
                .with(csrf()).with(user(mockPrincipal())))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/records"))
                .andExpect(flash().attribute("success", "감상평이 삭제되었습니다."))
                // flash 는 세션이 아니라 쿠키(FLASH)로 전달돼야 한다 — JSESSIONID 발급 방지.
                .andExpect(result -> assertThat(result.getResponse().getHeaders("Set-Cookie"))
                        .anyMatch(h -> h.startsWith("FLASH=")));
    }

    @Test
    void POST_contents_id_delete_csrf_없으면_403() throws Exception {
        mockMvc.perform(post("/records/1/delete")
                .with(user(mockPrincipal())))
                .andExpect(status().isForbidden());
    }

    @Test
    void GET_contents_id_edit_작품_종류가_허용_밖으로_저장된_작품은_연결_없음으로_보인다() throws Exception {
        WatchRecord record = WatchRecordFixture.createWatchRecordWithContent(1L, "/abc.jpg");
        org.springframework.test.util.ReflectionTestUtils.setField(record.getContent().getId(), "mediaType", "Movie");
        given(watchRecordService.getForEdit(1L, USER_ID)).willReturn(record);

        mockMvc.perform(get("/records/1/edit").with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    // 폼에 작품을 옮기지 않으므로 썸네일도 없어야 한다(저장하면 이 연결이 해제된다는 것과 화면이 일치).
                    RecordForm form = (RecordForm) result.getModelAndView().getModel().get("movieForm");
                    assertThat(form.getTmdbId()).isNull();
                    assertThat(form.getPosterPath()).isNull();
                    assertThat(result.getModelAndView().getModel().get("existingThumbnailUrl")).isNull();
                    assertThat(result.getResponse().getContentAsString()).doesNotContain("background-image:url(");
                });
    }

    // ===== 수정·삭제 권한(서비스가 거부하면 안내 메시지와 함께 목록으로) =====

    @Test
    void GET_contents_id_edit_권한_없으면_목록으로_리다이렉트() throws Exception {
        given(watchRecordService.getForEdit(1L, USER_ID)).willThrow(new RecordAccessDeniedException(1L));

        mockMvc.perform(get("/records/1/edit").with(user(mockPrincipal())))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/records"))
                .andExpect(flash().attribute("error", "본인의 감상평만 수정할 수 있습니다."));
    }

    @Test
    void POST_contents_id_수정_권한_없으면_목록으로_리다이렉트() throws Exception {
        given(watchRecordService.update(eq(1L), eq(USER_ID), any(WatchRecordSaveCommand.class)))
                .willThrow(new RecordAccessDeniedException(1L));

        mockMvc.perform(post("/records/1")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(validFormParams()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/records"))
                .andExpect(flash().attribute("error", "본인의 감상평만 수정할 수 있습니다."))
                .andExpect(flash().attributeCount(1));
    }

    @Test
    void POST_contents_id_수정_권한_없으면_입력_오류보다_먼저_거부() throws Exception {
        given(watchRecordService.getForEdit(1L, USER_ID)).willThrow(new RecordAccessDeniedException(1L));
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.set("title", "");

        mockMvc.perform(post("/records/1")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/records"))
                .andExpect(flash().attribute("error", "본인의 감상평만 수정할 수 있습니다."));

        then(watchRecordService).should(org.mockito.Mockito.never()).update(any(), any(), any());
    }

    @Test
    void POST_contents_id_delete_권한_없으면_목록으로_리다이렉트() throws Exception {
        org.mockito.BDDMockito.willThrow(new RecordAccessDeniedException(1L))
                .given(watchRecordService).delete(1L, USER_ID);

        mockMvc.perform(post("/records/1/delete")
                .with(csrf()).with(user(mockPrincipal())))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/records"))
                .andExpect(flash().attribute("error", "본인의 감상평만 삭제할 수 있습니다."))
                .andExpect(flash().attributeCount(1));
    }

    @Test
    void POST_contents_id_delete_로그인_사용자_id로_서비스_호출() throws Exception {
        mockMvc.perform(post("/records/1/delete")
                .with(csrf()).with(user(mockPrincipal())))
                .andExpect(status().is3xxRedirection());

        then(watchRecordService).should().delete(1L, USER_ID);
    }

    @Test
    void POST_contents_id_delete_미인증이면_서비스_호출_없음() throws Exception {
        mockMvc.perform(post("/records/1/delete").with(csrf()))
                .andExpect(status().is3xxRedirection());

        then(watchRecordService).shouldHaveNoInteractions();
    }

    // ===== 작품 종류(mediaType) 검증 =====

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"movie", "tv"})
    void POST_contents_mediaType_movie_tv는_통과(String mediaType) throws Exception {
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.add("tmdbId", "12345");
        params.add("mediaType", mediaType);

        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/records"));

        then(watchRecordService).should().create(org.mockito.ArgumentMatchers.argThat(
                command -> mediaType.equals(command.mediaType()) && Long.valueOf(12345L).equals(command.tmdbId())));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"", " ", "Movie", "TV", "MOVIE", " movie", "movie ",
            "person", "https://example.com", "//example.com", "movie/1", "../tv"})
    void POST_contents_mediaType_허용되지_않은_값이면_폼_오류(String mediaType) throws Exception {
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.add("tmdbId", "12345");
        params.add("mediaType", mediaType);

        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(model().attributeHasFieldErrors("movieForm", "contentSelectionValid"))
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .contains("작품 정보가 올바르지 않습니다."));

        then(watchRecordService).shouldHaveNoInteractions();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"Movie", "person", "https://example.com"})
    void POST_contents_작품을_고르지_않아도_mediaType이_허용_밖이면_폼_오류(String mediaType) throws Exception {
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.add("tmdbId", "");
        params.add("mediaType", mediaType);

        mockMvc.perform(post("/records")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(model().attributeHasFieldErrors("movieForm", "contentSelectionValid"));

        then(watchRecordService).shouldHaveNoInteractions();
    }

    @Test
    void POST_contents_id_mediaType_허용되지_않은_값이면_수정하지_않음() throws Exception {
        given(watchRecordService.getForEdit(1L, USER_ID)).willReturn(WatchRecordFixture.createWatchRecordWithContent(1L, "/abc.jpg"));
        org.springframework.util.LinkedMultiValueMap<String, String> params = validFormParams();
        params.add("tmdbId", "12345");
        params.add("mediaType", "https://example.com");

        mockMvc.perform(post("/records/1")
                .with(csrf()).with(user(mockPrincipal()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .params(params))
                .andExpect(status().isOk())
                .andExpect(view().name("records/form"))
                .andExpect(model().attributeHasFieldErrors("movieForm", "contentSelectionValid"));

        then(watchRecordService).should(org.mockito.Mockito.never()).update(any(), any(), any());
    }

    @Test
    void GET_contents_new_mediaType이_허용되지_않은_값이면_작품을_채우지_않음() throws Exception {
        mockMvc.perform(get("/records/new")
                        .param("tmdbId", "12345")
                        .param("mediaType", "https://example.com")
                        .param("title", "영화")
                        .with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    RecordForm form = (RecordForm) result.getModelAndView().getModel().get("movieForm");
                    assertThat(form.getTmdbId()).isNull();
                    assertThat(form.getMediaType()).isNull();
                    assertThat(form.getTitle()).isEqualTo("영화");
                    assertThat(result.getResponse().getContentAsString()).doesNotContain("https://example.com");
                });
    }

    @Test
    void GET_contents_new_mediaType이_tv면_작품을_채움() throws Exception {
        mockMvc.perform(get("/records/new")
                        .param("tmdbId", "12345")
                        .param("mediaType", "tv")
                        .with(user(mockPrincipal())))
                .andExpect(status().isOk())
                .andExpect(result -> {
                    RecordForm form = (RecordForm) result.getModelAndView().getModel().get("movieForm");
                    assertThat(form.getTmdbId()).isEqualTo(12345L);
                    assertThat(form.getMediaType()).isEqualTo("tv");
                });
    }

    // ===== 헬퍼 =====

    private static CustomUserPrincipal mockPrincipal() {
        return new CustomUserPrincipal("user", "password", "테스트유저", "ROLE_USER");
    }

    private org.springframework.util.LinkedMultiValueMap<String, String> validFormParams() {
        org.springframework.util.LinkedMultiValueMap<String, String> params = new org.springframework.util.LinkedMultiValueMap<>();
        params.add("title", "테스트 영화");
        params.add("watchedDate", "2024-06-01");
        params.add("immersion", "GOOD");
        params.add("story", "CONVINCING");
        params.add("emotions", "FUNNY");
        params.add("taste", "MATCH");
        params.add("rating", "4.5");
        return params;
    }
}
