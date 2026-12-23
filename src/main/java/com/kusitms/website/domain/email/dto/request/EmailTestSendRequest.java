package com.kusitms.website.domain.email.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "모집 알림 메일 테스트 발송 요청")
public class EmailTestSendRequest {
    @Schema(description = "테스트 메일을 받을 이메일", example = "kusitms@example.com", required = true)
    private String to;

    @Schema(description = "메일 제목 (최대 200자, 줄바꿈 불가)", example = "[큐시즘] 35기 모집이 시작되었습니다", required = true)
    private String subject;

    @Schema(description = "메일 본문 (일반 텍스트, 최대 10,000자)", example = "안녕하세요, 큐시즘입니다.\n35기 모집이 시작되었습니다.", required = true)
    private String content;

    @Schema(description = "버튼 문구 (최대 50자). buttonUrl과 함께 보내거나 둘 다 생략", example = "지원하기", nullable = true)
    private String buttonText;

    @Schema(description = "버튼 링크 (http:// 또는 https://, 최대 2,000자)", example = "https://www.kusitms.com/recruit", nullable = true)
    private String buttonUrl;
}
