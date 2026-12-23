package com.kusitms.website.domain.email.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.util.StreamUtils;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

import javax.mail.MessagingException;
import javax.mail.internet.MimeMessage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Year;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class MailService {

    // resources/mail의 PNG. 메일 앱에서 SVG와 외부 이미지가 막힐 수 있어 메일에 직접 첨부한다.
    private static final List<String> TEMPLATE_IMAGES =
            List.of("logo", "mail", "instagram", "youtube", "github", "blog", "cafe", "linkedin");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\w+)}}");

    private final JavaMailSender mailSender;

    @Value("${mail.from-address:${spring.mail.username:}}")
    private String fromAddress;

    @Value("${mail.from-name:KUSITMS}")
    private String fromName;

    // 메일의 수신거부 링크에 쓰는 이 API 서버의 외부 주소
    @Value("${mail.api-base-url:}")
    private String apiBaseUrl;

    @Async
    public void sendApprovalEmail(String toEmail, String name) {
        sendMembershipEmail(toEmail, "[큐시즘] 회원가입이 승인되었습니다",
                name + "님, 안녕하세요.\n\n큐시즘 회원가입이 승인되었습니다.\n지금 바로 로그인하여 서비스를 이용하실 수 있습니다.",
                "로그인하기", "https://www.kusitms.com");
    }

    @Async
    public void sendRejectionEmail(String toEmail, String name) {
        sendMembershipEmail(toEmail, "[큐시즘] 회원가입 신청이 반려되었습니다",
                name + "님, 안녕하세요.\n\n큐시즘 회원가입 신청이 반려되었습니다.\n문의 사항이 있으시면 운영진에게 연락해 주세요.",
                null, null);
    }

    private void sendMembershipEmail(String toEmail, String subject, String content, String buttonText, String buttonUrl) {
        String notice = "본 메일은 큐시즘에서 발송한 자동 알림 메일입니다.";
        try {
            mailSender.send(createMessage(toEmail, subject, buildText(content, buttonText, buttonUrl, notice),
                    buildHtml("KUSITMS MEMBERSHIP", subject, content, buttonText, buttonUrl, notice)));
        } catch (Exception e) {
            log.error("이메일 발송 실패: {}", toEmail, e);
        }
    }

    public void validateUnsubscribeUrl() {
        if (!StringUtils.hasText(apiBaseUrl)) {
            throw new IllegalArgumentException("수신거부 링크 주소(API_BASE_URL)가 설정되지 않아 발송할 수 없습니다.");
        }
    }

    // 발송 결과를 기록해야 하므로 다른 메일과 달리 동기로 보내고 실패를 예외로 알린다.
    public void sendRecruitEmail(String toEmail, String subject, String content, String buttonText, String buttonUrl,
                                 String unsubscribeToken) throws MessagingException, IOException {
        String unsubscribeUrl = apiBaseUrl.trim().replaceAll("/+$", "") + "/api/emails/unsubscribe?token=" + unsubscribeToken;
        String notice = "홈페이지에서 모집 알림을 신청하신 분께 보내드리는 메일입니다.<br>더 이상 받고 싶지 않다면 <a href=\""
                + escape(unsubscribeUrl) + "\" style=\"color:#70737C;text-decoration:underline;\">수신거부</a>를 눌러 주세요.";
        MimeMessage mime = createMessage(toEmail, subject,
                buildText(content, buttonText, buttonUrl, "수신거부: " + unsubscribeUrl),
                buildHtml("KUSITMS RECRUITING", subject, content, buttonText, buttonUrl, notice));
        // 메일 앱의 수신거부 버튼 지원 (RFC 8058)
        mime.setHeader("List-Unsubscribe", "<" + unsubscribeUrl + ">");
        mime.setHeader("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
        mailSender.send(mime);
    }

    private MimeMessage createMessage(String toEmail, String subject, String text, String html)
            throws MessagingException, IOException {
        MimeMessage mime = mailSender.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(mime, MimeMessageHelper.MULTIPART_MODE_RELATED, "UTF-8");
        if (StringUtils.hasText(fromAddress)) {
            helper.setFrom(fromAddress, fromName);
        }
        helper.setTo(toEmail);
        helper.setSubject(subject);
        helper.setText(text, html);
        for (String image : TEMPLATE_IMAGES) {
            helper.addInline(image, new ClassPathResource("mail/" + image + ".png"));
        }
        return mime;
    }

    // noticeHtml은 이스케이프하지 않고 그대로 넣는다.
    private String buildHtml(String label, String subject, String content, String buttonText, String buttonUrl,
                             String noticeHtml) throws IOException {
        String button = buttonText == null ? "" : "<tr><td class=\"cell\" style=\"padding:32px 40px 0;\">"
                + "<a href=\"" + escape(buttonUrl) + "\" style=\"display:inline-block;padding:14px 32px;border-radius:999px;"
                + "background-color:#004BFE;font-size:16px;line-height:24px;font-weight:600;color:#FFFFFF;text-decoration:none;\">"
                + escape(buttonText) + "</a></td></tr>";
        Map<String, String> values = Map.of(
                "label", label,
                // 제목 앞의 [큐시즘] 같은 말머리는 받은 편지함용이라 본문 제목에서는 뺀다.
                "title", escape(subject.replaceFirst("^(\\[[^\\]]*]\\s*)+(?=\\S)", "")),
                "content", escape(content).replaceAll("\\R", "<br>"),
                "button", button,
                "notice", noticeHtml,
                "year", String.valueOf(Year.now().getValue()));
        String template = StreamUtils.copyToString(new ClassPathResource("mail/template.html").getInputStream(), StandardCharsets.UTF_8);
        // 본문에 {{...}}가 들어 있어도 다시 치환되지 않도록 한 번에 바꾼다.
        return PLACEHOLDER.matcher(template).replaceAll(match -> Matcher.quoteReplacement(values.get(match.group(1))));
    }

    // HTML을 표시하지 않는 메일 앱용 본문
    private String buildText(String content, String buttonText, String buttonUrl, String notice) {
        return content + (buttonText == null ? "" : "\n\n" + buttonText + ": " + buttonUrl) + "\n\n" + notice;
    }

    private String escape(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }
}
