package com.my.movierecord.auth.oauth;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.core.user.OAuth2User;

public class CustomUserPrincipal implements UserDetails, OAuth2User {

    private final String username;
    private final String password;
    private final String displayNickname;
    private final Collection<? extends GrantedAuthority> authorities;
    private final Map<String, Object> attributes;
    private final String nameAttributeKey;
    private final boolean enabled;
    private final boolean accountNonLocked;

    public CustomUserPrincipal(String username, String displayNickname, String role,
                               Map<String, Object> attributes, String nameAttributeKey) {
        this.username = username;
        this.password = null;
        this.displayNickname = displayNickname;
        this.authorities = List.of(new SimpleGrantedAuthority(role));
        this.attributes = attributes;
        this.nameAttributeKey = nameAttributeKey;
        this.enabled = true;
        this.accountNonLocked = true;
    }

    public CustomUserPrincipal(String username, String password, String displayNickname, String role) {
        this(username, password, displayNickname, role, true, true);
    }

    /**
     * 아이디·비밀번호 로그인용 생성자. 계정 상태는 예외 대신 {@code enabled}/{@code accountNonLocked} 로 표현해,
     * 비밀번호 검증 이후(post-authentication) 단계에서 검사되도록 한다.
     */
    public CustomUserPrincipal(String username, String password, String displayNickname, String role,
                               boolean enabled, boolean accountNonLocked) {
        this.username = username;
        this.password = password;
        this.displayNickname = displayNickname;
        this.authorities = List.of(new SimpleGrantedAuthority(role));
        this.attributes = Map.of();
        this.nameAttributeKey = "";
        this.enabled = enabled;
        this.accountNonLocked = accountNonLocked;
    }

    public String getDisplayNickname() { return displayNickname; }

    @Override
    public Map<String, Object> getAttributes() { return attributes; }

    @Override
    public String getName() {
        if (attributes.isEmpty()) return username;
        return (String) attributes.get(nameAttributeKey);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() { return authorities; }

    @Override
    public String getPassword() { return password; }

    @Override
    public String getUsername() { return username; }

    @Override
    public boolean isEnabled() { return enabled; }

    @Override
    public boolean isAccountNonLocked() { return accountNonLocked; }
}
