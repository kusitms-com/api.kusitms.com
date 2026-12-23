package com.kusitms.website.domain.email.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "모집 알림 메일 발송 요청")
public class EmailSendRequest {
    @Schema(description = "모집 기수. 같은 기수의 메일은 한 사람에게 한 번만 발송됩니다.", example = "35", required = true)
    private Integer cardinal;

    @Schema(description = "받을 신청자의 이메일 ID 목록 (1개 이상). 이미 이 기수 메일을 보낸 신청자와 삭제된 ID는 자동으로 제외합니다.", example = "[3, 2, 1]", required = true)
    private List<Long> emailIds;

    @Schema(description = "메일 제목 (최대 200자, 줄바꿈 불가)", example = "[큐시즘] 35기 모집이 시작되었습니다", required = true)
    private String subject;

    @Schema(description = "메일 본문 (최대 10,000자). 일반 텍스트이며 줄바꿈은 그대로 표시되고 HTML 태그는 문자 그대로 표시됩니다.",
            example = "안녕하세요, 큐시즘입니다.\n35기 모집이 시작되었습니다.", required = true)
    private String content;

    @Schema(description = "버튼 문구 (최대 50자). buttonUrl과 함께 보내거나 둘 다 생략", example = "지원하기", nullable = true)
    private String buttonText;

    @Schema(description = "버튼 링크 (http:// 또는 https://, 최대 2,000자)", example = "https://www.kusitms.com/recruit", nullable = true)
    private String buttonUrl;
}
