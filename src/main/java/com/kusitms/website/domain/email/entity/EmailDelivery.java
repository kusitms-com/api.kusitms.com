package com.kusitms.website.domain.email.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import javax.persistence.*;
import java.time.LocalDateTime;

// 수신자별 발송 상태. 신청자 이메일이 삭제되면 주소가 남지 않도록 주소 대신 ID만 저장한다.
// 같은 기수의 메일은 한 사람에게 한 번만 보낸다. 동시 요청도 (cardinal, email_id) unique 제약으로 막는다.
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"cardinal", "email_id"}))
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EmailDelivery {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "email_delivery_id", nullable = false)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "email_send_id", nullable = false)
    private EmailSend emailSend;

    @Column(nullable = false)
    private Integer cardinal;

    // 삭제된 이메일도 이력은 남아야 하므로 외래 키를 걸지 않는다.
    @Column(name = "email_id", nullable = false)
    private Long emailId;

    @Column(nullable = false, unique = true)
    private String unsubscribeToken; // 메일에는 아직 수신거부 링크를 넣지 않는다.

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EmailDeliveryStatus status;

    @Column(nullable = false)
    private int attemptCount;

    @Column(nullable = false)
    private LocalDateTime nextAttemptAt;

    private LocalDateTime sentAt;
}
