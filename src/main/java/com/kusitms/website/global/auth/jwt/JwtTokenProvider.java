package com.kusitms.website.global.auth.jwt;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.annotation.PostConstruct;
import javax.servlet.http.HttpServletRequest;
import java.util.Base64;
import java.util.Date;

@Component
@RequiredArgsConstructor
public class JwtTokenProvider {

    private static final long ACCESS_TOKEN_VALIDITY = 1000L * 60 * 60; // 1시간
    private static final long REFRESH_TOKEN_VALIDITY = 1000L * 60 * 60 * 24 * 7; // 7일

    private final UserDetailsService userDetailsService;

    @Value("${spring.jwt.secretkey}")
    private String secretKey;

    @PostConstruct
    protected void init() {
        secretKey = Base64.getEncoder().encodeToString(secretKey.getBytes());
    }

    public String makeJwtToken(Long userId) {
        return createToken(userId, ACCESS_TOKEN_VALIDITY, "access");
    }

    public String makeRefreshToken(Long userId) {
        return createToken(userId, REFRESH_TOKEN_VALIDITY, "refresh");
    }

    private String createToken(Long userId, long validity, String tokenType) {
        Claims claims = Jwts.claims().setSubject(Long.toString(userId));
        claims.put("type", tokenType);
        Date now = new Date();

        return Jwts.builder()
                // setClaims는 기존 클레임을 통째로 교체하므로 iat, exp보다 먼저 호출해야 한다.
                .setClaims(claims)
                .setIssuedAt(now)
                .setExpiration(new Date(now.getTime() + validity))
                .signWith(SignatureAlgorithm.HS512, secretKey)
                .compact();
    }

    public Authentication getAuthentication(String token) {
        Jws<Claims> jws = Jwts.parser().setSigningKey(secretKey).parseClaimsJws(token);
        Claims claims = jws.getBody();
        String tokenType = claims.get("type", String.class);
        if (!"access".equals(tokenType)) {
            throw new IllegalArgumentException("액세스 토큰이 아닙니다.");
        }
        // 과거 버그로 만료 시각 없이 발급된 액세스 토큰은 만료로 처리해 재발급을 유도한다.
        if (claims.getExpiration() == null) {
            throw new ExpiredJwtException(jws.getHeader(), claims, "만료 시각이 없는 액세스 토큰입니다.");
        }
        UserDetails userDetails = userDetailsService.loadUserByUsername(claims.getSubject());
        return new UsernamePasswordAuthenticationToken(userDetails, "", userDetails.getAuthorities());
    }

    public Long getUserPk(String token) {
        Claims claims = Jwts.parser().setSigningKey(secretKey)
                .parseClaimsJws(token).getBody();

        return Long.valueOf(claims.getSubject());
    }

    public String getJwtFromRequest(HttpServletRequest request) {
        String bearerToken = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        return null;
    }

    public boolean validateToken(String jwtToken) {
        Jwts.parser().setSigningKey(secretKey).parseClaimsJws(jwtToken);
        return true;
    }
}
