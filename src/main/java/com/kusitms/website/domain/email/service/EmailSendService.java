package com.kusitms.website.domain.email.service;

import com.kusitms.website.domain.email.dto.request.EmailSendRequest;
import com.kusitms.website.domain.email.dto.request.EmailTestSendRequest;
import com.kusitms.website.domain.email.dto.response.EmailSendResponse;
import com.kusitms.website.domain.email.entity.Email;
import com.kusitms.website.domain.email.entity.EmailDelivery;
import com.kusitms.website.domain.email.entity.EmailDeliveryStatus;
import com.kusitms.website.domain.email.entity.EmailSend;
import com.kusitms.website.domain.email.repository.EmailDeliveryRepository;
import com.kusitms.website.domain.email.repository.EmailRepository;
import com.kusitms.website.domain.email.repository.EmailSendRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import javax.persistence.EntityNotFoundException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailSendService {
    private static final String NO_TARGET_MESSAGE = "발송할 신청자가 없습니다. 이미 발송했거나 삭제된 신청자입니다.";

    private final EmailRepository emailRepository;
    private final EmailSendRepository emailSendRepository;
    private final EmailDeliveryRepository emailDeliveryRepository;
    private final MailService mailService;

    // 수신자별 발송 건만 저장하고 바로 응답한다. 실제 발송은 EmailSendWorker가 처리한다.
    @Transactional
    public EmailSendResponse send(EmailSendRequest request, Long requestedBy) {
        if (request.getCardinal() == null || request.getCardinal() < 1) {
            throw new IllegalArgumentException("모집 기수를 올바르게 입력해 주세요.");
        }
        EmailService.validateEmailIds(request.getEmailIds());
        validateMail(request.getSubject(), request.getContent(), request.getButtonText(), request.getButtonUrl());
        mailService.validateUnsubscribeUrl();

        Set<Long> alreadySent = emailDeliveryRepository.findEmailIdsByCardinal(request.getCardinal());
        List<Email> emails = emailRepository.findAllById(new HashSet<>(request.getEmailIds())).stream()
                .filter(email -> !alreadySent.contains(email.getId()))
                .collect(Collectors.toList());
        if (emails.isEmpty()) {
            throw new IllegalArgumentException(NO_TARGET_MESSAGE);
        }

        LocalDateTime now = LocalDateTime.now();
        EmailSend send = emailSendRepository.save(EmailSend.builder()
                .cardinal(request.getCardinal())
                .subject(request.getSubject().trim())
                .content(request.getContent())
                .buttonText(trimToNull(request.getButtonText()))
                .buttonUrl(trimToNull(request.getButtonUrl()))
                .requestedBy(requestedBy)
                .createdAt(now)
                .build());
        try {
            emailDeliveryRepository.saveAllAndFlush(emails.stream()
                    .map(email -> EmailDelivery.builder()
                            .emailSend(send)
                            .cardinal(request.getCardinal())
                            .emailId(email.getId())
                            .unsubscribeToken(UUID.randomUUID().toString())
                            .status(EmailDeliveryStatus.PENDING)
                            .nextAttemptAt(now)
                            .build())
                    .collect(Collectors.toList()));
        } catch (DataIntegrityViolationException e) {
            // 같은 신청자에게 동시에 발송을 요청하면 (기수, 이메일) unique 제약에서 걸린다. 이 요청은 전체 취소된다.
            throw new IllegalArgumentException("이미 발송을 요청한 신청자가 있습니다. 발송 이력을 확인해 주세요.");
        }

        return EmailSendResponse.of(send, Map.of(EmailDeliveryStatus.PENDING, (long) emails.size()));
    }

    public void sendTest(EmailTestSendRequest request) {
        String to = EmailService.normalize(request.getTo());
        validateMail(request.getSubject(), request.getContent(), request.getButtonText(), request.getButtonUrl());
        mailService.validateUnsubscribeUrl();
        try {
            // 저장되지 않은 토큰이라 테스트 메일의 수신거부 링크는 실제로 처리되지 않는다.
            mailService.sendRecruitEmail(to, "[테스트] " + request.getSubject().trim(), request.getContent(),
                    trimToNull(request.getButtonText()), trimToNull(request.getButtonUrl()), "test");
        } catch (Exception e) {
            log.error("모집 알림 테스트 메일 발송 실패", e);
            throw new IllegalArgumentException("테스트 메일 발송에 실패했습니다. 받는 주소와 메일 서버 설정을 확인해 주세요.");
        }
    }

    @Transactional(readOnly = true)
    public List<EmailSendResponse> getSends() {
        return toResponses(emailSendRepository.findAllByOrderByIdDesc());
    }

    @Transactional(readOnly = true)
    public EmailSendResponse getSend(Long sendId) {
        EmailSend send = emailSendRepository.findById(sendId)
                .orElseThrow(() -> new EntityNotFoundException("존재하지 않는 발송 이력입니다."));
        return toResponses(List.of(send)).get(0);
    }

    @Transactional(readOnly = true)
    public boolean isValidUnsubscribeToken(String token) {
        return emailDeliveryRepository.findByUnsubscribeToken(token).isPresent();
    }

    // 이미 수신거부한 링크를 다시 눌러도 성공으로 처리한다. 토큰이 없으면 false를 반환한다.
    @Transactional
    public boolean unsubscribe(String token) {
        Optional<EmailDelivery> delivery = emailDeliveryRepository.findByUnsubscribeToken(token);
        delivery.ifPresent(d -> emailRepository.deleteByEmailIds(List.of(d.getEmailId())));
        return delivery.isPresent();
    }

    private List<EmailSendResponse> toResponses(List<EmailSend> sends) {
        if (sends.isEmpty()) {
            return List.of();
        }
        Map<Long, Map<EmailDeliveryStatus, Long>> counts = new HashMap<>();
        emailDeliveryRepository.countByStatus(sends.stream().map(EmailSend::getId).collect(Collectors.toList()))
                .forEach(row -> counts.computeIfAbsent(row.getSendId(), id -> new EnumMap<>(EmailDeliveryStatus.class))
                        .put(row.getStatus(), row.getCount()));
        return sends.stream()
                .map(send -> EmailSendResponse.of(send, counts.getOrDefault(send.getId(), Map.of())))
                .collect(Collectors.toList());
    }

    private void validateMail(String subject, String content, String buttonText, String buttonUrl) {
        if (!StringUtils.hasText(subject) || subject.trim().length() > 200 || subject.trim().matches("(?s).*[\\r\\n].*")) {
            throw new IllegalArgumentException("메일 제목은 줄바꿈 없이 1~200자로 입력해 주세요.");
        }
        if (!StringUtils.hasText(content) || content.length() > 10_000) {
            throw new IllegalArgumentException("메일 본문은 1~10,000자로 입력해 주세요.");
        }
        if (StringUtils.hasText(buttonText) != StringUtils.hasText(buttonUrl)) {
            throw new IllegalArgumentException("버튼 문구와 링크는 함께 입력해 주세요.");
        }
        if (StringUtils.hasText(buttonText)) {
            if (buttonText.trim().length() > 50) {
                throw new IllegalArgumentException("버튼 문구는 50자 이하로 입력해 주세요.");
            }
            if (buttonUrl.trim().length() > 2_000 || !buttonUrl.trim().matches("https?://\\S+")) {
                throw new IllegalArgumentException("버튼 링크는 http:// 또는 https://로 시작하는 주소여야 합니다.");
            }
        }
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
