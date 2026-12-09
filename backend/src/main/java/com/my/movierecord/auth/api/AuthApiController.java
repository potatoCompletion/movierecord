package com.my.movierecord.auth.api;

import com.my.movierecord.api.generated.api.AuthApi;
import com.my.movierecord.api.generated.model.CurrentUser;
import com.my.movierecord.api.generated.model.LoginRequest;
import com.my.movierecord.api.generated.model.SignupRequest;
import com.my.movierecord.api.generated.model.SignupResponse;
import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.dto.SignupForm;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.exception.InvalidRefreshTokenException;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.repository.UserRepository;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.service.AuthSessionService;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.auth.service.UserService;
import com.my.movierecord.common.api.ApiController;
import com.my.movierecord.common.api.ApiProblems.FieldViolation;
import com.my.movierecord.common.api.FieldValidationException;
import com.my.movierecord.common.api.UnauthenticatedException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * 인증 API({@code /api/auth/*}, {@code /api/me}). 계약은 {@code api/openapi.yaml}이고 매핑은 생성된 {@link AuthApi}가 갖는다.
 *
 * <p>서버 렌더링 화면의 폼 로그인({@code POST /login}), 회원가입({@code POST /auth/signup}), 로그아웃({@code POST /auth/logout})과
 * 같은 서비스·검증 규칙을 쓴다. 실패 응답은 {@code ApiExceptionHandler}가 {@code Problem}으로 바꾼다.
 */
@RequiredArgsConstructor
@ApiController
public class AuthApiController implements AuthApi {

    private final AuthenticationManager apiAuthenticationManager;
    private final AuthSessionService authSessionService;
    private final UserService userService;
    private final UserRepository userRepository;
    private final TokenService tokenService;
    private final CookieUtil cookieUtil;
    private final Validator validator;

    /** 토큰은 CSRF 필터가 매 요청 불러오고, 쿠키가 없으면 그 응답에 {@code XSRF-TOKEN}을 설정한다({@code csrf.spa()}). */
    @Override
    public ResponseEntity<Void> getCsrfToken() {
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<CurrentUser> getCurrentUser() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof CustomUserPrincipal principal)) {
            throw new UnauthenticatedException("no authenticated principal");
        }
        // 닉네임 등은 액세스 토큰 클레임이 아니라 DB의 현재 값을 준다(닉네임 변경 직후에도 맞도록).
        User user = userRepository.findByUsername(principal.getUsername())
                .filter(found -> found.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new UnauthenticatedException("token user is missing or not active"));
        return ResponseEntity.ok(toCurrentUser(user));
    }

    /**
     * 실패는 {@code AuthenticationException}으로 올라가 {@code ApiExceptionHandler}가 바꾼다. 계정 상태 검사는 비밀번호 검증 이후라
     * 비밀번호가 틀리면 상태와 관계없이 401이다({@code FormLoginAuthenticationConfig}).
     */
    @Override
    public ResponseEntity<CurrentUser> login(LoginRequest loginRequest, @Nullable String refreshToken) {
        Authentication authentication = apiAuthenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(loginRequest.getUsername(), loginRequest.getPassword()));
        String username = ((CustomUserPrincipal) authentication.getPrincipal()).getUsername();
        AuthSessionService.AuthSession session = authSessionService.establish(username, refreshToken);
        return ResponseEntity.ok()
                .headers(setCookies(cookieUtil.tokenCookies(session.tokens())))
                .body(toCurrentUser(session.user()));
    }

    /** 서버 렌더링 회원가입과 같은 {@link SignupForm} 규칙(메시지 포함)과 비밀번호 확인 검사를 거친다. */
    @Override
    public ResponseEntity<SignupResponse> signup(SignupRequest signupRequest) {
        SignupForm form = toForm(signupRequest);
        validate(form);
        userService.signup(form);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new SignupResponse(form.getUsername(), SignupResponse.StatusEnum.PENDING));
    }

    @Override
    public ResponseEntity<Void> refreshTokens(@Nullable String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new InvalidRefreshTokenException("Missing refresh token cookie");
        }
        TokenPair tokens = tokenService.refresh(refreshToken);
        return ResponseEntity.noContent().headers(setCookies(cookieUtil.tokenCookies(tokens))).build();
    }

    @Override
    public ResponseEntity<Void> logout(@Nullable String refreshToken) {
        if (refreshToken != null && !refreshToken.isBlank()) {
            tokenService.revoke(refreshToken);
        }
        return ResponseEntity.noContent().headers(setCookies(cookieUtil.clearingCookies())).build();
    }

    private void validate(SignupForm form) {
        List<FieldViolation> errors = new ArrayList<>(validator.validate(form).stream()
                .sorted(Comparator.comparing((ConstraintViolation<SignupForm> v) -> v.getPropertyPath().toString()))
                .map(v -> new FieldViolation(v.getPropertyPath().toString(),
                        v.getConstraintDescriptor().getAnnotation().annotationType().getSimpleName(),
                        v.getMessage()))
                .toList());
        boolean passwordFieldsValid = errors.stream()
                .noneMatch(e -> e.field().equals("password") || e.field().equals("passwordConfirm"));
        if (passwordFieldsValid && form.isPasswordMismatch()) {
            errors.add(new FieldViolation("passwordConfirm", "mismatch", "비밀번호가 일치하지 않습니다."));
        }
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }
    }

    private static SignupForm toForm(SignupRequest request) {
        SignupForm form = new SignupForm();
        form.setName(request.getName());
        form.setUsername(request.getUsername());
        form.setPassword(request.getPassword());
        form.setPasswordConfirm(request.getPasswordConfirm());
        return form;
    }

    private static CurrentUser toCurrentUser(User user) {
        CurrentUser.RoleEnum role = "ROLE_ADMIN".equals(user.getRole())
                ? CurrentUser.RoleEnum.ADMIN : CurrentUser.RoleEnum.USER;
        return new CurrentUser(user.getId(), user.getUsername(), user.getDisplayNickname(), role)
                .provider(user.getProvider());
    }

    private static HttpHeaders setCookies(List<ResponseCookie> cookies) {
        HttpHeaders headers = new HttpHeaders();
        cookies.forEach(cookie -> headers.add(HttpHeaders.SET_COOKIE, cookie.toString()));
        return headers;
    }
}
