package com.my.movierecord.config;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

/** OAuth2 리다이렉트 설정은 같은 오리진의 경로만 받는다. 다른 값이면 기동이 실패해야 한다(open redirect 방지). */
class OAuth2RedirectPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
            .withUserConfiguration(Config.class)
            .withPropertyValues(
                    "app.auth.oauth2-redirect.success=/records",
                    "app.auth.oauth2-redirect.pending=/auth/login?disabled",
                    "app.auth.oauth2-redirect.suspended=/auth/login?suspended",
                    "app.auth.oauth2-redirect.social-signup=/auth/signup?social",
                    "app.auth.oauth2-redirect.cancelled=/auth/login?error",
                    "app.auth.oauth2-redirect.failed=/auth/login?error");

    @ParameterizedTest
    @ValueSource(strings = {"/records", "/", "/auth/callback?error=account_pending", "/auth/callback#done"})
    void 같은_오리진_경로는_받는다(String value) {
        runner.withPropertyValues("app.auth.oauth2-redirect.success=" + value)
                .run(context -> assertThat(context).hasNotFailed()
                        .getBean(OAuth2RedirectProperties.class)
                        .extracting(OAuth2RedirectProperties::success).isEqualTo(value));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://evil.example", "//evil.example", "/\\evil.example", "evil.example",
            "javascript:alert(1)", "/a b", "/a\\b", "", "/.//evil.example", "/%2e%2e//evil.example"})
    void 다른_오리진으로_갈_수_있는_값은_기동을_막는다(String value) {
        runner.withPropertyValues("app.auth.oauth2-redirect.failed=" + value)
                .run(context -> assertThat(context).hasFailed());
    }

    @org.junit.jupiter.api.Test
    void 값이_없으면_기동을_막는다() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ValidationAutoConfiguration.class))
                .withUserConfiguration(Config.class)
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(OAuth2RedirectProperties.class)
    static class Config {
    }
}
