package com.my.movierecord.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * 서버 렌더링 화면의 로그인 링크(헤더, 영화·TV 상세의 "감상평 남기기")가 로그인 뒤 지금 화면으로 돌아오도록
 * {@code loginUrl} 모델 속성을 둔다. 템플릿은 값이 없으면(오류 화면 등) {@code /auth/login} 으로 둔다.
 */
@ControllerAdvice
public class LoginLinkAdvice {

    @ModelAttribute("loginUrl")
    public String loginUrl(HttpServletRequest request) {
        return LoginRedirects.loginUrlReturningTo(request);
    }
}
