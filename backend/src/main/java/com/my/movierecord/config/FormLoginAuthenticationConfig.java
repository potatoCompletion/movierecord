package com.my.movierecord.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AccountStatusUserDetailsChecker;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 아이디·비밀번호 로그인이 쓰는 {@link DaoAuthenticationProvider}. 폼 로그인({@code SecurityConfig#formLogin})과
 * JSON 로그인({@code POST /api/auth/login})이 같은 provider 인스턴스를 쓰므로 두 경로의 검증 규칙이 항상 같다.
 *
 * <p>기본 설정은 계정 상태(잠금·비활성)를 비밀번호 비교 <em>전</em>(pre-authentication)에 검사한다.
 * 그러면 비밀번호를 몰라도 계정 상태별 실패 응답이 달라지므로, 상태 검사를 비밀번호 검증 <em>후</em>
 * (post-authentication)로 옮긴다. 비밀번호가 틀리면 계정 유무·상태와 관계없이 같은 실패
 * ({@code BadCredentialsException})가 된다.
 *
 * <p>없는 아이디에 대한 더미 비밀번호 비교(타이밍 보호)와 {@code hideUserNotFoundExceptions}는
 * {@link DaoAuthenticationProvider}의 기본 동작을 그대로 쓴다.
 *
 * <p>{@code AuthenticationProvider} 빈이 하나만 있으면 Spring Security 가 전역 {@code AuthenticationManager}
 * 를 이 빈으로 구성하고, {@code UserDetailsService} 빈으로 기본 provider 를 따로 만들지 않는다. OAuth2 로그인
 * provider 는 {@code HttpSecurity} 로컬 매니저에 등록되므로 영향이 없다. {@code @WebMvcTest} 슬라이스가
 * {@code SecurityConfig} 만 import 해도 깨지지 않도록 별도 설정 클래스로 둔다.
 */
@Configuration
public class FormLoginAuthenticationConfig {

    @Bean
    public DaoAuthenticationProvider formLoginAuthenticationProvider(UserDetailsService userDetailsService,
                                                                      PasswordEncoder passwordEncoder) {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        // 비밀번호 비교 전에는 아무 상태도 검사하지 않는다.
        provider.setPreAuthenticationChecks(user -> { });
        // 비밀번호가 맞은 뒤 잠금(WITHDRAWN) → 비활성(PENDING) → 만료 순으로 검사한다.
        provider.setPostAuthenticationChecks(new AccountStatusUserDetailsChecker());
        return provider;
    }

    /**
     * JSON 로그인 컨트롤러가 주입받는 매니저. 위 provider 하나만 감싼다.
     *
     * <p>{@code AuthenticationConfiguration}은 전역 매니저를 {@code AuthenticationProvider} 빈으로 먼저 만들고,
     * {@code AuthenticationManager} 빈은 그 결과가 없을 때만 쓴다. 그래서 이 빈을 추가해도 폼 로그인이 쓰는 전역 매니저는
     * 그대로다({@code FormLoginAuthenticationConfigTest}).
     */
    @Bean
    public AuthenticationManager apiAuthenticationManager(DaoAuthenticationProvider formLoginAuthenticationProvider) {
        return new ProviderManager(formLoginAuthenticationProvider);
    }
}
