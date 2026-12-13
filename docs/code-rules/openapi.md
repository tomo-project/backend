# OpenAPI & Scalar 문서 작성 규칙

이 문서는 TOMO 백엔드의 OpenAPI(`@Tag`, `@Operation`, `@RequestBody`, `@Parameter`, `@ApiResponses`, `@Schema`) 및 Scalar API Reference 문서의 공통 양식을 정의합니다. 모든 `*ApiDocs` 인터페이스, Request·Response DTO와 `OpenApiConfig`는 이 기준을 따릅니다.

## 공통 설정 (`OpenApiConfig`)

- `OpenApiConfig`의 `Info.description`에서 Base URL(`/api/v1`), 인증 토큰 종류(`Access Token`, `Signup Token`, `Refresh Token`), 공통 성공·오류 응답 봉투(`success`, `data`, `error`, `meta`), 시간 기준(ISO 8601 UTC)을 한 번만 정의합니다.
- Scalar 좌측 메뉴의 태그 순서와 설명은 `OpenApiConfig`의 `OpenAPI.tags(...)`에서 중앙 관리하며, 각 `*ApiDocs`의 `@Tag`는 동일한 이름과 설명을 사용합니다.

| 순서 | Tag Name | Description |
| --- | --- | --- |
| 1 | `Auth` | Google·Kakao 소셜 로그인, 토큰 재발급 및 로그아웃 API |
| 2 | `User` | 회원 계정, 프로필 및 알림·푸시 설정 API |
| 3 | `Category` | 공부 카테고리 관리 API |
| 4 | `Todo` | To-do 관리 API |
| 5 | `Calendar` | 캘린더 To-do 조회 API |
| 6 | `Focus Session` | 개인 집중 세션 관리 API |
| 7 | `Focus Record` | 집중 회고 관리 API |
| 8 | `Focus Statistics` | 기간별 집중 통계 조회 API |
| 9 | `Notification` | 알림 조회 및 읽음 처리 API |

## `*ApiDocs` 인터페이스 작성 양식

### `@Operation` 구조

- `summary`: API 역할을 드러내는 간결한 명사형 제목으로 작성합니다. 예: `카테고리 생성`, `활성 세션 조회`
- `description`: 도입 한 줄 요약 뒤에 아래 4개 섹션을 고정 순서로 작성합니다.
- 모든 설명 문단과 불릿 항목은 한 줄에 여러 종결어미(`~합니다. ~합니다.`)를 이어 쓰지 않고 자연스럽게 연결해 끝에만 `다.`로 마무리합니다.

```markdown
API의 핵심 역할을 한 문장으로 요약합니다.

### 요청 조건
- HTTP 메서드·경로, 필요한 인증 토큰 종류, Path·Query·Body 제약 등 스키마만으로 부족한 입력 규칙을 작성합니다.

### 처리 기준
- 소유권·권한, 상태 전이, 정렬·기간 경계, 중복·동시성, 저장 및 외부 연동 정책을 작성합니다.

### 응답 및 프론트 연동
- 성공 응답의 주요 필드, `data` 생략·빈 목록·`null` 처리 및 클라이언트 연동 시 주의사항을 작성합니다.

### 오류 코드
- `400 ERROR_CODE`: 발생 사유
- `401 ERROR_CODE`: 발생 사유
```

### `@RequestBody` · `@Parameter` 작성 규칙

- JSON 요청 본문(`*Request` DTO)을 받는 모든 API는 `@Operation(requestBody = @RequestBody(...))`에 `description`, `required`, `@Schema(implementation = ...)`와 1개 이상의 유효한 JSON `@ExampleObject`를 선언합니다.
- multipart 요청처럼 복합 파트를 받는 API는 각 파트의 `@Parameter`에 한국어 설명을 작성하고 `### 요청 조건`에 파트별 JSON 예시를 명시합니다.
- 모든 `@Parameter`(Path, Query, Header, RequestPart 등)는 `hidden = true`인 내부 인자를 제외하고 비어 있지 않은 `description`을 작성합니다.

### `@ApiResponses` 및 예시 JSON 기준

- 성공 응답은 `useReturnTypeSchema = true`를 선언해 실제 반환 DTO 스키마와 문서가 항상 일치하도록 유지합니다.
- 오류 응답은 `schema = @Schema(implementation = ErrorResponse.class)`를 선언하고, `@ExampleObject`의 `name`에는 커스텀 에러 코드(예: `INVALID_REQUEST`, `INVALID_ACCESS_TOKEN`)를 기재합니다.
- 모든 응답 예시 JSON의 `meta` 필드는 다음 형식으로 통일합니다.
  - `requestId`: `"req_01J9ABCDEF"`
  - `timestamp`: UTC ISO 8601 형식(예: `"2026-10-13T10:00:00Z"`)

## Request · Response DTO (`@Schema`) 작성 규칙

- `dto.request`·`dto.response` 패키지의 모든 공개 Request·Response DTO와 중첩 `record`에는 타입 수준 `@Schema(description = "...")`를 선언합니다.
- `@Schema(hidden = true)`가 아닌 모든 필드에는 `@Schema`로 다음 항목을 명시합니다.
  - `description`: 한국어 필드 설명(단위·허용 값·제약 포함). 부가 조건이 2개 이상이면 마침표(`. `)로 문장을 이어 쓰지 않고 첫 줄 요약 아래 글머리 기호(`- ...`)로 정리합니다.
  - `requiredMode`: `Schema.RequiredMode.REQUIRED` 또는 `Schema.RequiredMode.NOT_REQUIRED` 명시(`AUTO` 생략 금지)
  - `example`: 실제 계약에 맞는 예시 값(날짜·시각 필드는 UTC `Z` 형식, 예: `"2026-10-06T09:00:00Z"`, 컬렉션·중첩 객체 필드는 생략 가능)
  - `nullable = true`: `null`을 허용하거나 반환할 수 있는 필드에 명시

## 자동 검증

- `OpenApiDocsConventionTest`가 `com.tomo` 하위 모든 `*ApiDocs` 인터페이스와 Request·Response DTO를 검사해 태그 일치 여부, 필수 4개 섹션 순서, 문장 종결 중복(`다. ... 다.`), `@RequestBody`·`@Parameter` 문서화, DTO `@Schema`·`requiredMode`·UTC 예시, 응답 예시 JSON 형식과 UTC `timestamp` 규격을 검증합니다.
