package com.kusitms.website.domain.admin.controller;

import com.kusitms.website.domain.email.dto.request.EmailDeleteRequest;
import com.kusitms.website.domain.email.dto.request.EmailSendRequest;
import com.kusitms.website.domain.email.dto.request.EmailTestSendRequest;
import com.kusitms.website.domain.email.dto.response.AdminEmailResponse;
import com.kusitms.website.domain.email.dto.response.EmailSendResponse;
import com.kusitms.website.domain.email.service.EmailSendService;
import com.kusitms.website.domain.email.service.EmailService;
import com.kusitms.website.global.auth.UserPrincipal;
import com.kusitms.website.global.common.BaseResponse;
import com.kusitms.website.global.docs.ApiErrorExamples;
import com.kusitms.website.global.docs.ApiErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/emails")
@PreAuthorize("hasRole('OWNER')")
@ApiResponses(value = {
        @ApiResponse(responseCode = "401", description = "토큰 없음/만료, 또는 비활성 회원",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class), examples = @ExampleObject(value = ApiErrorExamples.UNAUTHORIZED))),
        @ApiResponse(responseCode = "403", description = "OWNER가 아닌 회원",
                content = @Content(schema = @Schema(implementation = ApiErrorResponse.class), examples = @ExampleObject(value = ApiErrorExamples.FORBIDDEN)))
})
@Tag(name = "Admin Email", description = "모집 알림 이메일 관리 API (OWNER 전용). 응답은 camelCase")
public class AdminEmailController {
    private static final MediaType TEXT_CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

    private final EmailService emailService;
    private final EmailSendService emailSendService;

    @GetMapping
    @Operation(summary = "모집 알림 이메일 목록 조회", description = "수집된 이메일 전체를 최근 등록순으로 조회합니다.")
    @ApiResponse(responseCode = "200", description = "조회 성공")
    public ResponseEntity<BaseResponse<List<AdminEmailResponse>>> getEmails() {
        return ResponseEntity.ok(new BaseResponse<>(emailService.getEmails()));
    }

    @GetMapping(value = "/export", produces = "text/csv")
    @Operation(
            summary = "모집 알림 이메일 CSV 다운로드",
            description = "수집된 이메일 전체를 CSV 파일(`recruit-emails-yyyyMMdd.csv`)로 내려줍니다. "
                    + "열은 `email,created_at`이며 Excel에서 한글이 깨지지 않도록 UTF-8 BOM을 포함합니다.\n\n"
                    + "FE에서는 응답을 blob으로 받아 다운로드합니다. (Authorization 헤더가 필요하므로 a 태그 링크로는 받을 수 없습니다)"
    )
    @ApiResponse(responseCode = "200", description = "CSV 파일",
            content = @Content(mediaType = "text/csv", examples = @ExampleObject(value = "email,created_at\nkusitms@example.com,2026-11-08T14:30:00\n")))
    public ResponseEntity<byte[]> exportEmails() {
        String filename = "recruit-emails-" + LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE) + ".csv";
        return ResponseEntity.ok()
                .contentType(TEXT_CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .body(emailService.exportEmailsAsCsv());
    }

    @DeleteMapping("/{emailId}")
    @Operation(summary = "모집 알림 이메일 삭제", description = "수신 거부 요청 등으로 이메일을 삭제합니다. 삭제 후 같은 이메일로 다시 등록할 수 있습니다.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "삭제 성공 (data 없음)"),
            @ApiResponse(responseCode = "404", description = "존재하지 않는 이메일 ID",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class),
                            examples = @ExampleObject(value = "{\"code\":404,\"message\":\"존재하지 않는 이메일입니다.\"}")))
    })
    public ResponseEntity<BaseResponse<Void>> deleteEmail(@PathVariable Long emailId) {
        emailService.deleteEmail(emailId);
        return ResponseEntity.ok(new BaseResponse<>());
    }

    @DeleteMapping
    @Operation(summary = "모집 알림 이메일 일괄 삭제",
            description = "선택한 이메일을 한 번에 삭제합니다. 이미 삭제된 ID는 무시하고 성공으로 응답하며, 오류가 나면 하나도 삭제하지 않습니다.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "삭제 성공 (data 없음)"),
            @ApiResponse(responseCode = "400", description = "선택한 이메일 없음",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class),
                            examples = @ExampleObject(value = "{\"code\":400,\"message\":\"이메일을 1개 이상 선택해 주세요.\"}")))
    })
    public ResponseEntity<BaseResponse<Void>> deleteEmails(@RequestBody EmailDeleteRequest request) {
        emailService.deleteEmails(request.getEmailIds());
        return ResponseEntity.ok(new BaseResponse<>());
    }

    @PostMapping("/sends")
    @Operation(
            summary = "모집 알림 메일 발송",
            description = "선택한 신청자에게 메일을 한 통씩 발송합니다. **취소할 수 없으므로** 테스트 발송으로 먼저 확인하세요. 같은 기수의 메일은 한 사람에게 한 번만 가며, 이미 보낸 신청자는 자동으로 제외합니다.\n\n"
                    + "요청이 접수되면 바로 응답하고 발송은 백그라운드에서 진행합니다. 진행 상황은 `GET /admin/emails/sends/{sendId}`로 확인합니다. "
                    + "실패한 건은 10분 뒤 한 번 자동 재시도합니다."
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "발송 접수 (status는 SENDING)"),
            @ApiResponse(responseCode = "400", description = "입력값 오류, 발송할 신청자 없음, 동시 요청. message를 사용자에게 그대로 표시",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class), examples = {
                            @ExampleObject(name = "선택 없음", value = "{\"code\":400,\"message\":\"이메일을 1개 이상 선택해 주세요.\"}"),
                            @ExampleObject(name = "신청자 없음", value = "{\"code\":400,\"message\":\"발송할 신청자가 없습니다. 이미 발송했거나 삭제된 신청자입니다.\"}"),
                            @ExampleObject(name = "제목 오류", value = "{\"code\":400,\"message\":\"메일 제목은 줄바꿈 없이 1~200자로 입력해 주세요.\"}")
                    }))
    })
    public ResponseEntity<BaseResponse<EmailSendResponse>> sendEmails(
            @Parameter(hidden = true) @AuthenticationPrincipal UserPrincipal principal,
            @RequestBody EmailSendRequest request
    ) {
        return ResponseEntity.ok(new BaseResponse<>(emailSendService.send(request, principal.getPk())));
    }

    @PostMapping("/sends/test")
    @Operation(
            summary = "모집 알림 메일 테스트 발송",
            description = "입력한 주소 한 곳에만 실제와 같은 메일을 보냅니다. 제목 앞에 `[테스트]`가 붙고 발송 이력에 남지 않습니다. "
                    + "메일 서버 응답까지 기다리므로 몇 초 걸릴 수 있습니다. 테스트 메일의 수신거부 링크는 동작하지 않습니다."
    )
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "발송 성공 (data 없음)"),
            @ApiResponse(responseCode = "400", description = "입력값 오류 또는 발송 실패. message를 사용자에게 그대로 표시",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class),
                            examples = @ExampleObject(value = "{\"code\":400,\"message\":\"유효하지 않은 이메일 형식입니다.\"}")))
    })
    public ResponseEntity<BaseResponse<Void>> sendTestEmail(@RequestBody EmailTestSendRequest request) {
        emailSendService.sendTest(request);
        return ResponseEntity.ok(new BaseResponse<>());
    }

    @GetMapping("/sends")
    @Operation(summary = "모집 알림 메일 발송 이력 조회", description = "발송 이력과 결과 건수를 최근 발송순으로 조회합니다. 실패한 이메일 주소는 제공하지 않습니다.")
    @ApiResponse(responseCode = "200", description = "조회 성공")
    public ResponseEntity<BaseResponse<List<EmailSendResponse>>> getSends() {
        return ResponseEntity.ok(new BaseResponse<>(emailSendService.getSends()));
    }

    @GetMapping("/sends/{sendId}")
    @Operation(summary = "모집 알림 메일 발송 결과 조회", description = "발송 한 건의 결과 건수를 조회합니다. `status`가 `COMPLETED`가 될 때까지 주기적으로 호출해 진행 상황을 표시할 수 있습니다.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "조회 성공"),
            @ApiResponse(responseCode = "404", description = "존재하지 않는 발송 ID",
                    content = @Content(schema = @Schema(implementation = ApiErrorResponse.class),
                            examples = @ExampleObject(value = "{\"code\":404,\"message\":\"존재하지 않는 발송 이력입니다.\"}")))
    })
    public ResponseEntity<BaseResponse<EmailSendResponse>> getSend(@PathVariable Long sendId) {
        return ResponseEntity.ok(new BaseResponse<>(emailSendService.getSend(sendId)));
    }
}
