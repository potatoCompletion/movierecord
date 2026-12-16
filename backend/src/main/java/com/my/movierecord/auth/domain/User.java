package com.my.movierecord.auth.domain;

import com.my.movierecord.auth.enums.UserStatus;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.regex.Pattern;

@Entity
@Table(name = "users", uniqueConstraints = @UniqueConstraint(name = "uk_user_provider", columnNames = {"provider", "provider_id"}))
@EntityListeners(AuditingEntityListener.class)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {

    /** 닉네임을 따로 정하지 않은 사용자를 부르는 이름. 가입할 때 주는 자동 닉네임({@code 관객_48213})의 앞부분이기도 하다. */
    public static final String DEFAULT_PUBLIC_NAME = "관객";

    /** 예전 가입이 아이디와 겹치는 닉네임을 피하려고 아이디 뒤에 붙이던 접미사. */
    private static final Pattern DERIVED_NICKNAME_SUFFIX = Pattern.compile("_[0-9]{4}");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(nullable = false)
    private String password;

    @Column(name = "full_name", nullable = false, length = 50)
    private String name;

    @Column(length = 50, unique = true)
    private String nickname;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private UserStatus status;

    @Column(nullable = false, length = 20)
    private String role;

    @Column(length = 10)
    private String provider;

    @Column(name = "provider_id")
    private String providerId;

    @CreatedDate
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    @Builder
    private User(String username, String password, String name, String nickname, UserStatus status, String role, String provider, String providerId) {
        this.username = username;
        this.password = password;
        this.name = name;
        this.nickname = nickname;
        this.status = status != null ? status : UserStatus.PENDING;
        this.role = role != null ? role : "ROLE_USER";
        this.provider = provider;
        this.providerId = providerId;
    }

    public void approve() {
        this.status = UserStatus.ACTIVE;
    }

    public void withdraw() {
        this.status = UserStatus.WITHDRAWN;
    }

    /** 본인과 관리자에게 보이는 이름. 다른 사람에게 보이는 곳에는 {@link #getPublicNickname()}을 쓴다. */
    public String getDisplayNickname() {
        return nickname != null ? nickname : username;
    }

    /**
     * 기록 작성자처럼 다른 사람에게 보이는 이름. 직접 정한 닉네임과 자동 닉네임은 그대로, 닉네임이 없거나 아이디에서 만든 값이면
     * {@link #DEFAULT_PUBLIC_NAME}이다.
     */
    public String getPublicNickname() {
        return nickname == null || isNicknameDerivedFromUsername() ? DEFAULT_PUBLIC_NAME : nickname;
    }

    /**
     * 닉네임이 아이디와 같거나 {@code 아이디_숫자4자리}인지. 아이디 조회와 유니크 제약이 대소문자를 구분하지 않으므로
     * ({@code V1__init.sql}의 {@code utf8mb4_unicode_ci}) 여기서도 구분하지 않는다.
     */
    private boolean isNicknameDerivedFromUsername() {
        return nickname.regionMatches(true, 0, username, 0, username.length())
                && (nickname.length() == username.length()
                || DERIVED_NICKNAME_SUFFIX.matcher(nickname.substring(username.length())).matches());
    }

    public void updateNickname(String nickname) {
        this.nickname = nickname;
    }

    /** 로그인 성공 시각을 남긴다. 시각은 호출하는 서비스가 서비스 {@code Clock}(Asia/Seoul)으로 만들어 넘긴다. */
    public void recordLogin(LocalDateTime loggedInAt) {
        this.lastLoginAt = loggedInAt;
    }
}
