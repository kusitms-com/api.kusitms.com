package com.kusitms.website.domain.email.entity;

public enum EmailDeliveryStatus {
    PENDING, // 발송 대기 또는 재시도 대기
    SENT,    // 발송 성공
    FAILED,  // 재시도까지 실패
    SKIPPED  // 발송 전에 수신거부되거나 삭제되어 보내지 않음
}
