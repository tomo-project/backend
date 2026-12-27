# k6 부하 테스트 가이드

TOMO 백엔드 주요 API의 응답 지연(p95/p99), 에러율, 처리량(RPS)을 측정하기 위한 `k6` 스크립트입니다.

## 구성

- `common.js`: 공통 설정(`BASE_URL`, `ACCESS_TOKEN`, `PERIOD`, `DATE`), 인증 헤더, 응답 검증 헬퍼
- `smoke.js`: 소수 VU(1–5명)로 스크립트와 인증 토큰 정상 동작을 확인하는 스모크 테스트
- `load.js`: 목표 동시 사용자 수(50명 / 100명)를 일정 시간 유지하는 부하 테스트
- `stress.js`: 단계적으로 VU를 100 → 200 → 300 → 500명까지 증가시켜 임계치와 병목 구간을 확인하는 스트레스 테스트
- `spike.js`: 단시간 급증 트래픽(50 → 300 → 50 VU) 이후 복구 여부를 확인하는 스파이크 테스트
- `soak.js`: 100 VU를 45분 유지하며 메모리 누수·커넥션 풀 고갈 여부를 확인하는 소크 테스트

## 대상 엔드포인트

- `GET /api/v1/users/me`
- `GET /api/v1/category`
- `GET /api/v1/todos?page=0&size=20`
- `GET /api/v1/focus-sessions/sessionList?period=WEEK&page=0&size=20`
- `GET /api/v1/statistics/focus?period=WEEK`
- `GET /api/v1/notifications?page=0&size=20`

## 성능 목표 기준 (초기 Load Test 권장)

- p95 응답 시간: `500ms 이하`
- p99 응답 시간: `1,000ms 이하`
- 예상하지 않은 요청 실패율: `1% 미만`
- CPU / 메모리 사용률: `지속적으로 80% 미만`
- HikariCP / Redis / RabbitMQ: 커넥션 풀 고갈, 메모리 고갈, 지속적인 메시지 적체 없음

## 사전 준비

1. `k6` 설치
   - Windows: `winget install --id GrafanaLabs.k6 --source winget`
   - macOS: `brew install k6`
2. 테스트 계정 Access Token 준비
   - 로컬에서는 아래 숨김 입력을 사용하고, CI에서는 비밀 저장소에서 `ACCESS_TOKEN` 환경변수를 주입합니다.
   - 모든 VU가 한 테스트 계정을 공유하므로 결과에는 해당 계정의 데이터 접근 패턴이 반영됩니다.
3. 테스트 대상 확인
   - 기본 대상은 `https://tomo.p-e.kr`입니다. 로컬은 `-e ALLOW_LOCAL_HTTP=true -e BASE_URL=http://localhost:8080`으로 명시적으로 허용하고 로컬 테스트 계정의 토큰을 사용합니다.

## 실행 예시 (PowerShell)

```powershell
$token = Read-Host '테스트 계정 Access Token' -AsSecureString
$env:ACCESS_TOKEN = [pscredential]::new('k6', $token).GetNetworkCredential().Password
$token.Dispose()

# 아래 명령 중 실행할 시나리오를 선택합니다.

# 1. Smoke Test (1 VU, 2분)
k6 run -e DURATION=2m scripts/k6/smoke.js

# 2. Load Test (50 VU / 10분)
k6 run -e TARGET_VUS=50 -e HOLD=10m scripts/k6/load.js

# 3. Load Test (100 VU / 15분)
k6 run -e TARGET_VUS=100 -e HOLD=15m scripts/k6/load.js

# 4. Stress Test (100 -> 200 -> 300 -> 500 VU, 단계마다 1분 증가 후 5분 유지)
k6 run scripts/k6/stress.js

# 5. Spike Test (50 -> 300 -> 50 VU)
k6 run scripts/k6/spike.js

# 6. Soak Test (100 VU, 45분 유지, 총 49분)
k6 run scripts/k6/soak.js

# 결과를 JSON으로 저장
k6 run --summary-export=k6-summary.json scripts/k6/load.js

# 실행 종료 후 토큰 제거
Remove-Item Env:ACCESS_TOKEN
```

## 모니터링 지표 & 주의 사항

- 개발 서버 실행 중 `/actuator/prometheus`를 통해 JVM 메모리/GC, HikariCP 커넥션 풀 사용량, HTTP 지연 지표를 함께 확인합니다.
- Redis(메모리·키 제거), RabbitMQ(큐 적재량·발행/소비량), Outbox·스케줄러 동작 로그를 함께 확인합니다.
- 공용 개발 DB에 과도한 부하가 걸리지 않도록 Smoke → Load → Stress 순서로 점진적으로 실행하고, 중대한 오류나 리소스 포화가 발생하면 즉시 중단합니다.
- 실행 직전에 발급한 테스트 계정 토큰을 사용합니다. 실행 시간을 늘릴 때는 준비, 부하 증가·감소, 진행 중 요청 종료까지 토큰 유효 시간이 남는지 확인합니다.
- 현재 개발 환경(Aiven MySQL/Redis) 결과와 GCP 운영 후보 환경(Cloud SQL·개별 VM)의 성능은 다를 수 있으므로 환경 전환 시 재검증이 필요합니다.
