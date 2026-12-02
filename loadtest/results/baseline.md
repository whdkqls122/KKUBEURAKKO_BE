# 부하 테스트 기준 측정 결과 (수정 전)

측정일: 2026-12-01 ~ 2026-12-02
관련 이슈: #28
측정 대상: main 브랜치 (#25 머지 이후, 쿠폰·ID 생성·커넥션 점유 수정 전)

## 1. 목적

서비스는 실제로 운영했지만 이 서비스를 통한 주문은 없어, 트래픽을 받았을 때의 처리 한계를 확인하지 못했다.
이 문서는 수정 전 상태의 기준선이다. 이후 수정 작업은 같은 시나리오·같은 조건으로 다시 측정해 이 문서와 비교한다.

- 실제 트래픽 대비 얼마나 여유가 있는지
- 어느 지점에서, 어떤 이유로 무너지는지
- 트래픽과 상관없이 동시 요청에서 정합성이 깨지는 곳이 있는지

## 2. 측정 환경

| 항목 | 값 |
|---|---|
| 앱 | Spring Boot 3.5.6, Java 17, 컨테이너 CPU 2개·메모리 2GB 제한 (운영 EC2 t3.small 기준), 힙 최대 1.5GB |
| 커넥션 풀 | HikariCP 기본값 (최대 10개, 대기 30초) |
| 웹 서버 | 내장 Tomcat 기본값 (작업 스레드 최대 200개) |
| DB·캐시 | MySQL 8.0, Redis (같은 Docker 네트워크) |
| PG | WireMock으로 PortOne 응답 대체, 결제 조회 응답 지연 300~500ms |
| 부하 생성 | k6, 같은 Docker 네트워크 안에서 실행 |
| 지표 | Micrometer → Prometheus(5초 간격) → Grafana |
| 측정 조건 | 측정마다 Redis 초기화와 앱 재시작으로 데이터·캐시를 초기 상태로 맞춤, 30초 워밍업은 판정에서 제외 |

## 3. 트래픽 가정

- 실제 기준 (점주 확인): 하루 주문 약 30~40건, 피크 시간대 약 20건
  - 피크를 1시간으로 보수적으로 잡아도 약 0.006건/s
- 조회 비율 가정: 주문 1건당 메뉴 조회 20건
- 목표 1 (load1): 주문 1건/s, 메뉴 조회 20건/s — 실제 피크의 약 180배
- 목표 2 (load2): 주문 5건/s, 메뉴 조회 100건/s — 매장 100곳 피크에 순간 몰림 10배를 가정
- 성공 기준: 메뉴 조회·장바구니 p95 500ms 이하, 주문 생성 p95 1000ms 이하 (PG mock 지연 포함), 에러율 1% 미만

## 4. 시나리오

| 스크립트 | 내용 |
|---|---|
| `order-flow.js` | 고객(메뉴 조회 / 장바구니 → 주문)과 관리자(웹소켓 알림 수신, 5초마다 대기 주문 조회·수락)를 동시에 실행 |
| `consistency.js` | 같은 사용자의 쿠폰 동시 발급, 같은 결제 ID 동시 주문, 서로 다른 사용자의 장바구니 동시 담기 |

stress는 주문 1 → 2 → 5 → 10 → 20 → 30건/s로 단계마다 30초 증가 후 2분 유지했다.

## 5. 결과

### 5.1 load1·load2

| 항목 | load1 (1건/s) | load2 (5건/s) |
|---|---|---|
| 메뉴 조회 p95 | 6.46ms | 5.23ms |
| 장바구니 담기 p95 | 16.44ms | 15.36ms |
| 주문 생성 p95 | 521.72ms | 518.38ms |
| 관리자 주문 조회 p95 | 21.8ms | 39.64ms |
| 측정 시나리오 실패 | 0건 | 0건 |
| 생성된 주문 / 새 주문 알림 | 332 / 332 | 1,532 / 1,532 |
| CPU (측정 구간) | 약 5% | 약 20% |
| Hikari Active 평균 / 최대 | 0.96 / 1 | 2.04 / 4 |
| Hikari Pending / Timeout | 0 / 0 | 0 / 0 |
| 커넥션 1회 사용 시간 | 약 100ms | 약 105ms |

| 지표 | load1 | load2 |
|---|---|---|
| CPU | ![load1 CPU](images/load1-cpu.png) | ![load2 CPU](images/load2-cpu.png) |
| HikariCP | ![load1 Hikari](images/load1-hikari.png) | ![load2 Hikari](images/load2-hikari.png) |
| HTTP | ![load1 HTTP](images/load1-http.png) | ![load2 HTTP](images/load2-http.png) |

- 두 목표 모두 성공 기준을 통과했다. 주문이 5배가 돼도 응답 시간은 거의 같았다.
- 주문 생성 응답 시간의 대부분은 PG mock 지연(평균 400ms)이고, 서버 처리는 약 30~50ms다.
- 주문이 5배가 되자 Hikari Active 평균이 약 1에서 2.04로 늘었다. 6장 F3의 근거다.
- 관리자 주문 조회는 조회 시점에 쌓인 대기 주문이 많을수록(5건 → 25건) 느려졌다. 주문마다 주소·전화번호를 복호화하기 때문이다.
- 그래프 범례의 `GET [400] /v1/cart` 등은 측정 시작 전 앱 준비를 확인하던 요청이다.

### 5.2 stress

| 시각 | 단계 | 상태 |
|---|---|---|
| ~15:23:17 | 10건/s까지 | 정상. 주문 응답 약 450ms, CPU 약 50% |
| 15:23:17 ~ 15:23:47 | 10 → 20건/s 증가 | 메뉴 조회 초당 약 400건 |
| 15:23:50 무렵 | 20건/s 근처 | Hikari Active 10 / Pending 135, CPU 100%, 스레드 약 220개, 응답 시간 급등 |
| 15:24 ~ 끝 | 20 → 30건/s | 앱이 지표 요청에도 응답하지 못해 수집 중단, 주문 거의 처리 못 함 |

![stress CPU](images/stress-cpu.png)
![stress Hikari](images/stress-hikari.png)
![stress HTTP](images/stress-http.png)
![stress Threads](images/stress-threads.png)
![stress GC](images/stress-gc.png)

| 항목 | 값 |
|---|---|
| 처리 한계 | 10건/s 안정, 20건/s 진입 직후 붕괴 |
| 주문 요청 / 성공 / 실패 | 2,842 / 2,801 / 41 |
| 메뉴 조회 p95 | 32.58초 (실패 0%) |
| 장바구니 담기 p95 | 57.72초 (장바구니 조회·담기 약 21% 실패) |
| 커넥션 대기 타임아웃 | 1,614건 (로그 `Connection is not available` 1,868줄) |
| ID 생성용 추가 커넥션 실패 | 로그 `isolated JDBC connection` 20줄 |
| GC | Minor GC만 발생, 멈춤 최대 30.8ms |
| 부하 종료 후 | 스스로 회복 (`/actuator/health` UP) |

- `dropped_iterations` 74,673건: 응답이 30~60초씩 걸리면서 k6의 가상 사용자가 바닥나, 20·30건/s 단계에서는 계획한 부하를 다 보내지 못했다. 붕괴 이후 수치는 계획 부하보다 낮은 상태의 값이다.
- GC와 메모리는 원인이 아니다. Old Gen 증가는 처리되지 못한 요청이 쌓인 결과다.
- HTTP 그래프의 툴팁은 10건/s 단계(15:22:30)의 API별 초당 요청 수다.

### 5.3 정합성

**쿠폰 동시 발급** (사용자 100명 × 같은 쿠폰 발급 동시 5건)

| 회차 | 발급 (정상 100) | 초과 발급 | 중복 사용자 | 최대 장수 | 응답 시간 평균 |
|---|---|---|---|---|---|
| 1 | 134 | 34 | 25명 | - | 4.45초 |
| 2 | 131 | 31 | 23명 | 4장 | 5.19초 |
| 3 | 115 | 15 | 14명 | 3장 | 4.41초 |

**같은 결제 ID 동시 주문** (사용자 8명 × 같은 결제 ID 동시 5건): 사용자당 주문 1건만 생성, 나머지 32건은 `400 이미 처리 중이거나 사용된 결제입니다.`로 거절. 사용자 100명 규모는 아래 F2 때문에 측정하지 못했다.

**서로 다른 사용자의 장바구니 동시 담기** (사용자 100명 × 1건): 9건 성공(모두 약 31초), 91건 500 실패.

## 6. 발견 사항

### F1. 쿠폰 중복 발급
- 근거: 5.3 쿠폰 결과. 3회 모두 재현, 사용자의 14~25%가 2장 이상 받음. 오류 없이 조용히 발급됨.
- 원인: 이미 발급했는지 조회하는 시점과 발급하는 시점 사이에 같은 사용자의 다른 요청이 끼어든다.
- 추가: 쿠폰 1개 행에 락이 몰려 발급 응답이 4~5초까지 늘어남.
- 후속: 리팩토링 문서 20번

### F2. ID 생성 전략(`AUTO`)으로 인한 커넥션 풀 교착
- 근거: 서로 다른 사용자 100명 동시 장바구니 담기에서 91% 실패, 성공한 요청도 약 31초. 로그에 `unable to obtain isolated JDBC connection`.
- 원인: 8개 엔티티(`Cart`, `CartItem`, `CartItemOption`, `OrderItems`, `OrderItemsOptions`, `Payments`, `FailedTask`, `Sales`)가 테이블 기반 시퀀스를 쓴다. ID 묶음이 떨어지면 트랜잭션 커넥션과 별도로 커넥션을 하나 더 빌리는데, 동시 요청이 10개 이상이면 모두 커넥션을 쥔 채 기다려 30초 동안 풀이 멈춘다.
- 후속: `IDENTITY`로 통일, 운영 DB의 PK·`*_seq` 테이블 마이그레이션

### F3. PG 응답을 기다리는 동안 커넥션 점유
- 근거: Hikari Active 평균이 주문 속도 × 주문 응답 시간과 일치 (load1 약 1, load2 2.04 ≈ 5건/s × 0.43초). 커넥션 1회 사용 시간 약 100ms.
- 원인 추정: `open-in-view` 기본값(true)으로, 주문 요청이 결제 확인 전에 DB를 쓰면 응답이 끝날 때까지 커넥션을 놓지 않는다. #14에서 외부 API 호출을 트랜잭션 밖으로 뺐지만 커넥션 점유 시간은 줄지 않았을 가능성이 있다.
- 영향: 커넥션 10개 기준 약 23건/s에서 풀이 가득 차고, stress에서는 그보다 낮은 20건/s 진입 시점에 붕괴했다.
- 후속: PR3의 #14 전후 비교에서 확인한 뒤 수정

### F4. 커넥션 병목이 서비스 전체로 번짐
- 근거: stress에서 대부분 Redis 캐시로 응답하는 메뉴 조회도 p95 32.58초. 스레드 약 220개.
- 원인: 커넥션을 기다리는 주문·장바구니 요청이 Tomcat 작업 스레드를 모두 차지해, DB를 쓰지 않는 요청도 스레드를 받지 못했다.
- 후속: F2·F3 수정 후 재측정. 필요하면 커넥션 대기 시간 단축 등으로 빨리 실패시키는 방안 검토

### F5. 결제 처리 기록 전에 실패한 주문은 취소 대상에 남지 않음
- 근거: stress 주문 실패 41건 중 10건은 결제 처리 기록이 남아 취소·환불까지 완료됐지만, 31건은 기록 없이 실패했다 (`payment_attempt` 2,811건 = 완료 2,801 + 취소 요청 10).
- 영향: 실제 서비스라면 PortOne 결제는 끝났는데 주문도 없고 자동 취소 대상도 아닌 결제가 31건 생긴다. 방치 감지 스케줄러도 기록이 있는 결제만 확인한다.
- 후속: PortOne 웹훅 또는 결제 목록과 주문의 주기적 대조 등 검토

### 정상 동작 확인
- 결제 확인 후 주문 저장에 실패한 10건은 모두 취소 기록 → 환불 작업 성공 (#14, #25)
- 붕괴 중에도 커밋된 주문의 웹소켓 알림 누락 0건 (2,801 / 2,801)
- 같은 결제 ID 동시 주문은 사용자당 1건만 생성
- 부하가 끝난 뒤 앱이 스스로 회복

## 7. 운영 환경과의 차이

- t3.small은 CPU 크레딧 방식이라, 기준 사용률(vCPU당 20%)을 넘는 부하가 이어지면 크레딧 소진 후 성능이 제한된다. 로컬에는 이 제한이 없어 실제 한계는 더 낮을 수 있다.
- DB·Redis·PG mock이 같은 Docker 네트워크에 있어 네트워크 지연이 거의 없다.
- 운영의 Nginx·OS 등이 쓰는 메모리와 CPU가 빠져 있다.
- k6가 같은 Docker 자원을 일부 사용한다.
- PG 응답은 실제 PortOne이 아니라 300~500ms 고정 범위의 mock이다.

## 8. 재현 방법

```powershell
# 환경 실행 (최초 1회 또는 앱 코드 변경 시 bootJar 후 --build)
docker compose -f loadtest/docker-compose.yml up -d

# 측정마다 초기화
docker compose -f loadtest/docker-compose.yml exec redis redis-cli FLUSHALL
docker compose -f loadtest/docker-compose.yml restart app

# 주문 흐름 (PROFILE: load1, load2, stress)
docker run --rm -i --network kkubeurakko-loadtest_default -v "${PWD}/loadtest:/loadtest" grafana/k6 run --quiet -e BASE_URL=http://app:8080 -e PROFILE=load1 --summary-export /loadtest/results/baseline-load1.json /loadtest/k6/order-flow.js

# 정합성 (TARGET: coupon, payment, cart)
docker run --rm -i --network kkubeurakko-loadtest_default -v "${PWD}/loadtest:/loadtest" grafana/k6 run --quiet -e BASE_URL=http://app:8080 -e TARGET=coupon /loadtest/k6/consistency.js
```

## 9. 원본 데이터

- k6 요약: `baseline-load1.json`, `baseline-load2.json`, `baseline-stress.json`
- Grafana 캡처: `images/` (측정별 CPU·HikariCP·HTTP, stress는 Threads·GC 추가)