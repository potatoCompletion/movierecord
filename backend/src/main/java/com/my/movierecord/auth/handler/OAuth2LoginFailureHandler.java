package com.my.movierecord.auth.handler;

import com.my.movierecord.config.OAuth2RedirectProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * OAuth2 로그인 실패 처리. 오류 코드를 정해진 몇 가지로만 나눠 설정의 고정 경로({@code app.auth.oauth2-redirect.*})로 보낸다.
 * IdP 가 준 오류 설명·예외 메시지는 URL 에 넣지 않는다.
 */
@Component
@RequiredArgsConstructor
public class OAuth2LoginFailureHandler implements AuthenticationFailureHandler {

    private final OAuth2RedirectProperties redirects;

    @Override
    public void onAuthenticationFailure(HttpServletRequest request,
                                        HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        String url = redirects.failed();
        if (exception instanceof OAuth2AuthenticationException oae) {
            url = switch (oae.getError().getErrorCode()) {
                case "account_pending" -> redirects.pending();
                case "account_withdrawn" -> redirects.withdrawn();
                // 사용자가 IdP 동의 화면에서 취소했을 때 IdP 가 돌려주는 표준 오류 코드(RFC 6749 4.1.2.1)
                case "access_denied" -> redirects.cancelled();
                default -> redirects.failed();
            };
        }
        response.sendRedirect(url);
    }
}
