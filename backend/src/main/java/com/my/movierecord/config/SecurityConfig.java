package com.my.movierecord.config;

import com.my.movierecord.auth.handler.OAuth2LoginFailureHandler;
import com.my.movierecord.auth.handler.OAuth2LoginSuccessHandler;
import com.my.movierecord.auth.security.ApiAccessDeniedHandler;
import com.my.movierecord.auth.security.CookieOAuth2AuthorizationRequestRepository;
import com.my.movierecord.auth.security.CookieUtil;
import com.my.movierecord.auth.security.JwtAuthenticationFilter;
import com.my.movierecord.auth.security.JwtProvider;
import com.my.movierecord.auth.security.LegacyCsrfCookieRemovalFilter;
import com.my.movierecord.auth.security.RestAuthenticationEntryPoint;
import com.my.movierecord.auth.service.CustomOAuth2UserService;
import com.my.movierecord.auth.service.CustomOidcUserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import tools.jackson.databind.ObjectMapper;

/**
 * 토큰(JWT 액세스 + 서버 보관 리프레시) 기반 stateless 보안 설정.
 *
 * <p>세션을 생성하지 않고({@link SessionCreationPolicy#STATELESS}), {@link JwtAuthenticationFilter}가
 * 매 요청 {@code ACCESS_TOKEN} 쿠키를 검증해 인증을 재구성한다. CSRF 는 {@code csrf.spa()}로 세션 비의존
 * {@link CookieCsrfTokenRepository}를 쓴다. 쿠키 이름은 Secure 쿠키를 쓰는 환경(운영)이 {@code __Host-XSRF-TOKEN}, 로컬 http 가
 * {@code XSRF-TOKEN}이다({@link #csrfTokenRepository(boolean)}). SPA 는 쿠키 값을 그대로 {@code X-XSRF-TOKEN} 헤더로 보낸다.
 *
 * <p>화면은 모두 SPA(nginx 가 서빙)이다. Spring 이 받는 것은 {@code /api/**}, OAuth2 브라우저 리다이렉트
 * ({@code /oauth2/authorization/*}, {@code /login/oauth2/code/*}), 로그아웃 대체 경로({@code POST /auth/logout})뿐이다.
 * 미인증·접근 거부·CSRF 실패는 경로와 관계없이 {@code Problem} JSON(401/403)이다.
 *
 * <p>아이디·비밀번호 로그인은 JSON API({@code POST /api/auth/login})만 받는다. 폼 로그인({@code POST /login})은 없다.
 *
 * <p>세션이 전혀 만들어지지 않도록 OAuth2 인가 요청 저장소도 쿠키 기반
 * ({@link CookieOAuth2AuthorizationRequestRepository})을 쓴다.
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties(OAuth2RedirectProperties.class)
public class SecurityConfig {

    /** Secure 쿠키를 쓰는 환경(운영)의 CSRF 쿠키 이름. 로컬 http 는 {@code CookieCsrfTokenRepository} 기본값 {@code XSRF-TOKEN}. */
    private static final String HOST_CSRF_COOKIE_NAME = "__Host-XSRF-TOKEN";

    @Autowired(required = false)
    private ClientRegistrationRepository clientRegistrationRepository;

    @Autowired(required = false)
    private CustomOAuth2UserService customOAuth2UserService;

    @Autowired(required = false)
    private CustomOidcUserService customOidcUserService;

    @Autowired(required = false)
    private OAuth2LoginSuccessHandler oauth2LoginSuccessHandler;

    @Autowired(required = false)
    private OAuth2LoginFailureHandler oauth2LoginFailureHandler;

    @Autowired
    private JwtProvider jwtProvider;

    @Autowired
    private CookieUtil cookieUtil;

    @Autowired
    private ObjectMapper objectMapper;

    /**
     * OAuth2 로그인 인가 요청(state/nonce)을 세션 대신 서명된 쿠키에 보관한다.
     * 기본 HttpSession 저장소는 소셜 로그인 시작 시 JSESSIONID 를 발급하므로 교체한다.
     */
    @Bean
    public AuthorizationRequestRepository<OAuth2AuthorizationRequest> authorizationRequestRepository(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.cookie.secure:false}") boolean secure) {
        return new CookieOAuth2AuthorizationRequestRepository(objectMapper, secret, secure);
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            AuthorizationRequestRepository<OAuth2AuthorizationRequest> authorizationRequestRepository,
            @Value("${app.cookie.secure:false}") boolean cookieSecure)
            throws Exception {
        RestAuthenticationEntryPoint entryPoint = new RestAuthenticationEntryPoint(objectMapper);
        ApiAccessDeniedHandler accessDeniedHandler = new ApiAccessDeniedHandler(objectMapper);

        http
                .authorizeHttpRequests(auth -> auth
                        // 오류 응답(ProblemErrorController). 서블릿 컨테이너가 오류를 넘기는 경로라 누구나 받아야 한다.
                        .requestMatchers("/error").permitAll()
                        // 로그아웃 대체 경로. 액세스 토큰이 만료된 뒤에도 쿠키를 지울 수 있어야 한다(CSRF 는 검사한다).
                        .requestMatchers(HttpMethod.POST, "/auth/logout").permitAll()
                        // 인증 API. 로그인 전에 부르거나(로그인·회원가입·CSRF), 액세스 토큰이 만료된 뒤에 부른다(재발급·로그아웃).
                        // CSRF 는 그대로 검사한다(로그인 CSRF 방지). /api/me 는 아래 /api/** authenticated() 를 따른다.
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                        // 소셜 첫 가입(/api/auth/social-signup)은 로그인 전이고, 서명 쿠키 SOCIAL_SIGNUP 으로 제공자 식별자를 확인한다.
                        .requestMatchers(HttpMethod.POST,
                                "/api/auth/login", "/api/auth/signup", "/api/auth/social-signup",
                                "/api/auth/refresh", "/api/auth/logout").permitAll()
                        // JSON API 중 공개 조회(인물·검색·작품 상세).
                        // 제목 검색(/api/search/titles)은 기록 작성 화면 전용이라 로그인이 필요하다(/api/**).
                        .requestMatchers(HttpMethod.GET, "/api/people/*", "/api/search",
                                "/api/movies/*", "/api/movies/*/ratings", "/api/movies/*/booking-links",
                                "/api/tv/*", "/api/tv/*/ratings").permitAll()
                        // 홈 섹션 6개(/api/home/spotlights 등). 공개다.
                        .requestMatchers(HttpMethod.GET, "/api/home/*").permitAll()
                        // 감상 기록 조회. 작성·수정·삭제(POST·PUT·DELETE)는 /api/** authenticated() 를 따른다.
                        // 목록의 filter=mine 은 로그인이 필요하고, 컨트롤러가 검사해 401 로 응답한다.
                        .requestMatchers(HttpMethod.GET, "/api/records", "/api/records/*").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        // actuator 는 관리 포트(9090)에서만 실제 노출되고 host 로 publish 하지 않는다.
                        // 관리 컨텍스트가 이 필터체인을 상속하므로 permitAll 로 열어 내부 네트워크에서 접근할 수 있게 한다.
                        // 공개 8080 쪽에는 actuator 엔드포인트가 없어 404 이므로 노출 위험이 없다.
                        .requestMatchers("/actuator/**").permitAll()
                        // 그 밖의 API 는 로그인이 필요하다. 새 API 는 따로 열지 않으면 여기에 걸린다.
                        .requestMatchers("/api/**").authenticated()
                        // API 밖에는 화면이 없다(SPA 는 nginx 가 서빙). 위에서 연 경로 말고는 매핑이 없으므로 로그인 여부와 관계없이
                        // 404 가 되게 연다(nginx 가 SPA 404 화면으로 바꾼다). OAuth2 시작·콜백은 이 규칙보다 앞의 필터가 처리한다.
                        // API 밖에 새 핸들러를 두면 NonApiMappingsTest 가 실패한다(공개 여부를 정하고 목록에 더한다).
                        .anyRequest().permitAll()
                )
                .csrf(csrf -> csrf
                        // = CookieCsrfTokenRepository.withHttpOnlyFalse() + SPA 용 요청 핸들러. 핸들러는 헤더 값은 원문 그대로,
                        // 폼 파라미터(_csrf)는 XOR 마스킹 값으로 비교하고, 토큰을 매 요청 불러와 쿠키가 없으면 새로 설정한다.
                        .spa()
                        // spa() 가 정한 저장소를 바꾼다(spa() 뒤에 불러야 한다). 쿠키 이름 말고는 spa() 의 저장소와 같다.
                        .csrfTokenRepository(csrfTokenRepository(cookieSecure))
                        // 기본 CsrfAuthenticationStrategy 는 "인증 시" 기존 XSRF-TOKEN 쿠키를 삭제하고
                        // 새 토큰은 지연 생성으로 남긴다. 그런데 sessionCreationPolicy 를 지정하면
                        // SessionManagementFilter 가 등록되어, JWT 필터가 인증을 채운 매 요청마다 이 전략이
                        // 실행된다. 토큰을 불러오지 않는 응답은 새 토큰을 저장하지 않으므로 브라우저 쿠키만 사라지고,
                        // 이어지는 상태 변경 요청이 403 이 된다.
                        // 세션이 없어 세션 고정(fixation) 방어용 토큰 재발급이 의미 없으므로 no-op 전략으로 바꾼다.
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy()))
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // 폼 로그인은 두지 않는다. 아이디·비밀번호 인증은 JSON 로그인 컨트롤러가 FormLoginAuthenticationConfig 의
                // DaoAuthenticationProvider 로 한다(계정 상태 검사는 비밀번호 검증 이후).
                // 로그아웃은 리프레시 토큰 폐기 + 쿠키 제거가 필요하므로 커스텀 엔드포인트(POST /auth/logout)로 처리한다.
                .logout(logout -> logout.disable())
                // accessDeniedHandler 로 등록해야 CsrfFilter 도 같은 핸들러를 쓴다.
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(entryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()))
                .addFilterBefore(new JwtAuthenticationFilter(jwtProvider, cookieUtil),
                        UsernamePasswordAuthenticationFilter.class);

        if (cookieSecure) {
            // 쿠키 이름 전환 2단계: 브라우저에 남은 예전 XSRF-TOKEN 쿠키를 지운다(값은 쓰지 않는다). 로컬 http 는 그 이름이
            // 지금 쓰는 쿠키이므로 등록하지 않는다.
            http.addFilterBefore(new LegacyCsrfCookieRemovalFilter(), CsrfFilter.class);
        }

        if (clientRegistrationRepository != null) {
            // loginPage 를 지정해야 Spring 이 기본 로그인 페이지를 만들지 않는다. 경로는 SPA 로그인 화면이다.
            http.oauth2Login(oauth2 -> {
                oauth2
                        .loginPage("/auth/login")
                        .authorizationEndpoint(endpoint -> endpoint
                                .authorizationRequestRepository(authorizationRequestRepository))
                        // scope 에 openid 가 있는 등록(Google)은 OIDC 경로, 나머지(Naver)는 OAuth2 경로다. 둘 다 식별자만 읽는다.
                        .userInfoEndpoint(userInfo -> {
                            userInfo.userService(customOAuth2UserService);
                            // 웹 슬라이스 테스트(@WebMvcTest)에는 이 @Service 가 없다. 운영 컨텍스트에서는 항상 있다.
                            if (customOidcUserService != null) {
                                userInfo.oidcUserService(customOidcUserService);
                            }
                        })
                        .failureHandler(oauth2LoginFailureHandler);
                // 웹 슬라이스 테스트(@WebMvcTest)에는 핸들러 @Component 가 없다. 운영 컨텍스트에서는 항상 있다.
                if (oauth2LoginSuccessHandler != null) {
                    oauth2.successHandler(oauth2LoginSuccessHandler);
                }
            });
        }

        return http.build();
    }

    /**
     * CSRF 토큰 저장소. Secure 쿠키를 쓰는 환경이면 쿠키를 {@code __Host-XSRF-TOKEN}(Secure, {@code Path=/}, Domain 없음,
     * HttpOnly 아님)으로 둔다. 접두사가 붙은 쿠키는 브라우저가 이 속성일 때만 받으므로, 다른 서브도메인이나 http 응답이 같은
     * 이름의 쿠키를 심을 수 없다. 이 저장소는 예전 이름({@code XSRF-TOKEN}) 쿠키를 읽지 않으므로 그 값으로 보낸 요청은
     * 403 이고, 쿠키가 없을 때처럼 서버가 새로 만든 토큰을 저장한다.
     *
     * <p>로컬 http 는 Safari 가 Secure 쿠키를 받지 않으므로 기존 {@code XSRF-TOKEN}({@code csrf.spa()}의 저장소와 같음)이다.
     */
    static CsrfTokenRepository csrfTokenRepository(boolean cookieSecure) {
        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        if (cookieSecure) {
            repository.setCookieName(HOST_CSRF_COOKIE_NAME);
            repository.setCookiePath("/");
            // request.isSecure() 는 프록시 뒤에서 false 일 수 있다. 접두사 쿠키는 Secure 가 빠지면 브라우저가 버리므로 고정한다.
            repository.setCookieCustomizer(cookie -> cookie.secure(true));
        }
        return repository;
    }
}
