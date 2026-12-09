package com.my.movierecord.auth.controller;

import com.my.movierecord.auth.dto.SignupForm;
import com.my.movierecord.auth.exception.UserAlreadyExistsException;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.auth.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * 사용자 인증 관련 HTTP 요청을 처리하는 컨트롤러.
 * 로그인, 회원가입 페이지 렌더링 및 회원가입 처리를 담당한다.
 */
@Controller
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;
    private final TokenService tokenService;
    private final CookieUtil cookieUtil;

    /**
     * 로그인 폼 페이지를 렌더링한다.
     */
    @GetMapping("/login")
    public String loginForm() {
        return "auth/login";
    }

    /**
     * 회원가입 폼 페이지를 렌더링한다.
     */
    @GetMapping("/signup")
    public String signupForm(Model model) {
        model.addAttribute("signupForm", new SignupForm());
        return "auth/signup";
    }

    /**
     * 사용자 회원가입 요청을 처리한다.
     * 비밀번호 확인 검증 후 서비스를 통해 사용자를 저장한다.
     * 중복된 아이디인 경우 예외를 처리하여 폼에 오류 메시지를 표시한다.
     */
    @PostMapping("/signup")
    public String signup(@Valid @ModelAttribute SignupForm signupForm, BindingResult result) {
        // 비밀번호와 비밀번호 확인이 일치하는지 검증(POST /api/auth/signup 도 같은 규칙)
        if (!result.hasFieldErrors("password") && !result.hasFieldErrors("passwordConfirm")
                && signupForm.isPasswordMismatch()) {
            result.rejectValue("passwordConfirm", "mismatch", "비밀번호가 일치하지 않습니다.");
        }
        if (result.hasErrors()) {
            return "auth/signup";
        }
        try {
            userService.signup(signupForm);
        } catch (UserAlreadyExistsException e) {
            result.rejectValue("username", "duplicate", "이미 사용 중인 아이디입니다.");
            return "auth/signup";
        }
        return "redirect:/auth/login?signupSuccess";
    }

    /**
     * 로그아웃(서버 렌더링 화면용). 인증 쿠키를 모두 지우고 홈으로 리다이렉트한다. 리프레시 쿠키는 새 Path
     * ({@code /api/auth}), 이전 Path({@code /auth}) 둘 다 지운다.
     *
     * <p>리프레시 쿠키는 {@code Path=/api/auth}라 이 경로로는 오지 않는다. 그래서 헤더의 로그아웃 버튼은
     * {@code /js/logout.js}가 먼저 {@code POST /api/auth/logout}으로 서버 폐기까지 하고, 이 엔드포인트는 스크립트가 실패할 때의
     * 대체 경로로 남는다. 이전 Path 쿠키가 실려 오면(전환 직후) 그 토큰은 여기서 폐기한다.
     *
     * <p>토큰 회전({@code POST /auth/token/refresh})은 {@code POST /api/auth/refresh}로 옮겼다. 리프레시 쿠키가 더 이상 이 경로로
     * 오지 않고, 서버 렌더링 화면에서 부르는 코드도 없다.
     */
    @PostMapping("/logout")
    public String logout(HttpServletRequest request, HttpServletResponse response) {
        cookieUtil.readRefreshToken(request).ifPresent(tokenService::revoke);
        cookieUtil.clearTokens(response);
        return "redirect:/";
    }
}
