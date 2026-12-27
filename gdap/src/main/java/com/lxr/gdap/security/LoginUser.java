package com.lxr.gdap.security;

import com.lxr.gdap.common.constant.RoleConstants;
import lombok.Builder;
import lombok.Data;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Collection;
import java.util.List;

/**
 * Org-agnostic authenticated global user principal stored in Spring Security context.
 */
@Data
@Builder
public class LoginUser implements UserDetails {

    private static final long serialVersionUID = 1L;
    private static final String DEFAULT_AUTHENTICATED_ROLE = "USER";

    private Long userId;
    private String username;
    private String realName;
    private String passwordHash;
    private boolean enabled;
    private String tokenId;
    private Integer isVerifierEnabled;

    /**
     * Return baseline authenticated authority for Spring Security route checks.
     */
    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        return List.of(new SimpleGrantedAuthority(RoleConstants.ROLE_PREFIX + DEFAULT_AUTHENTICATED_ROLE));
    }

    /**
     * Return BCrypt password hash.
     */
    @Override
    public String getPassword() {
        return passwordHash;
    }

    /**
     * Return login username.
     */
    @Override
    public String getUsername() {
        return username;
    }

    /**
     * Indicate account is not expired.
     */
    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    /**
     * Indicate account is not locked.
     */
    @Override
    public boolean isAccountNonLocked() {
        return enabled;
    }

    /**
     * Indicate credentials are not expired.
     */
    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    /**
     * Indicate account is active.
     */
    @Override
    public boolean isEnabled() {
        return enabled;
    }
}
