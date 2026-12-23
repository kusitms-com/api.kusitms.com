# 모집 알림 메일 발송 API

회장단(OWNER)이 어드민의 모집 알림 메일 화면(`/recruit-email`)에서 신청자를 골라 메일을 보내고, 결과를 건수로 조회하는 API입니다. `makers-admin-fe` main(2026-12-22)의 명단 화면을 기준으로 맞췄으며, 발송·결과 화면은 아직 없습니다. 상세 스키마는 Swagger(`/api-docs`)의 **Admin Email**을 참고하세요.

## 1. API 목록

| Method | Path | 권한 | 설명 |
|---|---|---|---|
| `GET` | `/admin/emails` | OWNER | 신청자 명단 (기존) |
| `DELETE` | `/admin/emails` | OWNER | 선택한 신청자 일괄 삭제 |
| `DELETE` | `/admin/emails/{emailId}` | OWNER | 한 건 삭제 (기존) |
| `POST` | `/admin/emails/sends/test` | OWNER | 테스트 발송 (한 주소) |
| `POST` | `/admin/emails/sends` | OWNER | 선택한 신청자에게 발송 |
| `GET` | `/admin/emails/sends` | OWNER | 발송 이력 목록 (최근순) |
| `GET` | `/admin/emails/sends/{sendId}` | OWNER | 발송 결과 조회 |
| `GET`, `POST` | `/api/emails/unsubscribe?token=` | 공개 | 메일 속 수신거부 링크 화면. **FE 연동 불필요** |

- 어드민 API는 `Authorization: Bearer {accessToken}` 헤더가 필요합니다.
- 응답은 `{ "code", "message", "data" }` 형식이고 필드는 camelCase입니다.
- **변경**: `/admin/emails/**` 전체가 MANAGER 이상에서 **OWNER 전용**으로 바뀌었습니다. MANAGER는 403을 받습니다.
- 목록이 비면 `data`가 생략될 수 있으므로 `data ?? []`로 받습니다.

## 2. 화면 연동 순서

1. 명단에서 체크한 신청자의 ID와 기수, 제목, 본문, 버튼(선택)을 준비합니다.
2. `POST /admin/emails/sends/test`로 받은 메일을 확인합니다.
3. 발송은 **취소할 수 없으므로** 확인창을 띄운 뒤 `POST /admin/emails/sends`를 호출합니다. 요청 중에는 버튼을 비활성화합니다.
4. 응답의 `data.id`로 `GET /admin/emails/sends/{sendId}`를 10초 정도 간격으로 호출하고, `status`가 `COMPLETED`이면 멈춥니다. 실패 건이 있으면 재시도 때문에 10분 이상 `SENDING`일 수 있습니다.

## 3. 발송

```http
POST /admin/emails/sends
Content-Type: application/json

{
  "cardinal": 35,
  "emailIds": [3, 2, 1],
  "subject": "[큐시즘] 35기 모집이 시작되었습니다",
  "content": "안녕하세요, 큐시즘입니다.\n35기 모집이 시작되었습니다.",
  "buttonText": "지원하기",
  "buttonUrl": "https://www.kusitms.com/recruit"
}
```

| 필드 | 타입 | 필수 | 규칙 |
|---|---|---|---|
| `cardinal` | number | O | 모집 기수. 같은 기수의 메일은 한 사람에게 한 번만 발송 |
| `emailIds` | number[] | O | 체크한 신청자 ID, 1개 이상. 이미 이 기수 메일을 보냈거나 삭제된 ID는 자동 제외 |
| `subject` | string | O | 1~200자, 줄바꿈 불가. 메일 상단의 큰 제목으로도 표시하며, 이때 `[큐시즘]` 같은 맨 앞 말머리는 뺌 |
| `content` | string | O | 1~10,000자 일반 텍스트. 줄바꿈은 유지되고 HTML 태그는 문자 그대로 표시 |
| `buttonText` | string | - | 50자 이하. `buttonUrl`과 함께 보내거나 둘 다 생략 |
| `buttonUrl` | string | - | `http://` 또는 `https://`, 2,000자 이하 |

요청이 접수되면 바로 아래 형식으로 응답하고, 발송은 최대 10초 안에 백그라운드에서 시작합니다. 이력 목록은 이 객체의 배열, 결과 조회는 이 객체 하나를 `data`로 반환합니다.

```json
{
  "code": 200,
  "message": "요청 성공",
  "data": {
    "id": 1,
    "cardinal": 35,
    "subject": "[큐시즘] 35기 모집이 시작되었습니다",
    "content": "안녕하세요, 큐시즘입니다.\n35기 모집이 시작되었습니다.",
    "buttonText": "지원하기",
    "buttonUrl": "https://www.kusitms.com/recruit",
    "status": "SENDING",
    "totalCount": 3,
    "successCount": 0,
    "failedCount": 0,
    "skippedCount": 0,
    "pendingCount": 3,
    "createdAt": "2027-01-02T12:00:00"
  }
}
```

| 필드 | 의미 |
|---|---|
| `status` | `SENDING`: 발송 중 또는 재시도 대기, `COMPLETED`: 모두 처리됨 |
| `totalCount` | 실제 발송 대상 = 성공 + 최종 실패 + 제외 + 대기. 자동 제외된 ID는 빠지므로 체크한 수보다 작을 수 있음 |
| `successCount` | 메일 서버가 발송을 받아준 수 |
| `failedCount` | 재시도까지 실패한 수. 실패한 주소는 제공하지 않음 |
| `skippedCount` | 발송 전에 수신거부하거나 삭제되어 보내지 않은 수 |
| `pendingCount` | 발송 대기 및 재시도 대기 수 |

## 4. 테스트 발송

`POST /admin/emails/sends/test`에 `cardinal`, `emailIds` 대신 `to`(받을 주소)를 보냅니다. 나머지 필드는 발송과 같습니다. 제목 앞에 `[테스트]`가 붙고 이력에 남지 않으며, 성공하면 `data` 없이 200을 반환합니다. 메일 서버 응답까지 기다리므로 몇 초 걸릴 수 있습니다. 테스트 메일의 수신거부 링크는 동작하지 않습니다.

## 5. 일괄 삭제

```http
DELETE /admin/emails
Content-Type: application/json

{ "emailIds": [3, 2] }
```

- 성공하면 `data` 없이 200입니다. 이미 삭제된 ID는 무시합니다.
- 전부 삭제되거나 하나도 삭제되지 않으므로 일부 실패 처리가 필요 없습니다. 지금 화면의 건별 `DELETE` 반복 호출도 계속 동작합니다.

## 6. 에러

400의 `message`는 사용자에게 그대로 표시할 수 있습니다.

| HTTP | message | 상황 |
|---|---|---|
| 400 | 이메일을 1개 이상 선택해 주세요. | `emailIds` 누락 또는 빈 배열 (발송, 일괄 삭제) |
| 400 | 발송할 신청자가 없습니다. 이미 발송했거나 삭제된 신청자입니다. | 제외하고 남은 대상이 없음 (버튼 중복 클릭 포함) |
| 400 | 이미 발송을 요청한 신청자가 있습니다. 발송 이력을 확인해 주세요. | 같은 신청자에게 동시에 발송 요청 |
| 400 | 모집 기수를 올바르게 입력해 주세요. | 기수 누락 |
| 400 | 메일 제목은 줄바꿈 없이 1~200자로 입력해 주세요. | 제목 오류 |
| 400 | 메일 본문은 1~10,000자로 입력해 주세요. | 본문 오류 |
| 400 | 버튼 문구와 링크는 함께 입력해 주세요. | 버튼 한쪽만 입력 |
| 400 | 버튼 문구는 50자 이하로 입력해 주세요. | 버튼 문구 오류 |
| 400 | 버튼 링크는 http:// 또는 https://로 시작하는 주소여야 합니다. | 버튼 링크 오류 |
| 400 | 유효하지 않은 이메일 형식입니다. | 테스트 발송 주소 오류 |
| 400 | 테스트 메일 발송에 실패했습니다. 받는 주소와 메일 서버 설정을 확인해 주세요. | 테스트 발송 실패 |
| 400 | 수신거부 링크 주소(API_BASE_URL)가 설정되지 않아 발송할 수 없습니다. | 서버 설정 누락 |
| 401 / 403 | - | 로그인 필요 / OWNER 아님 |
| 404 | 존재하지 않는 발송 이력입니다. | 없는 `sendId` |

## 7. 동작 규칙

- 같은 기수로 여러 번 나눠 보낼 수 있습니다. 나중에 신청한 사람을 전체 선택으로 다시 보내도 이미 보낸 사람은 제외됩니다. 최종 실패한 사람도 다시 보내지 않습니다.
- 실패한 건만 10분 뒤 한 번 자동 재시도합니다.
- 발송 상태를 DB에 저장하므로 발송 중 서버가 재시작돼도 남은 건을 이어서 보냅니다. 발송 직후 상태 저장 전에 종료되면 그 한 건은 중복 발송될 수 있습니다.
- 수신거부하면 신청 이메일을 삭제합니다. 발송 이력에는 주소를 저장하지 않으므로 삭제 후에는 건수만 남습니다. 다시 신청하면 다음 발송 대상에 포함됩니다.
- 메일의 수신거부 링크를 열면 확인 화면이 나오고, 버튼을 눌러야 처리됩니다. 메일 앱이 제공하는 수신거부 버튼도 지원합니다.
- SMTP로 보내므로 나중에 되돌아온 메일(반송)은 집계되지 않고 성공으로 남습니다.

## 8. 서버 설정

| 환경 변수 | 필수 | 설명 |
|---|---|---|
| `API_BASE_URL` | O | API 서버의 외부 주소 (예: `https://{API 도메인}`). 없으면 발송이 거부됨 |
| `MAIL_USERNAME`, `MAIL_PASSWORD` | O | 메일을 보내는 계정과 비밀번호 (기존 승인 메일과 공용). 코드에 고정된 주소는 없음. Gmail이면 일반 비밀번호가 아닌 앱 비밀번호 사용 |
| `MAIL_FROM_ADDRESS` | - | 발신 주소. 기본값은 `MAIL_USERNAME`. Gmail은 해당 계정에 등록된 주소만 쓸 수 있음 |
| `MAIL_FROM_NAME` | - | 발신자명. 기본값 `KUSITMS` |

`ddl-auto=update`로 `email_send`, `email_delivery` 테이블이 자동 생성됩니다.

## 9. 메일 디자인

`src/main/resources/mail/template.html`이 템플릿이고, 같은 폴더의 PNG를 메일에 직접 첨부합니다. 제목, 본문, 버튼은 발송 요청 값으로 채웁니다. 푸터(로고, 학회정관, 저작권, 채널 7개)는 홈페이지 푸터와 같은 링크와 툴팁을 씁니다. 툴팁은 PC 웹 메일에서 마우스를 올렸을 때만 보이며, 메일 앱에 따라 표시되지 않을 수 있습니다. 학회정관 PDF 주소가 바뀌면 템플릿도 함께 수정합니다. 회원가입 승인·반려 메일도 같은 템플릿을 쓰며, 문구는 `MailService`에 있습니다.
