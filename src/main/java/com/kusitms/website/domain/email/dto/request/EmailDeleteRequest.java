package com.kusitms.website.domain.email.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "모집 알림 이메일 일괄 삭제 요청")
public class EmailDeleteRequest {
    @Schema(description = "삭제할 이메일 ID 목록 (1개 이상)", example = "[3, 2]", required = true)
    private List<Long> emailIds;
}
