package com.kusitms.website.domain.email.service;

import com.jayway.jsonpath.JsonPath;
import com.kusitms.website.domain.email.dto.request.EmailSendRequest;
import com.kusitms.website.domain.email.entity.Email;
import com.kusitms.website.domain.email.entity.EmailDelivery;
import com.kusitms.website.domain.email.entity.EmailDeliveryStatus;
import com.kusitms.website.domain.email.repository.EmailDeliveryRepository;
import com.kusitms.website.domain.email.repository.EmailRepository;
import com.kusitms.website.domain.email.repository.EmailSendRepository;
import com.kusitms.website.domain.user.entity.Member;
import com.kusitms.website.domain.user.entity.MemberAuthority;
import com.kusitms.website.domain.user.entity.MemberRole;
import com.kusitms.website.domain.user.entity.MemberStatus;
import com.kusitms.website.domain.user.repository.MemberRepository;
import com.kusitms.website.global.auth.jwt.JwtTokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.mail.Session;
import javax.mail.internet.MimeBodyPart;
import javax.mail.internet.MimeMessage;
import javax.mail.internet.MimeMultipart;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class EmailSendApiTest {
    private static final String BODY = "{\"cardinal\":35,\"emailIds\":%s,\"subject\":\"35기 모집\",\"content\":\"안녕하세요\\n<b>큐시즘</b>\","
            + "\"buttonText\":\"지원하기\",\"buttonUrl\":\"https://www.kusitms.com/recruit?a=1&b=2\"}";

    @Autowired MockMvc mockMvc;
    @Autowired EmailRepository emailRepository;
    @Autowired EmailSendRepository emailSendRepository;
    @Autowired EmailDeliveryRepository emailDeliveryRepository;
    @Autowired MemberRepository memberRepository;
    @Autowired JwtTokenProvider jwtTokenProvider;
    @Autowired EmailSendService emailSendService;
    @Autowired EmailSendWorker worker;
    @Autowired MailService mailService;
    @MockBean JavaMailSender mailSender;

    @BeforeEach
    void setUp() {
        when(mailSender.createMimeMessage()).thenAnswer(i -> new MimeMessage(Session.getInstance(new Properties())));
    }

    @Test
    @DisplayName("비로그인 401, 학회원과 MANAGER 403")
    void authorization() throws Exception {
        Member member = saveMember("yb", MemberAuthority.MEMBER);
        Member manager = saveMember("manager", MemberAuthority.MANAGER);
        for (String path : List.of("/admin/emails/sends", "/admin/emails/sends/test")) {
            mockMvc.perform(json(post(path), BODY)).andExpect(status().isUnauthorized());
            mockMvc.perform(auth(json(post(path), BODY), member)).andExpect(status().isForbidden());
            mockMvc.perform(auth(json(post(path), BODY), manager)).andExpect(status().isForbidden());
        }
        mockMvc.perform(auth(get("/admin/emails/sends"), member)).andExpect(status().isForbidden());
        mockMvc.perform(auth(get("/admin/emails/sends/1"), member)).andExpect(status().isForbidden());
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    @DisplayName("신청자마다 한 통씩 보내고 결과를 건수로 조회한다")
    void sendToEachApplicant() throws Exception {
        Member owner = saveMember("owner", MemberAuthority.OWNER);
        saveEmail("a@example.com");
        saveEmail("b@example.com");

        int id = send(owner);
        assertResult(owner, id, "SENDING", 2, 0, 0, 0, 2);

        worker.sendDue(now());

        List<MimeMessage> messages = sentMessages(2);
        assertThat(messages).extracting(m -> m.getAllRecipients().length).containsOnly(1);
        assertThat(messages).extracting(m -> m.getAllRecipients()[0].toString())
                .containsExactly("a@example.com", "b@example.com");
        assertThat(messages.get(0).getSubject()).isEqualTo("35기 모집");

        String token = delivery(0).getUnsubscribeToken();
        String url = "https://api.example.com/api/emails/unsubscribe?token=" + token;
        MimeMessage message = messages.get(0);
        message.saveChanges();
        MimeMultipart root = (MimeMultipart) message.getContent();
        MimeMultipart alternative = (MimeMultipart) root.getBodyPart(0).getContent();
        assertThat((String) alternative.getBodyPart(0).getContent()).contains("안녕하세요\n<b>큐시즘</b>", "수신거부: " + url);
        String html = (String) alternative.getBodyPart(1).getContent();
        // 본문에서 참조하는 이미지가 모두 첨부되고, 치환되지 않은 자리가 없어야 한다.
        Set<String> images = new HashSet<>();
        for (int i = 1; i < root.getCount(); i++) {
            images.add(((MimeBodyPart) root.getBodyPart(i)).getContentID().replaceAll("[<>]", ""));
        }
        Set<String> references = Pattern.compile("cid:(\\w+)").matcher(html).results()
                .map(match -> match.group(1)).collect(Collectors.toSet());
        assertThat(references).hasSize(8).isEqualTo(images);
        assertThat(html).doesNotContain("{{");
        assertThat(html).contains("안녕하세요<br>&lt;b&gt;큐시즘&lt;/b&gt;", "recruit?a=1&amp;b=2\"", url);
        assertThat(messages.get(0).getHeader("List-Unsubscribe")).containsExactly("<" + url + ">");

        assertResult(owner, id, "COMPLETED", 2, 2, 0, 0, 0);
        mockMvc.perform(auth(get("/admin/emails/sends"), owner))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].successCount").value(2));

        // 완료된 건은 다시 보내지 않는다.
        worker.sendDue(now().plusDays(1));
        verify(mailSender, times(2)).send(any(MimeMessage.class));
    }

    @Test
    @DisplayName("실패한 건만 10분 뒤 한 번 재시도하고, 또 실패하면 최종 실패로 끝낸다")
    void retryOnce() throws Exception {
        Member owner = saveMember("owner", MemberAuthority.OWNER);
        saveEmail("ok@example.com");
        saveEmail("bad@example.com");
        doAnswer(i -> {
            MimeMessage message = i.getArgument(0);
            if (message.getAllRecipients()[0].toString().startsWith("bad")) {
                throw new MailSendException("fail");
            }
            return null;
        }).when(mailSender).send(any(MimeMessage.class));

        int id = send(owner);
        worker.sendDue(now());
        assertResult(owner, id, "SENDING", 2, 1, 0, 0, 1);

        worker.sendDue(now().plusMinutes(9));
        verify(mailSender, times(2)).send(any(MimeMessage.class));

        worker.sendDue(now().plusMinutes(11));
        verify(mailSender, times(3)).send(any(MimeMessage.class));
        assertResult(owner, id, "COMPLETED", 2, 1, 1, 0, 0);

        worker.sendDue(now().plusDays(1));
        verify(mailSender, times(3)).send(any(MimeMessage.class));
    }

    @Test
    @DisplayName("재시도에 성공하면 성공으로 집계한다")
    void retrySucceeds() throws Exception {
        Member owner = saveMember("owner", MemberAuthority.OWNER);
        saveEmail("a@example.com");
        doThrow(new MailSendException("fail")).doNothing().when(mailSender).send(any(MimeMessage.class));

        int id = send(owner);
        worker.sendDue(now());
        worker.sendDue(now().plusMinutes(11));
        assertResult(owner, id, "COMPLETED", 1, 1, 0, 0, 0);
    }

    @Test
    @DisplayName("마지막 시도 중 서버가 종료된 건은 다시 보내지 않고 실패로 마감한다")
    void interruptedLastAttempt() throws Exception {
        Member owner = saveMember("owner", MemberAuthority.OWNER);
        saveEmail("a@example.com");
        int id = send(owner);
        Long deliveryId = delivery(0).getId();
        assertThat(emailDeliveryRepository.claim(deliveryId, 0, now())).isEqualTo(1);
        assertThat(emailDeliveryRepository.claim(deliveryId, 0, now())).isZero();
        assertThat(emailDeliveryRepository.claim(deliveryId, 1, now())).isEqualTo(1);

        worker.sendDue(now());
        verify(mailSender, never()).send(any(MimeMessage.class));
        assertResult(owner, id, "COMPLETED", 1, 0, 1, 0, 0);
    }

    @Test
    @DisplayName("선택한 신청자에게만 보내고, 같은 기수로 다시 보내면 이미 보낸 사람은 제외한다")
    void sendToSelectedOncePerCardinal() throws Exception {
        Member owner = saveMember("owner", MemberAuthority.OWNER);
        Long first = saveEmail("a@example.com").getId();
        send(owner, first);
        worker.sendDue(now());
        assertThat(sentMessages(1).get(0).getAllRecipients()[0].toString()).isEqualTo("a@example.com");

        mockMvc.perform(auth(json(post("/admin/emails/sends"), String.format(BODY, List.of(first, 999999))), owner))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("발송할 신청자가 없습니다. 이미 발송했거나 삭제된 신청자입니다."));

        Long second = saveEmail("b@example.com").getId();
        int id = send(owner, first, second, second);
        assertResult(owner, id, "SENDING", 1, 0, 0, 0, 1);
        worker.sendDue(now());
        assertThat(sentMessages(2).get(1).getAllRecipients()[0].toString()).isEqualTo("b@example.com");

        // 다음 기수에는 다시 보낼 수 있다.
        mockMvc.perform(auth(json(post("/admin/emails/sends"),
                        String.format(BODY, List.of(first, second)).replace("35,", "36,")), owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalCount").value(2));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("발송 요청이 동시에 들어와도 한 번만 접수된다")
    void concurrentRequests() throws Exception {
        Email email = saveEmail("concurrent@example.com");
        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            CyclicBarrier barrier = new CyclicBarrier(4);
            Callable<Boolean> request = () -> {
                barrier.await();
                try {
                    emailSendService.send(new EmailSendRequest(99, List.of(email.getId()), "제목", "본문", null, null), 1L);
                    return true;
                } catch (IllegalArgumentException e) {
                    return false;
                }
            };
            int accepted = 0;
            for (Future<Boolean> result : executor.invokeAll(List.of(request, request, request, request))) {
                if (result.get()) {
                    accepted++;
                }
            }
            assertThat(accepted).isEqualTo(1);
            assertThat(emailDeliveryRepository.count()).isEqualTo(1);
            assertThat(emailSendRepository.count()).isEqualTo(1);
        } finally {
            executor.shutdown();
            emailDeliveryRepository.deleteAll();
            emailSendRepository.deleteAll();
            emailRepository.delete(email);
        }
    }

    @Test
    @DisplayName("입력값이 잘못되면 400")
    void validation() throws Exception {
        Member owner = saveMember("owner", MemberAuthority.OWNER);
        saveEmail("a@example.com");
        String[][] cases = {
                {"{\"cardinal\":35,\"subject\":\"a\",\"content\":\"b\"}", "이메일을 1개 이상 선택해 주세요."},
                {"{\"cardinal\":35,\"emailIds\":[],\"subject\":\"a\",\"content\":\"b\"}", "이메일을 1개 이상 선택해 주세요."},
                {"{\"subject\":\"a\",\"content\":\"b\"}", "모집 기수를 올바르게 입력해 주세요."},
                {"{\"cardinal\":35,\"emailIds\":[1],\"subject\":\"a\\nBcc: x@example.com\",\"content\":\"b\"}", "메일 제목은 줄바꿈 없이 1~200자로 입력해 주세요."},
                {"{\"cardinal\":35,\"emailIds\":[1],\"subject\":\"a\",\"content\":\" \"}", "메일 본문은 1~10,000자로 입력해 주세요."},
                {"{\"cardinal\":35,\"emailIds\":[1],\"subject\":\"a\",\"content\":\"b\",\"buttonText\":\"c\"}", "버튼 문구와 링크는 함께 입력해 주세요."},
                {"{\"cardinal\":35,\"emailIds\":[1],\"subject\":\"a\",\"content\":\"b\",\"buttonText\":\"c\",\"buttonUrl\":\"javascript:alert(1)\"}",
                        "버튼 링크는 http:// 또는 https://로 시작하는 주소여야 합니다."},
        };
        for (String[] c : cases) {
            mockMvc.perform(auth(json(post("/admin/emails/sends"), c[0]), owner))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(c[1]));
        }
        mockMvc.perform(auth(get("/admin/emails/sends/999999"), owner)).andExpect(status().isNotFound());
        assertThat(emailSendRepository.count()).isZero();
    }

    @Test
    @DisplayName("API 외부 주소가 없으면 수신거부 링크를 만들 수 없으므로 발송을 막는다")
    void requireApiBaseUrl() throws Exception {
        Member owner = saveMember("owner", MemberAuthority.OWNER);
        saveEmail("a@example.com");
        Object original = ReflectionTestUtils.getField(mailService, "apiBaseUrl");
        ReflectionTestUtils.setField(mailService, "apiBaseUrl", "");
        try {
            mockMvc.perform(auth(json(post("/admin/emails/sends"), String.format(BODY, "[1]")), owner))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value(containsString("API_BASE_URL")));
        } finally {
            ReflectionTestUtils.setField(mailService, "apiBaseUrl", original);
        }
    }

    @Test
    @DisplayName("테스트 발송은 입력한 주소로만 보내고 이력을 남기지 않으며, 실패하면 400")
    void testSend() throws Exception {
        Member owner = saveMember("owner", MemberAuthority.OWNER);
        saveEmail("a@example.com");
        String body = "{\"to\":\" Team@Example.com \",\"subject\":\"35기 모집\",\"content\":\"본문\"}";

        mockMvc.perform(auth(json(post("/admin/emails/sends/test"), body), owner)).andExpect(status().isOk());
        MimeMessage message = sentMessages(1).get(0);
        assertThat(message.getAllRecipients()[0].toString()).isEqualTo("team@example.com");
        assertThat(message.getSubject()).isEqualTo("[테스트] 35기 모집");
        assertThat(emailSendRepository.count()).isZero();

        doThrow(new MailSendException("fail")).when(mailSender).send(any(MimeMessage.class));
        mockMvc.perform(auth(json(post("/admin/emails/sends/test"), body), owner)).andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("수신거부: GET은 확인 화면만 보여주고 POST에서 삭제하며, 반복해도 성공하고 다시 등록할 수 있다")
    void unsubscribe() throws Exception {
        Member owner = saveMember("owner", MemberAuthority.OWNER);
        saveEmail("bye@example.com");
        int id = send(owner);
        worker.sendDue(now());
        String token = delivery(0).getUnsubscribeToken();

        mockMvc.perform(get("/api/emails/unsubscribe").param("token", token))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(containsString("<form method='post'>")));
        assertThat(emailRepository.count()).isEqualTo(1);

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/emails/unsubscribe?token=" + token)
                            .contentType(MediaType.APPLICATION_FORM_URLENCODED).content("List-Unsubscribe=One-Click"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("수신거부가 완료되었습니다")));
        }
        assertThat(emailRepository.count()).isZero();
        assertResult(owner, id, "COMPLETED", 1, 1, 0, 0, 0);

        mockMvc.perform(json(post("/api/emails"), "{\"email\":\"bye@example.com\"}")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("없는 토큰은 404")
    void invalidToken() throws Exception {
        mockMvc.perform(get("/api/emails/unsubscribe").param("token", "test")).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/emails/unsubscribe").param("token", "test")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("발송 전에 수신거부하면 보내지 않고 제외로 집계한다")
    void skipUnsubscribedBeforeSending() throws Exception {
        Member owner = saveMember("owner", MemberAuthority.OWNER);
        saveEmail("bye@example.com");
        int id = send(owner);
        emailSendService.unsubscribe(delivery(0).getUnsubscribeToken());

        worker.sendDue(now());
        verify(mailSender, never()).send(any(MimeMessage.class));
        assertThat(delivery(0).getStatus()).isEqualTo(EmailDeliveryStatus.SKIPPED);
        assertResult(owner, id, "COMPLETED", 1, 0, 0, 1, 0);
    }

    private LocalDateTime now() {
        return LocalDateTime.now().plusSeconds(1);
    }

    // emailIds를 생략하면 등록된 전체를 선택한다.
    private int send(Member owner, Long... emailIds) throws Exception {
        List<Long> ids = emailIds.length > 0 ? List.of(emailIds)
                : emailRepository.findAll().stream().map(Email::getId).collect(Collectors.toList());
        String response = mockMvc.perform(auth(json(post("/admin/emails/sends"), String.format(BODY, ids)), owner))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private void assertResult(Member owner, int id, String status, int total, int success, int failed, int skipped, int pending) throws Exception {
        ResultActions result = mockMvc.perform(auth(get("/admin/emails/sends/" + id), owner));
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(status))
                .andExpect(jsonPath("$.data.totalCount").value(total))
                .andExpect(jsonPath("$.data.successCount").value(success))
                .andExpect(jsonPath("$.data.failedCount").value(failed))
                .andExpect(jsonPath("$.data.skippedCount").value(skipped))
                .andExpect(jsonPath("$.data.pendingCount").value(pending));
    }

    private List<MimeMessage> sentMessages(int count) {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender, times(count)).send(captor.capture());
        return captor.getAllValues();
    }

    private EmailDelivery delivery(int index) {
        return emailDeliveryRepository.findAll().get(index);
    }

    private Email saveEmail(String email) {
        return emailRepository.saveAndFlush(Email.builder().email(email).build());
    }

    private Member saveMember(String id, MemberAuthority authority) {
        Member saved = Member.builder()
                .id(id)
                .password("password")
                .name(id)
                .cardinal(34)
                .status(MemberStatus.APPROVED)
                .role(MemberRole.YB)
                .build();
        saved.updateAuthority(authority);
        return memberRepository.saveAndFlush(saved);
    }

    private MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder request, Member member) {
        return request.header("Authorization", "Bearer " + jwtTokenProvider.makeJwtToken(member.getUserId()));
    }
}
