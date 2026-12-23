package com.kusitms.website.domain.email.service;

import com.kusitms.website.domain.email.entity.Email;
import com.kusitms.website.domain.email.entity.EmailDelivery;
import com.kusitms.website.domain.email.entity.EmailDeliveryStatus;
import com.kusitms.website.domain.email.entity.EmailSend;
import com.kusitms.website.domain.email.repository.EmailDeliveryRepository;
import com.kusitms.website.domain.email.repository.EmailRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Optional;

// 대기 중인 메일을 한 통씩 보낸다. 상태를 DB에 두므로 발송 중 서버가 재시작돼도 남은 건을 이어서 보낸다.
@Slf4j
@Component
@RequiredArgsConstructor
public class EmailSendWorker {
    // 최초 1회 + 재시도 1회
    private static final int MAX_ATTEMPTS = 2;
    private static final int RETRY_DELAY_MINUTES = 10;

    private final EmailRepository emailRepository;
    private final EmailDeliveryRepository emailDeliveryRepository;
    private final MailService mailService;

    @Scheduled(fixedDelay = 10_000, initialDelayString = "${mail.worker-initial-delay-ms:10000}")
    public void sendDue() {
        sendDue(LocalDateTime.now());
    }

    void sendDue(LocalDateTime now) {
        emailDeliveryRepository.findAllDue(now).forEach(this::process);
    }

    // SMTP 통신 동안 DB 커넥션을 잡지 않도록 트랜잭션으로 묶지 않는다.
    private void process(EmailDelivery delivery) {
        Long id = delivery.getId();
        int attemptCount = delivery.getAttemptCount();
        // 마지막 시도 중 서버가 종료돼 결과를 알 수 없는 건은 중복 발송을 피하기 위해 실패로 마감한다.
        if (attemptCount >= MAX_ATTEMPTS) {
            emailDeliveryRepository.finish(id, EmailDeliveryStatus.FAILED, null);
            return;
        }
        if (emailDeliveryRepository.claim(id, attemptCount, LocalDateTime.now().plusMinutes(RETRY_DELAY_MINUTES)) == 0) {
            return;
        }
        Optional<Email> email = emailRepository.findById(delivery.getEmailId());
        if (email.isEmpty()) {
            emailDeliveryRepository.finish(id, EmailDeliveryStatus.SKIPPED, null);
            return;
        }

        try {
            EmailSend send = delivery.getEmailSend();
            mailService.sendRecruitEmail(email.get().getEmail(), send.getSubject(), send.getContent(),
                    send.getButtonText(), send.getButtonUrl(), delivery.getUnsubscribeToken());
        } catch (Exception e) {
            // 예외 메시지에 수신 주소가 포함될 수 있어 종류만 남긴다.
            log.error("모집 알림 메일 발송 실패: deliveryId={}, attempt={}, error={}",
                    id, attemptCount + 1, e.getClass().getSimpleName());
            if (attemptCount + 1 >= MAX_ATTEMPTS) {
                emailDeliveryRepository.finish(id, EmailDeliveryStatus.FAILED, null);
            }
            return;
        }
        emailDeliveryRepository.finish(id, EmailDeliveryStatus.SENT, LocalDateTime.now());
    }
}
