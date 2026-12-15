package com.my.movierecord.config;

import com.my.movierecord.auth.domain.User;
import com.my.movierecord.auth.enums.UserStatus;
import com.my.movierecord.auth.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/** Spring 컨텍스트 없이 local 시딩 분기만 검증한다. */
@ExtendWith(MockitoExtension.class)
class DataInitializerTest {

    @Mock
    UserRepository userRepository;

    @Mock
    PasswordEncoder passwordEncoder;

    private DataInitializer initializer(String adminPassword) {
        return new DataInitializer(userRepository, passwordEncoder, adminPassword);
    }

    @Test
    void local_프로필에서만_동작한다() {
        Profile profile = DataInitializer.class.getAnnotation(Profile.class);

        assertThat(profile).isNotNull();
        assertThat(profile.value()).containsExactly("local");
    }

    @Test
    void 설정된_비밀번호로_admin을_생성한다() {
        given(passwordEncoder.encode(anyString())).willAnswer(inv -> "encoded:" + inv.getArgument(0));
        given(userRepository.existsByUsername("admin")).willReturn(false);

        initializer("seed-pw").run(null);

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User admin = captor.getValue();
        assertThat(admin.getUsername()).isEqualTo("admin");
        assertThat(admin.getName()).isEqualTo("관리자");
        assertThat(admin.getStatus()).isEqualTo(UserStatus.ACTIVE);
        assertThat(admin.getRole()).isEqualTo("ROLE_ADMIN");
        assertThat(admin.getPassword()).isEqualTo("encoded:seed-pw");
    }

    @Test
    void 비밀번호가_비어_있으면_예외_없이_건너뛴다() {
        initializer("").run(null);
        initializer("   ").run(null);
        initializer(null).run(null);

        verifyNoInteractions(userRepository, passwordEncoder);
    }

    @Test
    void admin이_이미_존재하면_다시_만들지_않는다() {
        given(userRepository.existsByUsername("admin")).willReturn(true);

        initializer("seed-pw").run(null);

        verify(userRepository, never()).save(any(User.class));
        verifyNoInteractions(passwordEncoder);
    }
}
