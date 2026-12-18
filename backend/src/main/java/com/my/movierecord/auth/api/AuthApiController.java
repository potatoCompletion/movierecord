package com.my.movierecord.auth.api;

import com.my.movierecord.api.generated.api.AuthApi;
import com.my.movierecord.api.generated.model.CurrentUser;
import com.my.movierecord.api.generated.model.LoginRequest;
import com.my.movierecord.api.generated.model.SignupRequest;
import com.my.movierecord.api.generated.model.SignupResponse;
import com.my.movierecord.api.generated.model.SocialSignupRequest;
import com.my.movierecord.api.generated.model.SocialSignupResponse;
import com.my.movierecord.api.generated.model.WithdrawalRequest;
import com.my.movierecord.auth.dto.SignupForm;
import com.my.movierecord.auth.dto.SocialSignupForm;
import com.my.movierecord.auth.dto.TokenPair;
import com.my.movierecord.auth.exception.ExpiredRefreshTokenException;
import com.my.movierecord.auth.exception.InvalidRefreshTokenException;
import com.my.movierecord.auth.exception.SocialAccountExistsException;
import com.my.movierecord.auth.exception.SocialSignupExpiredException;
import com.my.movierecord.auth.oauth.CustomUserPrincipal;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.security.SocialSignupCookie;
import com.my.movierecord.auth.security.SocialSignupCookie.PendingSocialSignup;
import com.my.movierecord.auth.service.AccountWithdrawalService;
import com.my.movierecord.auth.service.AuthSessionService;
import com.my.movierecord.auth.service.TokenService;
import com.my.movierecord.auth.service.UserService;
import com.my.movierecord.common.api.ApiController;
import com.my.movierecord.common.api.ApiErrorCode;
import com.my.movierecord.common.api.ApiProblems;
import com.my.movierecord.common.api.ApiProblems.FieldViolation;
import com.my.movierecord.common.api.FieldValidationException;
import jakarta.validation.Validator;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;

/**
 * 인증 API({@code /api/auth/*}, {@code /api/me}). 계약은 {@code api/openapi.yaml}이고 매핑은 생성된 {@link AuthApi}가 갖는다.
 *
 * <p>아이디·비밀번호 로그인과 회원가입은 이 API 만 받는다(SPA 로그인·회원가입 화면이 부른다). 로그아웃 대체 경로
 * ({@code POST /auth/logout})와 같은 서비스를 쓴다. 실패 응답은 {@code ApiExceptionHandler}가 {@code Problem}으로 바꾸고, 요청 본문 검증 실패와
 * 토큰 재발급 실패만 이 컨트롤러의 {@code @ExceptionHandler}가 맡는다(메시지 원천 통일, 죽은 리프레시 쿠키 삭제).
 */
@Slf4j
@RequiredArgsConstructor
@ApiController
public class AuthApiController implements AuthApi {

    private final AuthenticationManager apiAuthenticationManager;
    private final AuthSessionService authSessionService;
    private final UserService userService;
    private final ActiveUsers activeUsers;
    private final TokenService tokenService;
    private final CookieUtil cookieUtil;
    private final SocialSignupCookie socialSignupCookie;
    private final AccountWithdrawalService accountWithdrawalService;
    private final Validator validator;

    /**
     * 토큰은 CSRF 필터가 매 요청 불러오고, 쿠키가 없으면 그 응답에 CSRF 쿠키를 설정한다({@code csrf.spa()}). 쿠키 이름은 운영
     * (Secure 쿠키)이 {@code __Host-XSRF-TOKEN}, 로컬 http 가 {@code XSRF-TOKEN}이다({@code SecurityConfig}, docs/auth.md 3장).
     */
    @Override
    public ResponseEntity<Void> getCsrfToken() {
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<CurrentUser> getCurrentUser() {
        // 닉네임 등은 액세스 토큰 클레임이 아니라 DB의 현재 값을 준다(닉네임 변경 직후에도 맞도록).
        return ResponseEntity.ok(CurrentUsers.from(activeUsers.require(ActiveUsers.currentUsername())));
    }

    /**
     * 실패는 {@code AuthenticationException}으로 올라가 {@code ApiExceptionHandler}가 바꾼다. 계정 상태 검사는 비밀번호 검증 이후라
     * 비밀번호가 틀리면 상태와 관계없이 401이다({@code FormLoginAuthenticationConfig}).
     */
    @Override
    public ResponseEntity<CurrentUser> login(LoginRequest loginRequest, @Nullable String refreshToken) {
        List<FieldViolation> errors = loginErrors(loginRequest);
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }
        Authentication authentication = apiAuthenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(loginRequest.getUsername(), loginRequest.getPassword()));
        String username = ((CustomUserPrincipal) authentication.getPrincipal()).getUsername();
        AuthSessionService.AuthSession session = authSessionService.establish(username, refreshToken);
        return ResponseEntity.ok()
                .headers(setCookies(cookieUtil.tokenCookies(session.tokens())))
                .body(CurrentUsers.from(session.user()));
    }

    /**
     * {@link SignupForm} 규칙(메시지 포함)과 비밀번호 확인 검사를 거친다. 검증 규칙은
     * {@code SignupForm} 한곳에만 있고, 스펙의 {@code SignupRequest}에는 필수 여부만 있다.
     */
    @Override
    public ResponseEntity<SignupResponse> signup(SignupRequest signupRequest) {
        SignupForm form = toForm(signupRequest);
        List<FieldViolation> errors = signupErrors(form);
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }
        userService.signup(form);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new SignupResponse(form.getUsername(), SignupResponse.StatusEnum.PENDING));
    }

    /**
     * 소셜 첫 가입. 쿠키를 먼저 본다(없거나 만료면 소셜 로그인부터 다시 해야 하므로). 만 14세 확인이 없으면 쿠키를 그대로 두고
     * 400 이라 화면에서 확인한 뒤 다시 보낼 수 있다. 계정을 만들면 쿠키를 지운다.
     */
    @Override
    public ResponseEntity<SocialSignupResponse> socialSignup(SocialSignupRequest socialSignupRequest,
                                                             @Nullable String socialSignupCookieValue) {
        PendingSocialSignup pending = socialSignupCookie.read(socialSignupCookieValue)
                .orElseThrow(SocialSignupExpiredException::new);
        List<FieldViolation> errors = socialSignupErrors(socialSignupRequest);
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }
        userService.socialSignup(pending.provider(), pending.providerId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.SET_COOKIE, socialSignupCookie.clearing().toString())
                .body(new SocialSignupResponse(SocialSignupResponse.StatusEnum.PENDING));
    }

    /** 본인 계정 탈퇴. 대상은 인증 정보의 사용자뿐이다. 끝나면 인증 쿠키를 지운다(로그아웃). */
    @Override
    public ResponseEntity<Void> withdraw(WithdrawalRequest withdrawalRequest) {
        accountWithdrawalService.withdraw(ActiveUsers.currentUsername(),
                withdrawalRequest.getPassword(), withdrawalRequest.getConfirmation());
        return ResponseEntity.noContent().headers(setCookies(cookieUtil.clearingCookies())).build();
    }

    @Override
    public ResponseEntity<Void> refreshTokens(@Nullable String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new MissingRefreshTokenException();
        }
        TokenPair tokens = tokenService.refresh(refreshToken);
        return ResponseEntity.noContent().headers(setCookies(cookieUtil.tokenCookies(tokens))).build();
    }

    /** 제출된 리프레시 토큰이 속한 로그인(family)의 토큰을 모두 폐기하고 인증 쿠키를 지운다. */
    @Override
    public ResponseEntity<Void> logout(@Nullable String refreshToken) {
        if (refreshToken != null && !refreshToken.isBlank()) {
            tokenService.revoke(refreshToken);
        }
        return ResponseEntity.noContent().headers(setCookies(cookieUtil.clearingCookies())).build();
    }

    /**
     * 생성된 인터페이스의 {@code @Valid}는 스펙의 필수 필드가 빠졌을 때만 실패한다. 그 경우에도 오류 목록은 이 컨트롤러의
     * 규칙(회원가입은 {@link SignupForm})으로 다시 만들어, 응답 메시지가 검증기 기본 문구나 요청 언어에 따라 달라지지 않게 한다.
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> handleInvalidBody(MethodArgumentNotValidException ex) {
        Object target = ex.getBindingResult().getTarget();
        List<FieldViolation> errors = switch (target) {
            case SignupRequest request -> signupErrors(toForm(request));
            case LoginRequest request -> loginErrors(request);
            case SocialSignupRequest request -> socialSignupErrors(request);
            case null, default -> List.of();
        };
        if (errors.isEmpty()) {
            errors = ApiProblems.violationsOf(ex.getBindingResult());
        }
        return ResponseEntity.badRequest().body(ApiProblems.validationFailed(errors));
    }

    /**
     * 토큰 재발급 실패(401)는 쓸 수 없는 리프레시 쿠키를 함께 지운다. 남겨 두면 클라이언트가 같은 쿠키로 재발급을 되풀이한다.
     * 두 예외는 토큰 재발급에서만 나온다.
     */
    @ExceptionHandler({InvalidRefreshTokenException.class, ExpiredRefreshTokenException.class})
    public ResponseEntity<ProblemDetail> handleRefreshFailure(RuntimeException ex, HttpServletRequest request) {
        if (ex instanceof MissingRefreshTokenException) {
            // 비로그인 방문자의 SPA 가 로그인 상태를 확인하며 늘 보내는 요청이다. 정상 흐름이라 경고로 남기지 않는다.
            log.debug("401 Unauthorized at {}: {}", request.getRequestURI(), ex.getMessage());
        } else {
            log.warn("401 Unauthorized at {}: {}", request.getRequestURI(), ex.getMessage());
        }
        ProblemDetail body = ex instanceof ExpiredRefreshTokenException
                ? ApiProblems.of(HttpStatus.UNAUTHORIZED, ApiErrorCode.REFRESH_EXPIRED, "로그인이 만료되었습니다. 다시 로그인해주세요.")
                : ApiProblems.of(HttpStatus.UNAUTHORIZED, ApiErrorCode.REFRESH_INVALID, "다시 로그인해주세요.");
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .headers(setCookies(List.of(cookieUtil.clearingRefreshCookie())))
                .body(body);
    }

    /** 소셜 첫 가입 쿠키가 쓸 수 없음(400). 남은 쿠키를 지워 소셜 로그인부터 다시 하게 한다. */
    @ExceptionHandler(SocialSignupExpiredException.class)
    public ResponseEntity<ProblemDetail> handleSocialSignupExpired(SocialSignupExpiredException ex, HttpServletRequest request) {
        log.warn("400 Bad Request at {}: {}", request.getRequestURI(), ex.getMessage());
        return ResponseEntity.badRequest()
                .header(HttpHeaders.SET_COOKIE, socialSignupCookie.clearing().toString())
                .body(ApiProblems.of(HttpStatus.BAD_REQUEST, ApiErrorCode.SOCIAL_SIGNUP_EXPIRED,
                        "가입 확인 시간이 지났습니다. 소셜 로그인을 다시 해주세요."));
    }

    /** 이미 가입한 소셜 계정(409). 쿠키는 더 쓸 데가 없으므로 지운다. */
    @ExceptionHandler(SocialAccountExistsException.class)
    public ResponseEntity<ProblemDetail> handleSocialAccountExists(SocialAccountExistsException ex, HttpServletRequest request) {
        log.warn("409 Conflict at {}: {}", request.getRequestURI(), ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .header(HttpHeaders.SET_COOKIE, socialSignupCookie.clearing().toString())
                .body(ApiProblems.of(HttpStatus.CONFLICT, ApiErrorCode.SOCIAL_ACCOUNT_EXISTS,
                        "이미 가입한 소셜 계정입니다. 소셜 로그인으로 들어와 주세요."));
    }

    /** 리프레시 쿠키 자체가 없는 재발급 요청. 응답은 다른 재발급 실패와 같고(401 REFRESH_INVALID) 로그 수준만 다르다. */
    static final class MissingRefreshTokenException extends InvalidRefreshTokenException {
        MissingRefreshTokenException() {
            super("Missing refresh token cookie");
        }
    }

    /** 빈 값만 거른다(길이 등은 따지지 않는다). 틀린 값은 인증 실패로 처리한다. */
    private static List<FieldViolation> loginErrors(LoginRequest request) {
        List<FieldViolation> errors = new ArrayList<>();
        if (request.getUsername() == null || request.getUsername().isBlank()) {
            errors.add(new FieldViolation("username", "NotBlank", "아이디를 입력해주세요."));
        }
        if (request.getPassword() == null || request.getPassword().isBlank()) {
            errors.add(new FieldViolation("password", "NotBlank", "비밀번호를 입력해주세요."));
        }
        return errors;
    }

    private List<FieldViolation> signupErrors(SignupForm form) {
        List<FieldViolation> errors = new ArrayList<>(ApiProblems.violationsOf(validator.validate(form)));
        boolean passwordFieldsValid = errors.stream()
                .noneMatch(e -> e.field().equals("password") || e.field().equals("passwordConfirm"));
        if (passwordFieldsValid && form.isPasswordMismatch()) {
            errors.add(new FieldViolation("passwordConfirm", "mismatch", "비밀번호가 일치하지 않습니다."));
        }
        return errors;
    }

    private List<FieldViolation> socialSignupErrors(SocialSignupRequest request) {
        SocialSignupForm form = new SocialSignupForm();
        form.setAgeConfirmed(request.getAgeConfirmed());
        return ApiProblems.violationsOf(validator.validate(form));
    }

    private static SignupForm toForm(SignupRequest request) {
        SignupForm form = new SignupForm();
        form.setUsername(request.getUsername());
        form.setPassword(request.getPassword());
        form.setPasswordConfirm(request.getPasswordConfirm());
        form.setAgeConfirmed(request.getAgeConfirmed());
        return form;
    }

    private static HttpHeaders setCookies(List<ResponseCookie> cookies) {
        HttpHeaders headers = new HttpHeaders();
        cookies.forEach(cookie -> headers.add(HttpHeaders.SET_COOKIE, cookie.toString()));
        return headers;
    }
}
