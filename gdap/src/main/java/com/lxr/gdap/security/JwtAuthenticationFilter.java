package com.lxr.gdap.security;

import com.lxr.gdap.common.constant.SecurityConstants;
import com.lxr.gdap.config.CacheSupportService;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Servlet filter validating Bearer JWT tokens, checking logout blacklist, and binding X-Org-Id context.
 */
@Slf4j
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider jwtTokenProvider;
    private final CacheSupportService cacheSupportService;
    private final OrgAccessService orgAccessService;

    /**
     * Construct JWT authentication filter with token provider, cache facade, and org access service.
     */
    public JwtAuthenticationFilter(
            JwtTokenProvider jwtTokenProvider,
            CacheSupportService cacheSupportService,
            OrgAccessService orgAccessService
    ) {
        this.jwtTokenProvider    = jwtTokenProvider;
        this.cacheSupportService = cacheSupportService;
        this.orgAccessService    = orgAccessService;
    }

    /**
     * Authenticate incoming requests carrying a valid JWT token and populate thread-local OrgContext.
     */
    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        try {
            // Authenticate Bearer JWT when present
            String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (StringUtils.hasText(authHeader) && authHeader.startsWith(SecurityConstants.BEARER_PREFIX)) {
                String token = authHeader.substring(SecurityConstants.BEARER_PREFIX.length()).trim();
                LoginUser loginUser = authenticateToken(token, request);
                if (loginUser != null) {
                    bindOrgContext(request, loginUser.getUserId());
                }
            }

            filterChain.doFilter(request, response);
        } finally {
            OrgContext.clear();
        }
    }

    /**
     * Parse token, check blacklist, and populate SecurityContextHolder.
     */
    private LoginUser authenticateToken(String token, HttpServletRequest request) {
        try {
            // Parse and verify cryptographic signature and expiration
            Claims claims = jwtTokenProvider.parseClaims(token);

            // Reject tokens explicitly logged out via blacklist
            if (cacheSupportService.isJwtBlacklisted(claims.getId())) {
                SecurityContextHolder.clearContext();
                return null;
            }

            // Populate stateless Spring Security authentication token
            LoginUser loginUser = jwtTokenProvider.toLoginUser(claims);
            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    loginUser,
                    null,
                    loginUser.getAuthorities()
            );
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
            return loginUser;
        } catch (Exception ex) {
            log.debug("JWT authentication skipped due to invalid token: {}", ex.getMessage());
            SecurityContextHolder.clearContext();
            return null;
        }
    }

    /**
     * Resolve and bind OrgContext when a valid numeric X-Org-Id header is provided.
     */
    private void bindOrgContext(HttpServletRequest request, Long userId) {
        String orgIdHeader = request.getHeader(SecurityConstants.HEADER_ORG_ID);
        if (!StringUtils.hasText(orgIdHeader)) {
            return;
        }

        // Ignore malformed headers so downstream @RequireOrgPerm rejects cleanly
        Long orgId = parsePositiveLong(orgIdHeader.trim());
        if (orgId == null) {
            log.debug("Ignoring malformed {} header: {}", SecurityConstants.HEADER_ORG_ID, orgIdHeader);
            return;
        }

        // Bind membership and RBAC context only if user belongs to target organization
        OrgContext.ContextData contextData = orgAccessService.resolveMemberContext(userId, orgId);
        if (contextData != null) {
            OrgContext.set(contextData);
        }
    }

    /**
     * Parse a strictly positive Long value or return null when invalid.
     */
    private Long parsePositiveLong(String rawValue) {
        try {
            long parsed = Long.parseLong(rawValue);
            if (parsed <= 0L) {
                return null;
            }
            return parsed;
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
