package com.my.movierecord.admin.controller;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.auth.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.security.Principal;
import java.util.Optional;

@Controller
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {

    private final UserService userService;
    private final TokenService tokenService;

    @GetMapping("/members")
    public String memberList(Model model, Principal principal) {
        model.addAttribute("users", userService.findAllUsers());
        model.addAttribute("withdrawnUsers", userService.findWithdrawnUsers());
        model.addAttribute("currentUsername", principal.getName());
        return "admin/members";
    }

    @PostMapping("/members/{id}/withdraw")
    public String withdrawUser(@PathVariable Long id, Principal principal, RedirectAttributes redirectAttributes) {
        Optional<User> found = userService.findById(id);
        if (found.isEmpty()) {
            // 없는 id(주소를 직접 고친 경우 등). approve·restore 처럼 목록으로 돌아가되, 처리되지 않았다는 것을 알린다.
            redirectAttributes.addFlashAttribute("error", "대상 회원을 찾을 수 없습니다.");
            return "redirect:/admin/members";
        }
        if (found.get().getUsername().equals(principal.getName())) {
            redirectAttributes.addFlashAttribute("error", "본인 계정은 탈퇴 처리할 수 없습니다.");
            return "redirect:/admin/members";
        }
        userService.withdrawUser(id);
        // 세션이 없는 토큰 기반 인증에서는 리프레시 토큰을 폐기해 재갱신을 차단한다.
        // (발급된 액세스 토큰은 짧은 TTL 경과 후 자연 만료 — 계획서 Risks 명시 트레이드오프.)
        tokenService.revokeAllForUser(id);

        return "redirect:/admin/members";
    }

    @PostMapping("/members/{id}/approve")
    public String approveUser(@PathVariable Long id) {
        userService.approveUser(id);
        return "redirect:/admin/members";
    }

    @PostMapping("/members/{id}/restore")
    public String restoreUser(@PathVariable Long id) {
        userService.restoreUser(id);
        return "redirect:/admin/members";
    }

    @GetMapping("/users")
    public String redirectToMembers() {
        return "redirect:/admin/members";
    }
}
