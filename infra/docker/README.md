# 운영 백엔드 배포

## 자동 배포

GitHub의 `production` Environment에 VM의 CPU 아키텍처에 맞는 `PROD_API_PLATFORM`을 설정하고 `PROD_WORKLOAD_IDENTITY_PROVIDER`와 `PROD_DEPLOY_SERVICE_ACCOUNT`를 등록한다.
GCP Workload Identity Provider가 Environment 기반 OIDC subject를 검사하면 백엔드 저장소의 `repo:tomo-project/backend:environment:production`을 허용하도록 구성한다.
같은 Environment의 `TOMO_ENV` Secret에 [운영 프로필](../../apps/api/src/main/resources/application-prod.yaml)의 DB 연결, OAuth, JWT 설정을 여러 줄의 `KEY=VALUE` 형식으로 등록하고 DB 신뢰 저장소는 컨테이너의 `/run/tomo` 아래 파일을 가리키도록 설정한다.

`main`에 머지한 커밋의 CI가 성공하면 **Prod CD**가 검증된 JAR로 운영 이미지를 빌드하고 `docker image save`로 Compose 설정과 함께 전송할 배포 파일을 만든다.
**Prod CD**는 배포 파일을 IAP로 운영 VM에 전달하고 `docker image load`로 불러온 이미지의 ID를 확인한 뒤 Compose를 갱신하며 내부 헬스체크가 통과하면 배포를 완료한다.
**Prod CD**는 `TOMO_ENV`를 SSH 표준 입력으로 전달하면서 운영 VM의 릴리스 디렉터리에 읽기·쓰기 권한이 배포 계정에만 있는 `api.env`를 생성한다.

GitHub Environment에 `PROD_VM_PROJECT`, `PROD_VM_ZONE`, `PROD_VM_NAME`을 추가하고 배포 서비스 계정에 운영 VM의 IAP 터널 및 OS Admin Login 권한을 부여한다.
배포 스크립트는 `sudo -n`으로 Docker를 실행하고 root 전용 Compose 환경 파일을 읽으면서 공개 서비스 이미지를 내려받는다.
수동 실행이 필요하면 `main`에서 **Prod CD**를 실행하고 실행 요약에서 배포 이미지 태그와 ID를 확인한다.

## VM 설정

운영 VM에서 저장소 구조를 유지하면서 `infra/docker`로 이동하고 `docker compose version`과 `uname -m`으로 Compose 설치 및 CPU 아키텍처를 확인한다.

- [환경 파일 예시](compose.env.example)를 `/etc/tomo/compose.env`로 복사하고 각 경로를 절대 경로로 지정하면서 Redis와 RabbitMQ 비밀번호를 채운다.
- `tomodoro.p-e.kr`의 A 레코드를 운영 VM에 연결하고 Certbot으로 발급한 `fullchain.pem`과 `privkey.pem`을 `TLS_DIR`에 배치한다.
- Certbot은 Nginx가 실행 중이면 `/var/www/tomo-acme`의 HTTP 챌린지로 인증서를 갱신하고 배포 훅에서 인증서 파일을 갱신한 뒤 Nginx를 다시 읽는다.
- Firebase를 사용하면 VM의 API 비밀 파일 디렉터리에 서비스 계정 JSON을 두고 `TOMO_ENV`에 `FIREBASE_PROJECT_ID=tomo-dev-961e1`과 `GOOGLE_APPLICATION_CREDENTIALS=/run/tomo/firebase-service-account.json`을 설정한다.
- `REDIS_AUTH_FILE`에 `requirepass`와 `REDIS_PASSWORD`와 같은 비밀번호를 기록하고 Redis 실행 계정에 읽기 권한을 부여한다.
- `TOMO_ENV`의 `MANAGEMENT_PROMETHEUS_PASSWORD`와 `METRICS_PASSWORD_FILE`의 값을 일치시키고 호스트의 비밀 파일에는 각 컨테이너 실행 계정에 필요한 읽기 권한을 부여한다.

## 서비스 설정과 보관 정책

| 대상 | 설정 |
| --- | --- |
| Nginx | HTTP를 HTTPS로 전환하고 WebSocket을 프록시하면서 Actuator 외부 접근을 차단 |
| Redis | AOF를 매초 동기화하고 256MB 메모리 정책에 도달하면 기존 키를 퇴출하지 않고 추가 쓰기를 제한 |
| RabbitMQ | 시작 메모리 경보 기준 512MiB와 디스크 여유 경보 기준 1GB를 적용하고 내부 Prometheus 엔드포인트 활성화 |
| Prometheus | 루프백에서 UI 접속을 받고 API·RabbitMQ·자체 지표를 30초마다 수집하며 15일 또는 2GB 기준 중 먼저 도달하는 쪽에 따라 오래된 블록을 정리 |
| Grafana | 루프백에서 인증된 접속을 받고 Prometheus 데이터 소스와 TOMO 운영 대시보드를 자동 구성 |
| 컨테이너 로그 | Nginx·API·Redis·RabbitMQ·Prometheus·Grafana의 stdout·stderr를 호스트 journald에서 최대 7일과 200MB 목표로 순환 |

첫 배포 전에 개발 서버와 같은 [journald 정책](../monitoring/journald/journald-tomo.conf)을 운영 VM에 적용하고 디스크 사용량을 확인한다.

```sh
sudo install -D -m 0644 infra/monitoring/journald/journald-tomo.conf /etc/systemd/journald.conf.d/tomo.conf
sudo systemctl restart systemd-journald
sudo journalctl --flush
sudo journalctl --disk-usage
```

journald의 200MB는 호스트 기본 저널 전체에 적용하는 목표값이며 오래된 파일부터 순환하면서 활성 파일은 다음 회전까지 남을 수 있다.
Prometheus는 시계열 데이터 보관 기준으로 블록을 정리하며 WAL과 정리 주기에 따라 순간 사용량이 2GB를 넘을 수 있다.
Grafana는 Prometheus에서 지표를 조회하면서 사용자·대시보드 설정은 영구 볼륨에 보관하고 Grafana 자체 로그는 호스트 저널에서 정리한다.

```sh
sudo journalctl CONTAINER_TAG=tomo-prod-api-1 --since today
sudo journalctl CONTAINER_TAG=tomo-prod-prometheus-1 --since today
sudo journalctl CONTAINER_TAG=tomo-prod-grafana-1 --since today
```

Redis·RabbitMQ 데이터와 Grafana 설정은 로그 보관 정책과 별개로 영구 볼륨에 유지하고 운영 백업 시 VM 외부에 보관한다.

## 백엔드 개발자 모니터링 접속

Grafana와 Prometheus는 VM의 `127.0.0.1:3000`과 `127.0.0.1:9090`에만 바인딩하고 VPC 방화벽과 Nginx에는 해당 포트나 프록시 경로를 추가하지 않는다.
운영 VM의 IAP 터널 및 SSH 접속 권한이 있는 백엔드 개발자는 로컬 터미널에서 아래 명령을 실행하고 접속 중에는 터미널을 열어 둔다.

```sh
gcloud compute ssh VM_NAME --project=PROJECT_ID --zone=ZONE --tunnel-through-iap -- -N -L 127.0.0.1:3000:127.0.0.1:3000 -L 127.0.0.1:9090:127.0.0.1:9090
```

- Grafana는 로컬 브라우저에서 `http://127.0.0.1:3000`을 열고 발급받은 Grafana 계정으로 로그인한다.
- Prometheus는 로컬 브라우저에서 `http://127.0.0.1:9090/targets`를 열고 수집 대상 상태를 확인한다.
- 로컬 포트가 사용 중이면 `-L`의 첫 번째 포트만 다른 번호로 바꾸고 그 번호로 접속한다.

운영 VM에서 `docker compose ps`를 실행해 3000과 9090이 모두 `127.0.0.1`에만 게시됐는지 확인하고 외부에서는 두 포트에 접속할 수 없는지 검증한다.

## 수동 배포 및 복구

수동 복구를 실행할 때는 대상 릴리스의 `infra/docker` 디렉터리로 이동하고 VM에 남아 있는 해당 릴리스의 이미지와 API 환경 파일을 지정한다.

```sh
export API_IMAGE="$(cat ../../image)"
export API_ENV_FILE="$(realpath ../../api.env)"
sudo --preserve-env=API_IMAGE,API_ENV_FILE docker compose --env-file /etc/tomo/compose.env -f compose.prod.yaml config --quiet
sudo --preserve-env=API_IMAGE,API_ENV_FILE docker compose --env-file /etc/tomo/compose.env -f compose.prod.yaml up -d --pull never
sudo --preserve-env=API_IMAGE,API_ENV_FILE docker compose --env-file /etc/tomo/compose.env -f compose.prod.yaml ps
```

## 배포 검증 및 복구

- Compose 컨테이너 상태와 API 로그에서 기동 및 Flyway 적용 결과를 확인하고 운영 도메인의 HTTPS API 응답과 의존 서비스 연결을 검증한다.
- 같은 Compose 명령에 `exec nginx wget -qO- http://api:8081/actuator/health`를 붙여 내부 헬스체크가 `UP`인지 확인한다.
- IAP SSH 로컬 포워딩으로 VM의 `127.0.0.1:3000`에 연결하고 Grafana Explore에서 Prometheus를 선택해 `up{job="tomo-api"}` 값이 1인지 확인한다.
- Grafana의 TOMO 운영 백엔드 대시보드에서 기본 현황, JVM 메모리·GC, HikariCP, HTTP 요청률·응답 시간, 로그 발생률 및 RabbitMQ 지표를 확인한다.
- 개별 로그 본문과 Request ID는 운영 VM의 journald에서 조회한다.
- Grafana Explore에서 `jvm_memory_used_bytes`로 JVM 메모리를 보고 `sum(rate(http_server_requests_seconds_count[5m]))`로 HTTP 요청률을 조회한다.
- 자동 배포의 헬스체크가 실패하면 직전 정상 릴리스의 이미지와 API 환경 파일로 복구하고 수동으로 이전 버전을 복구할 때는 DB 스키마 호환성을 확인한다.
