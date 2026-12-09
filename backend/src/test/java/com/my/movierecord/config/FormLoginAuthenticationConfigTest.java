package com.my.movierecord.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.AccountStatusUserDetailsChecker;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsChecker;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * 전역 {@link AuthenticationManager}가 {@code formLoginAuthenticationProvider} 하나만 쓰는지 검증한다.
 *
 * <p>{@code AuthenticationProvider} 빈이 둘 이상 생기면 Spring Security 는 이 빈을 쓰지 않고
 * {@code UserDetailsService} 로 기본 provider(비밀번호 비교 전에 상태를 검사)를 자동 구성한다.
 * 관련 경고 로그는 application.properties 에서 꺼 두었으므로, 이 테스트가 그 회귀를 잡는다.
 */
@SpringBootTest
@ActiveProfiles("test")
class FormLoginAuthenticationConfigTest {

    @Autowired
    AuthenticationConfiguration authenticationConfiguration;

    @Autowired
    DaoAuthenticationProvider formLoginAuthenticationProvider;

    @Test
    void 전역_AuthenticationManager는_폼로그인_provider_하나만_가진다() throws Exception {
        AuthenticationManager manager = authenticationConfiguration.getAuthenticationManager();

        assertThat(manager).isInstanceOf(ProviderManager.class);
        assertThat(((ProviderManager) manager).getProviders())
                .singleElement()
                .isSameAs(formLoginAuthenticationProvider);
    }

    @Autowired
    AuthenticationManager apiAuthenticationManager;

    /** JSON 로그인 매니저를 빈으로 추가해도 전역(폼 로그인) 매니저는 그대로이고, 둘이 같은 provider 를 쓴다. */
    @Test
    void JSON_로그인_매니저는_폼로그인과_같은_provider만_쓰고_전역_매니저와_별개다() throws Exception {
        assertThat(apiAuthenticationManager).isInstanceOf(ProviderManager.class);
        assertThat(((ProviderManager) apiAuthenticationManager).getProviders())
                .singleElement()
                .isSameAs(formLoginAuthenticationProvider);
        assertThat(authenticationConfiguration.getAuthenticationManager()).isNotSameAs(apiAuthenticationManager);
    }

    @Test
    void 폼로그인_provider는_상태를_비밀번호_검증_이후에만_검사한다() {
        UserDetailsChecker pre = ReflectionTestUtils.invokeMethod(formLoginAuthenticationProvider, "getPreAuthenticationChecks");
        UserDetailsChecker post = ReflectionTestUtils.invokeMethod(formLoginAuthenticationProvider, "getPostAuthenticationChecks");
        UserDetails lockedAndDisabled = User.withUsername("checker")
                .password("pw")
                .disabled(true)
                .accountLocked(true)
                .build();

        assertThatCode(() -> pre.check(lockedAndDisabled)).doesNotThrowAnyException();
        assertThat(post).isInstanceOf(AccountStatusUserDetailsChecker.class);
        assertThat(formLoginAuthenticationProvider.isHideUserNotFoundExceptions()).isTrue();
    }
}
