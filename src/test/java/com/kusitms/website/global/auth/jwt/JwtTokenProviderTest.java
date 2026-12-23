package com.kusitms.website.global.auth.jwt;

import com.kusitms.website.domain.user.dto.response.SignInResponse;
import com.kusitms.website.domain.user.entity.Member;
import com.kusitms.website.domain.user.entity.MemberAuthority;
import com.kusitms.website.domain.user.entity.MemberRole;
import com.kusitms.website.domain.user.entity.MemberStatus;
import com.kusitms.website.domain.user.repository.MemberRepository;
import com.kusitms.website.domain.user.service.MemberService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class JwtTokenProviderTest {

    @Autowired MockMvc mockMvc;
    @Autowired MemberRepository memberRepository;
    @Autowired JwtTokenProvider jwtTokenProvider;
    @Autowired MemberService memberService;

    Member member;

    @BeforeEach
    void setUp() {
        member = Member.builder()
                .id("jwt-member")
                .name("jwt-member")
                .cardinal(34)
                .status(MemberStatus.APPROVED)
                .role(MemberRole.YB)
                .build();
        member.updateAuthority(MemberAuthority.MEMBER);
        memberRepository.saveAndFlush(member);
    }

    @Test
    @DisplayName("액세스 토큰은 발급 1시간 뒤 만료된다")
    void accessTokenExpiresInOneHour() {
        Claims claims = parse(jwtTokenProvider.makeJwtToken(member.getUserId()));

        assertThat(claims.get("type", String.class)).isEqualTo("access");
        assertValidity(claims, Duration.ofHours(1));
    }

    @Test
    @DisplayName("리프레시 토큰은 발급 7일 뒤 만료된다")
    void refreshTokenExpiresInSevenDays() {
        Claims claims = parse(jwtTokenProvider.makeRefreshToken(member.getUserId()));

        assertThat(claims.get("type", String.class)).isEqualTo("refresh");
        assertValidity(claims, Duration.ofDays(7));
    }

    @Test
    @DisplayName("유효한 액세스 토큰은 통과하고, 만료된 액세스 토큰은 401로 거부된다")
    void expiredAccessTokenIsRejected() throws Exception {
        mockMvc.perform(get("/api/mypage/account")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtTokenProvider.makeJwtToken(member.getUserId())))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/mypage/account")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredAccessToken()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("액세스 토큰이 만료되었습니다. 토큰을 재발급해주세요."));
    }

    @Test
    @DisplayName("만료 시각이 없는 기존 액세스 토큰은 만료된 토큰과 같은 401로 거부된다")
    void accessTokenWithoutExpirationIsRejected() throws Exception {
        mockMvc.perform(get("/api/mypage/account")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenWithoutExpiration("access")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("액세스 토큰이 만료되었습니다. 토큰을 재발급해주세요."));
    }

    @Test
    @DisplayName("만료 시각이 없는 기존 리프레시 토큰은 한 번만 재발급에 쓸 수 있고, 만료가 있는 토큰으로 교체된다")
    void refreshTokenWithoutExpirationIsReplaced() {
        String legacyToken = tokenWithoutExpiration("refresh");
        member.updateRefreshToken(ReflectionTestUtils.invokeMethod(memberService, "hashToken", legacyToken));
        memberRepository.saveAndFlush(member);

        SignInResponse response = memberService.refreshToken(legacyToken);

        assertValidity(parse(response.getAccessToken()), Duration.ofHours(1));
        assertValidity(parse(response.getRefreshToken()), Duration.ofDays(7));
        assertThatThrownBy(() -> memberService.refreshToken(legacyToken))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private void assertValidity(Claims claims, Duration validity) {
        assertThat(claims.getSubject()).isEqualTo(member.getUserId().toString());
        assertThat(claims.getIssuedAt()).isNotNull();
        assertThat(claims.getExpiration()).isNotNull();
        assertThat(Duration.between(claims.getIssuedAt().toInstant(), claims.getExpiration().toInstant()))
                .isEqualTo(validity);
    }

    private String expiredAccessToken() {
        Claims claims = Jwts.claims().setSubject(member.getUserId().toString());
        claims.put("type", "access");
        return Jwts.builder()
                .setClaims(claims)
                .setExpiration(new Date(System.currentTimeMillis() - 1000))
                .signWith(SignatureAlgorithm.HS512, signingKey())
                .compact();
    }

    // 만료 시각 누락 버그가 있던 시기에 발급된 토큰과 같은 형태
    private String tokenWithoutExpiration(String type) {
        Claims claims = Jwts.claims().setSubject(member.getUserId().toString());
        claims.put("type", type);
        return Jwts.builder()
                .setClaims(claims)
                .signWith(SignatureAlgorithm.HS512, signingKey())
                .compact();
    }

    private Claims parse(String token) {
        return Jwts.parser().setSigningKey(signingKey()).parseClaimsJws(token).getBody();
    }

    private String signingKey() {
        return (String) ReflectionTestUtils.getField(jwtTokenProvider, "secretKey");
    }
}
