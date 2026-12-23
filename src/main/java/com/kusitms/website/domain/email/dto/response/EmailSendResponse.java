package com.kusitms.website.domain.email.dto.response;

import com.kusitms.website.domain.email.entity.EmailDeliveryStatus;
import com.kusitms.website.domain.email.entity.EmailSend;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;
import java.util.Map;

@Getter
@Builder
@Schema(description = "모집 알림 메일 발송 이력 및 결과")
public class EmailSendResponse {
    @Schema(description = "발송 ID", example = "1")
    private Long id;

    @Schema(description = "모집 기수", example = "35")
    private Integer cardinal;

    @Schema(description = "메일 제목", example = "[큐시즘] 35기 모집이 시작되었습니다")
    private String subject;

    @Schema(description = "메일 본문", example = "안녕하세요, 큐시즘입니다.\n35기 모집이 시작되었습니다.")
    private String content;

    @Schema(description = "버튼 문구", example = "지원하기", nullable = true)
    private String buttonText;

    @Schema(description = "버튼 링크", example = "https://www.kusitms.com/recruit", nullable = true)
    private String buttonUrl;

    @Schema(description = "SENDING: 발송 중(재시도 대기 포함), COMPLETED: 모든 건 처리 완료", example = "COMPLETED", allowableValues = {"SENDING", "COMPLETED"})
    private String status;

    @Schema(description = "실제 발송 대상 수 (= 성공 + 최종 실패 + 제외 + 대기)", example = "120")
    private long totalCount;

    @Schema(description = "발송 성공 수", example = "117")
    private long successCount;

    @Schema(description = "최종 실패 수 (재시도 1회 포함 모두 실패)", example = "2")
    private long failedCount;

    @Schema(description = "발송 전에 수신거부 또는 삭제되어 제외된 수", example = "1")
    private long skippedCount;

    @Schema(description = "발송 대기 및 재시도 대기 수", example = "0")
    private long pendingCount;

    @Schema(description = "발송 요청 일시", example = "2027-01-02T12:00:00")
    private LocalDateTime createdAt;

    public static EmailSendResponse of(EmailSend send, Map<EmailDeliveryStatus, Long> counts) {
        long pending = counts.getOrDefault(EmailDeliveryStatus.PENDING, 0L);
        return EmailSendResponse.builder()
                .id(send.getId())
                .cardinal(send.getCardinal())
                .subject(send.getSubject())
                .content(send.getContent())
                .buttonText(send.getButtonText())
                .buttonUrl(send.getButtonUrl())
                .status(pending > 0 ? "SENDING" : "COMPLETED")
                .totalCount(counts.values().stream().mapToLong(Long::longValue).sum())
                .successCount(counts.getOrDefault(EmailDeliveryStatus.SENT, 0L))
                .failedCount(counts.getOrDefault(EmailDeliveryStatus.FAILED, 0L))
                .skippedCount(counts.getOrDefault(EmailDeliveryStatus.SKIPPED, 0L))
                .pendingCount(pending)
                .createdAt(send.getCreatedAt())
                .build();
    }
}
