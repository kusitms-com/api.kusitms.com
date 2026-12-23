package com.kusitms.website.domain.email.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;

import javax.mail.Session;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class MailServiceTest {
    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final MailService mailService = new MailService(mailSender);

    @BeforeEach
    void setUp() {
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        ReflectionTestUtils.setField(mailService, "fromAddress", "from@example.com");
        ReflectionTestUtils.setField(mailService, "fromName", "KUSITMS");
    }

    @Test
    @DisplayName("승인 메일은 공통 템플릿에 로그인 버튼을 넣고 수신거부는 넣지 않는다")
    void approval() throws Exception {
        mailService.sendApprovalEmail("a@example.com", "<b>홍길동</b>");

        MimeMessage message = sent();
        assertThat(message.getSubject()).isEqualTo("[큐시즘] 회원가입이 승인되었습니다");
        assertThat(((InternetAddress) message.getFrom()[0]).getPersonal()).isEqualTo("KUSITMS");
        assertThat(message.getHeader("List-Unsubscribe")).isNull();
        assertThat(part(message, 0)).contains("로그인하기: https://www.kusitms.com");
        assertThat(part(message, 1))
                .contains("KUSITMS MEMBERSHIP", ">회원가입이 승인되었습니다</h1>", "&lt;b&gt;홍길동&lt;/b&gt;님", "로그인하기", "학회정관")
                .doesNotContain("수신거부", "{{");
    }

    @Test
    @DisplayName("반려 메일은 공통 템플릿을 쓰고 버튼은 넣지 않는다")
    void rejection() throws Exception {
        mailService.sendRejectionEmail("a@example.com", "홍길동");

        assertThat(part(sent(), 1))
                .contains(">회원가입 신청이 반려되었습니다</h1>", "홍길동님", "운영진에게 연락해 주세요.", "학회정관")
                .doesNotContain("로그인하기", "수신거부", "{{");
    }

    @Test
    @DisplayName("승인 메일 발송에 실패해도 예외를 던지지 않는다")
    void failureIsLogged() {
        doThrow(new MailSendException("fail")).when(mailSender).send(any(MimeMessage.class));
        assertThatCode(() -> mailService.sendApprovalEmail("a@example.com", "홍길동")).doesNotThrowAnyException();
    }

    private MimeMessage sent() {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        return captor.getValue();
    }

    // 0: 텍스트 본문, 1: HTML 본문
    private String part(MimeMessage message, int index) throws Exception {
        message.saveChanges();
        MimeMultipart alternative = (MimeMultipart) ((MimeMultipart) message.getContent()).getBodyPart(0).getContent();
        return (String) alternative.getBodyPart(index).getContent();
    }
}
