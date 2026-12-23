package com.kusitms.website.domain.email.controller;

import com.kusitms.website.domain.email.service.EmailSendService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;

// 메일의 수신거부 링크로 브라우저가 직접 여는 화면이라 BaseResponse 대신 HTML을 반환한다.
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/emails/unsubscribe")
@SecurityRequirements
@ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "HTML 안내 화면"),
        @ApiResponse(responseCode = "404", description = "유효하지 않은 링크 (HTML 안내 화면)")
})
@Tag(name = "Email", description = "모집 알림 이메일 API")
public class EmailUnsubscribeController {
    private static final MediaType HTML = new MediaType("text", "html", StandardCharsets.UTF_8);

    private final EmailSendService emailSendService;

    // 메일 보안 검사가 링크를 미리 열어도 수신거부되지 않도록 GET은 확인 화면만 보여준다.
    @GetMapping
    @Operation(summary = "수신거부 확인 화면", description = "메일의 수신거부 링크가 여는 HTML 화면입니다. FE 연동은 필요 없습니다.")
    public ResponseEntity<String> confirm(@RequestParam String token) {
        if (!emailSendService.isValidUnsubscribeToken(token)) {
            return invalidLink();
        }
        // action을 생략하면 토큰이 포함된 현재 주소로 전송된다.
        return page(HttpStatus.OK, "모집 알림 메일을 그만 받으시겠어요?",
                "수신거부하면 등록하신 이메일이 삭제됩니다.",
                "<form method='post'><button type='submit' style='padding:12px 32px;border:0;border-radius:8px;"
                        + "background:#4A3AFF;color:#fff;font-size:14px;font-weight:600;cursor:pointer;'>수신거부</button></form>");
    }

    @PostMapping
    @Operation(summary = "수신거부 처리", description = "이메일을 모집 알림 명단에서 삭제합니다. 확인 화면의 버튼과 메일 앱의 수신거부 버튼이 호출하며 FE 연동은 필요 없습니다.")
    public ResponseEntity<String> unsubscribe(@RequestParam String token) {
        if (!emailSendService.unsubscribe(token)) {
            return invalidLink();
        }
        return page(HttpStatus.OK, "수신거부가 완료되었습니다", "더 이상 모집 알림 메일을 보내지 않습니다.", "");
    }

    private ResponseEntity<String> invalidLink() {
        return page(HttpStatus.NOT_FOUND, "유효하지 않은 링크입니다", "메일에 있는 수신거부 링크를 다시 확인해 주세요.", "");
    }

    private ResponseEntity<String> page(HttpStatus status, String title, String body, String action) {
        return ResponseEntity.status(status).contentType(HTML).body(
                "<!DOCTYPE html><html lang='ko'><head><meta charset='UTF-8'>"
                        + "<meta name='viewport' content='width=device-width,initial-scale=1'><title>KUSITMS</title></head>"
                        + "<body style='margin:0;padding:80px 24px;text-align:center;color:#1a1a1a;"
                        + "font-family:-apple-system,BlinkMacSystemFont,Segoe UI,Roboto,sans-serif;'>"
                        + "<h1 style='font-size:22px;'>" + title + "</h1>"
                        + "<p style='margin:0 0 28px;font-size:15px;color:#555;'>" + body + "</p>"
                        + action + "</body></html>");
    }
}
