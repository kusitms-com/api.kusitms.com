package com.kusitms.website.domain.email.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import javax.persistence.*;
import java.time.LocalDateTime;

// 모집 알림 메일 발송 이력. 신청자를 나눠 보낼 수 있어 한 기수에 여러 건이 생길 수 있다.
@Entity
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EmailSend {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "email_send_id", nullable = false)
    private Long id;

    @Column(nullable = false)
    private Integer cardinal;

    @Column(nullable = false)
    private String subject;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;

    private String buttonText;

    @Column(columnDefinition = "TEXT")
    private String buttonUrl;

    // 발송을 요청한 운영진의 회원 PK
    @Column(nullable = false)
    private Long requestedBy;

    @Column(nullable = false)
    private LocalDateTime createdAt;
}
