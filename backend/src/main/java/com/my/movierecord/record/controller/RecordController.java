package com.my.movierecord.record.controller;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.record.domain.WatchRecord;
import com.my.movierecord.record.dto.*;
import com.my.movierecord.record.enums.Emotion;
import com.my.movierecord.record.enums.Immersion;
import com.my.movierecord.record.enums.Story;
import com.my.movierecord.record.enums.Taste;
import com.my.movierecord.record.exception.RecordAccessDeniedException;
import com.my.movierecord.record.service.WatchRecordService;
import com.my.movierecord.common.web.LoginRedirects;
import com.my.movierecord.movie.domain.ContentMediaTypes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import com.my.movierecord.tmdb.image.PosterSize;
import com.my.movierecord.tmdb.image.TmdbImagePath;
import com.my.movierecord.tmdb.image.TmdbImageUrlProvider;

@Controller
@RequestMapping("/records")
public class RecordController {

    private static final int PAGE_SIZE = 20;
    private static final String EDIT_DENIED = "본인의 감상평만 수정할 수 있습니다.";
    private static final String DELETE_DENIED = "본인의 감상평만 삭제할 수 있습니다.";

    private final WatchRecordService watchRecordService;
    private final UserRepository userRepository;
    private final TmdbImageUrlProvider images;

    public RecordController(WatchRecordService watchRecordService, UserRepository userRepository,
                            TmdbImageUrlProvider images) {
        this.watchRecordService = watchRecordService;
        this.userRepository = userRepository;
        this.images = images;
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "0") int page,
                       @RequestParam(defaultValue = "latest") String sort,
                       @RequestParam(defaultValue = "all") String filter,
                       @AuthenticationPrincipal UserDetails userDetails,
                       HttpServletRequest request,
                       Model model) {
        if ("mine".equals(filter) && userDetails == null) {
            return "redirect:" + LoginRedirects.loginUrlReturningTo(request);
        }

        SortOption sortOption = SortOption.from(sort);
        Pageable pageable = PageRequest.of(Math.max(page, 0), PAGE_SIZE, sortOption.getSort());

        Long currentUserId = null;
        boolean isAdmin = false;
        RecordPageDto recordPageDto;

        if (userDetails != null) {
            User user = currentUser(userDetails);
            currentUserId = user.getId();
            isAdmin = "ROLE_ADMIN".equals(user.getRole());
            recordPageDto = "mine".equals(filter)
                    ? watchRecordService.listByUser(user.getId(), pageable)
                    : watchRecordService.list(pageable);
        } else {
            recordPageDto = watchRecordService.list(pageable);
        }

        Page<WatchRecord> recordPage = recordPageDto.getPage();
        List<RecordListItem> items = recordPageDto.getItems();

        model.addAttribute("items", items);
        model.addAttribute("page", recordPage);
        model.addAttribute("currentSort", sortOption);
        model.addAttribute("sortOptions", SortOption.values());
        model.addAttribute("currentFilter", filter);
        model.addAttribute("recordCount", recordPage.getTotalElements());
        model.addAttribute("currentUserId", currentUserId);
        model.addAttribute("isAdmin", isAdmin);
        return "records/list";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id,
                         @AuthenticationPrincipal UserDetails userDetails,
                         Model model) {
        WatchRecord record = watchRecordService.get(id);
        Long currentUserId = null;
        boolean isAdmin = false;
        if (userDetails != null) {
            User user = currentUser(userDetails);
            currentUserId = user.getId();
            isAdmin = "ROLE_ADMIN".equals(user.getRole());
        }
        model.addAttribute("item", RecordDetail.from(record, images));
        model.addAttribute("currentUserId", currentUserId);
        model.addAttribute("isAdmin", isAdmin);
        return "records/detail";
    }

    @GetMapping("/new")
    public String newForm(@RequestParam(required = false) Long tmdbId,
                          @RequestParam(required = false) String mediaType,
                          @RequestParam(required = false) String title,
                          @RequestParam(required = false) String posterPath,
                          Model model) {
        if (!model.containsAttribute("movieForm")) {
            RecordForm form = new RecordForm();
            // 작품 종류가 허용된 값이 아니면 작품을 고르지 않은 것으로 본다(제목만 채운다).
            if (ContentMediaTypes.isValid(mediaType)) {
                form.setTmdbId(tmdbId);
                form.setMediaType(mediaType);
            }
            form.setTitle(title);
            form.setPosterPath(TmdbImagePath.orNull(posterPath));
            model.addAttribute("movieForm", form);
        }
        populateFormReferences(model);
        model.addAttribute("mode", "create");
        model.addAttribute("existingThumbnailUrl", images.poster(posterPath, PosterSize.W342));
        return "records/form";
    }

    @PostMapping
    public String create(@Valid @ModelAttribute("movieForm") RecordForm form,
                         BindingResult bindingResult,
                         @AuthenticationPrincipal UserDetails userDetails,
                         Model model,
                         RedirectAttributes redirectAttributes) {
        if (bindingResult.hasErrors()) {
            removeLeftoverFlash(model);
            populateFormReferences(model);
            model.addAttribute("mode", "create");
            model.addAttribute("existingThumbnailUrl", images.poster(form.getPosterPath(), PosterSize.W342));
            return "records/form";
        }
        User user = userRepository.findByUsername(userDetails.getUsername())
                .orElseThrow(() -> new IllegalStateException("로그인된 사용자를 찾을 수 없습니다."));
        watchRecordService.create(form.toCommand(user.getId()));
        redirectAttributes.addFlashAttribute("success", "감상평이 등록되었습니다.");
        return "redirect:/records";
    }

    @GetMapping("/{id}/edit")
    public String editForm(@PathVariable Long id,
                           @AuthenticationPrincipal UserDetails userDetails,
                           Model model,
                           RedirectAttributes redirectAttributes) {
        WatchRecord record;
        try {
            record = watchRecordService.getForEdit(id, currentUser(userDetails).getId());
        } catch (RecordAccessDeniedException e) {
            return deny(redirectAttributes, EDIT_DENIED);
        }
        if (!model.containsAttribute("movieForm")) {
            model.addAttribute("movieForm", RecordForm.fromEntity(record));
        }
        RecordForm form = (RecordForm) model.getAttribute("movieForm");
        populateFormReferences(model);
        model.addAttribute("mode", "edit");
        model.addAttribute("movieId", id);
        // 썸네일은 저장된 기록이 아니라 폼 기준으로 만든다. 폼에 옮기지 않은 작품(작품 종류가 허용 밖인 기존 연결)은
        // 화면에도 "포스터 없음"으로 보여, 저장하면 그 연결이 해제된다는 것과 화면이 어긋나지 않게 한다.
        model.addAttribute("existingThumbnailUrl", images.poster(form.getPosterPath(), PosterSize.W342));
        return "records/form";
    }

    @PostMapping("/{id}")
    public String update(@PathVariable Long id,
                         @Valid @ModelAttribute("movieForm") RecordForm form,
                         BindingResult bindingResult,
                         @AuthenticationPrincipal UserDetails userDetails,
                         Model model,
                         RedirectAttributes redirectAttributes) {
        Long userId = currentUser(userDetails).getId();
        if (bindingResult.hasErrors()) {
            // 권한이 없으면 입력 오류보다 먼저 거부한다(종전과 같은 순서).
            try {
                watchRecordService.getForEdit(id, userId);
            } catch (RecordAccessDeniedException e) {
                return deny(redirectAttributes, EDIT_DENIED);
            }
            populateFormReferences(model);
            model.addAttribute("mode", "edit");
            model.addAttribute("movieId", id);
            // 수정 화면에서 다른 작품을 골랐을 수 있으므로 저장된 기록이 아니라 제출된 폼 기준으로 표시한다.
            model.addAttribute("existingThumbnailUrl", images.poster(form.getPosterPath(), PosterSize.W342));
            return "records/form";
        }
        try {
            watchRecordService.update(id, userId, form.toCommand(null));
        } catch (RecordAccessDeniedException e) {
            return deny(redirectAttributes, EDIT_DENIED);
        }
        redirectAttributes.addFlashAttribute("success", "감상평이 수정되었습니다.");
        return "redirect:/records";
    }

    @PostMapping("/{id}/delete")
    public String delete(@PathVariable Long id,
                         @AuthenticationPrincipal UserDetails userDetails,
                         RedirectAttributes redirectAttributes) {
        try {
            watchRecordService.delete(id, currentUser(userDetails).getId());
        } catch (RecordAccessDeniedException e) {
            return deny(redirectAttributes, DELETE_DENIED);
        }
        redirectAttributes.addFlashAttribute("success", "감상평이 삭제되었습니다.");
        return "redirect:/records";
    }

    private User currentUser(UserDetails userDetails) {
        return userRepository.findByUsername(userDetails.getUsername())
                .orElseThrow(() -> new IllegalStateException("로그인된 사용자를 찾을 수 없습니다."));
    }

    /** 수정·삭제 권한이 없을 때의 응답(종전과 같다): 안내 메시지를 남기고 목록으로 보낸다. */
    private String deny(RedirectAttributes redirectAttributes, String message) {
        redirectAttributes.addFlashAttribute("error", message);
        return "redirect:/records";
    }

    /**
     * 지난 저장·삭제의 안내를 지운다. 목록({@code GET /records})은 운영에서 SPA 가 그려 그 안내가 소비되지 않고 남는데, 대상 경로가
     * 같은 작성 요청({@code POST /records})에 실려 입력 오류 화면에 "등록되었습니다"처럼 보일 수 있다.
     */
    private static void removeLeftoverFlash(Model model) {
        model.asMap().keySet().removeAll(List.of("success", "error"));
    }

    private void populateFormReferences(Model model) {
        model.addAttribute("immersionOptions", Immersion.values());
        model.addAttribute("storyOptions", Story.values());
        model.addAttribute("emotionOptions", Emotion.values());
        model.addAttribute("tasteOptions", Taste.values());
    }
}
