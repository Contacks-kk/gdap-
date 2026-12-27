package com.lxr.gdap.security;

import com.lxr.gdap.common.api.ResultCode;
import com.lxr.gdap.common.constant.CommonConstants;
import com.lxr.gdap.common.constant.SecurityConstants;
import com.lxr.gdap.common.exception.BusinessException;
import com.lxr.gdap.config.GdapProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.UUID;

/**
 * Global JWT token creation, parsing, and validation component backed by JJWT 0.12.x.
 */
@Slf4j
@Component
public class JwtTokenProvider {

    private final GdapProperties properties;
    private final Environment environment;
    private SecretKey signingKey;

    /**
     * Initialize JWT token provider with configuration and active Spring environment.
     */
    public JwtTokenProvider(GdapProperties properties, Environment environment) {
        this.properties  = properties;
        this.environment = environment;
    }

    /**
     * Initialize HMAC-SHA256 signing key from environment variable or ephemeral dev key.
     */
    @PostConstruct
    public void initSigningKey() {
        String rawSecret = properties.getJwt().getSecret();
        if (StringUtils.hasText(rawSecret)) {
            byte[] keyBytes = rawSecret.getBytes(StandardCharsets.UTF_8);
            if (keyBytes.length < SecurityConstants.MIN_JWT_SECRET_BYTES) {
                throw new IllegalStateException("gdap.jwt.secret must be at least 32 bytes for HS256");
            }
            this.signingKey = Keys.hmacShaKeyFor(keyBytes);
            return;
        }

        // Refuse empty JWT secret in production profile
        boolean prodProfile = Arrays.asList(environment.getActiveProfiles()).contains(SecurityConstants.PROFILE_PROD);
        if (prodProfile) {
            throw new IllegalStateException("JWT_SECRET environment variable must be configured in prod profile");
        }

        // Generate an ephemeral runtime secret for local development so no secret is hardcoded
        byte[] randomBytes = new byte[SecurityConstants.MIN_JWT_SECRET_BYTES];
        new SecureRandom().nextBytes(randomBytes);
        this.signingKey = Keys.hmacShaKeyFor(randomBytes);
        log.warn(
                "gdap.jwt.secret (JWT_SECRET) is not set; using an ephemeral HS256 signing key for non-prod startup "
                        + "(existing browser tokens will fail signature verification after restart; set gdap.jwt.secret "
                        + "in application-local.yaml or env JWT_SECRET with >=32 bytes to keep tokens valid across restarts)"
        );
    }

    /**
     * Issue a signed org-agnostic JWT access token for an authenticated global user.
     */
    public String generateToken(LoginUser user) {
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(properties.getJwt().getExpirationSeconds());
        String jti = UUID.randomUUID().toString().replace("-", "");

        return Jwts.builder()
                .id(jti)
                .issuer(properties.getJwt().getIssuer())
                .subject(user.getUsername())
                .claim(SecurityConstants.CLAIM_USER_ID, user.getUserId())
                .claim(SecurityConstants.CLAIM_REAL_NAME, user.getRealName())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }

    /**
     * Parse and verify JWT claims from a compact bearer token string.
     */
    public Claims parseClaims(String token) {
        try {
            return Jwts.parser()
                    .verifyWith(signingKey)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
        } catch (JwtException | IllegalArgumentException ex) {
            log.debug("JWT verification failed: {}", ex.getMessage());
            throw new BusinessException(ResultCode.UNAUTHORIZED, "Invalid or expired JWT token");
        }
    }

    /**
     * Convert parsed JWT claims into an org-agnostic LoginUser principal.
     */
    public LoginUser toLoginUser(Claims claims) {
        Long userId = toLong(claims.get(SecurityConstants.CLAIM_USER_ID));
        String realName = claims.get(SecurityConstants.CLAIM_REAL_NAME, String.class);

        return LoginUser.builder()
                .userId(userId)
                .username(claims.getSubject())
                .realName(realName)
                .enabled(true)
                .tokenId(claims.getId())
                .build();
    }

    /**
     * Compute remaining lifetime in seconds until JWT expiration.
     */
    public long getRemainingSeconds(Claims claims) {
        Date exp = claims.getExpiration();
        if (exp == null) {
            return 0L;
        }
        long diffSeconds = (exp.getTime() - System.currentTimeMillis()) / CommonConstants.MILLIS_PER_SECOND;
        return Math.max(diffSeconds, 0L);
    }

    /**
     * Safely convert numeric claim values into Long.
     */
    private Long toLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(value.toString());
    }
}
