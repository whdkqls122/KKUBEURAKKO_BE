# 부하 테스트 개선 전후 비교

측정일: 2026-12-11 ~ 2026-12-13
관련 이슈: #28
기준 문서: [baseline.md](baseline.md)
측정 대상
- 개선 전: `loadtest-baseline` 태그 (기준선과 같은 코드)
- 개선 후: main (#33 쿠폰, #31 IDENTITY, #35 결제 대조, #37 OSIV, #39 알림 리스너 반영) + 메뉴 캐시 켬/끔 설정

## 1. 목적

기준선(baseline.md)에서 찾은 문제(F1~F5)를 고친 뒤, 같은 시나리오·같은 조건으로 다시 측정해 효과를 확인한다.

- 처리 한계가 어디까지 올라갔는지, 단계별 실제 처리량(TPS)으로 비교
- 무너지는 원인이 커넥션 풀에서 무엇으로 바뀌었는지
- 정합성 문제가 사라졌는지
- 메뉴 캐시가 한계 구간에서 얼마나 도움이 되는지

## 2. 측정 방법

측정 환경, 트래픽 가정, 시나리오, 성공 기준은 baseline.md 2~4장과 같다.

- stress는 PC 상태 차이를 줄이려고 개선 전과 개선 후를 같은 날(2026-12-13) 연달아 측정했다. 개선 전은 `loadtest-baseline` 태그로 이미지를 다시 빌드해 측정했다.
- 메뉴 캐시는 `SPRING_CACHE_TYPE=none`으로 끈다. 운영 설정에는 값이 없어 그대로 켜져 있다.
- 단계별 TPS는 Prometheus에서 각 단계의 2분 유지 구간 평균으로 계산했다 (8장).
- load2는 #39 반영 전(#37까지 반영, 2026-12-11)에 측정했다. 이 부하에서는 알림 리스너가 겹치지 않아(Hikari Active 최대 1) #39의 영향이 없다.

## 3. 요약

| 항목 | 개선 전 | 개선 후 |
|---|---|---|
| 20건/s 단계 처리량 (전체 / 주문) | 48.8 / 0 TPS | **280.5 / 10 TPS** |
| stress 처리된 주문 | 2,951건 | **5,848건** |
| stress 주문 시나리오 HTTP 요청 실패 (장바구니 조회·담기·주문) | 1,634 / 10,435건 (15.65%) | **17 / 17,502건 (0.09%)** |
| stress 커넥션 대기 시간 초과 | 1,807건 | **0건** |
| 붕괴 직전 먼저 찬 자원 | 커넥션 풀 (Active 10, Pending 124, CPU 약 53%) | CPU (100%, Active 최대 7, Pending 0) |
| 커넥션 1회 사용 시간 | 약 100~200ms | 수 ms |
| 쿠폰 중복 발급 | 발급 115~134장 (정상 100) | **100장, 중복 0명** |
| 장바구니 동시 담기 (100명) | 9건 성공 | **100건 성공** |
| 같은 결제 ID 동시 주문 (100명) | 측정 불가 (F2) | **100명 모두 1건 성공, 5xx 0건** |

- 무너지기 시작하는 목표 부하(20건/s)는 같지만, 원인이 커넥션 풀에서 CPU로 바뀌었다. 무너지는 중에도 주문을 처리하고, 요청 실패가 거의 없다.
- 실제 피크(약 0.006건/s) 대비 안정 구간(10건/s, 전체 240 TPS)은 여전히 1,600배 이상 여유가 있다.

## 4. 결과

### 4.1 load2 (주문 5건/s)

| 항목 | 기준선 | 개선 후 (캐시 켬) | 개선 후 (캐시 끔) |
|---|---|---|---|
| 메뉴 조회 p95 | 5.23ms | 4.23ms | 5.44ms |
| 장바구니 담기 p95 | 15.36ms | 21.92ms | 11.45ms |
| 주문 생성 p95 | 518.38ms | 529.73ms | 515.64ms |
| 관리자 주문 조회 p95 | 39.64ms | 25.23ms | 32.46ms |
| 측정 시나리오 실패 | 0건 | 0건 | 0건 |
| 생성된 주문 / 새 주문 알림 | 1,532 / 1,532 | 1,532 / 1,532 | 1,531 / 1,531 |
| CPU 평균 / 최대 | 약 20% | 21% / 43% | 26% / 63% |
| Hikari Active 평균 / 최대 | 2.04 / 4 | 0.60 / 1 | 0.08 / 1 |
| Hikari Pending / Timeout | 0 / 0 | 0 / 0 | 0 / 0 |
| 커넥션 1회 사용 시간 | 약 105ms | 수 ms | 수 ms |

| 지표 | 개선 후 (캐시 켬) | 개선 후 (캐시 끔) |
|---|---|---|
| CPU | ![after load2 CPU](images/after-load2-cpu.png) | ![cache-off load2 CPU](images/cache-off-load2-cpu.png) |
| HikariCP | ![after load2 Hikari](images/after-load2-hikari.png) | ![cache-off load2 Hikari](images/cache-off-load2-hikari.png) |
| HTTP | ![after load2 HTTP](images/after-load2-http.png) | ![cache-off load2 HTTP](images/cache-off-load2-http.png) |

- 같은 부하에서 커넥션을 쥐는 양이 약 3분의 1로 줄었다 (Active 평균 2.04 → 0.60). OSIV를 꺼서 PG 응답(300~500ms)을 기다리는 동안 커넥션을 반납하기 때문이다 (F3, #37).
- 주문 생성 응답 시간은 거의 그대로다. 대부분 PG mock 지연이다.
- 장바구니 담기가 측정마다 10~20ms 사이에서 흔들리는 것은 IDENTITY 전환(#31)으로 INSERT를 저장 시점에 바로 실행하는 비용과 측정 편차가 섞인 결과로 본다. 모두 성공 기준(500ms)보다 충분히 낮다.
- Hikari Active는 5초마다 순간값을 찍는다. 커넥션 1회 사용이 수 ms라 순간에 걸리는 일이 드물어, 캐시 켬·끔의 Active 차이는 비교에 쓰지 않는다.
- load2 수준에서는 캐시를 꺼도 응답 시간 차이가 1ms 안팎이다. 캐시 효과는 4.3의 한계 구간에서 드러난다.

### 4.2 stress: 단계별 처리량

| 목표 주문/s | 개선 전 (전체 / 주문 / 메뉴) | 개선 후 캐시 켬 | 개선 후 캐시 끔 |
|---|---|---|---|
| 1 | 24.2 / 1 / 20 | 24.2 / 1 / 20 | 24.2 / 1 / 20 |
| 2 | 48.2 / 2 / 40 | 48.2 / 2 / 40 | 48.2 / 2 / 40 |
| 5 | 120.2 / 5 / 100 | 120.2 / 5 / 100 | 120.2 / 5 / 100 |
| 10 | 240.2 / 10 / 200 | 240.2 / 10 / 200 | 240.2 / 10 / 200 |
| 20 | **48.8 / 0 / 48.8** | **280.5 / 10 / 240.6** | 143.1 / 4.3 / 128.5 |
| 30 | 수집 안 됨 | 수집 안 됨 | 수집 안 됨 |

- 10건/s까지는 세 경우 모두 목표만큼 처리한다.
- 20건/s 단계에서 개선 전은 주문을 한 건도 완료하지 못하고 전체 처리량이 49 TPS로 떨어졌다. 개선 후는 주문 10 TPS, 전체 280 TPS를 유지했다.
- 30건/s 단계는 세 경우 모두 앱이 지표 수집 요청에도 응답하지 못해 값이 없다.

### 4.3 stress: 개선 전 vs 개선 후

| 항목 | 개선 전 | 개선 후 (캐시 켬) | 개선 후 (캐시 끔) |
|---|---|---|---|
| 붕괴 시작 (20건/s 단계 진입 후 주문 VU 소진까지) | 52초 | 2분 3초 | 1분 26초 |
| 처리된 주문 | 2,951건 | 5,848건 | 5,574건 |
| 주문 시나리오 HTTP 요청 실패 (장바구니 조회·담기·주문) | 1,634 / 10,435건 (15.65%) | 17 / 17,502건 (0.09%) | 9 / 16,656건 (0.05%) |
| 장바구니 조회 / 담기 / 주문 요청 실패 | 869 / 755 / 10건 | 0 / 0 / 17건 | 0 / 0 / 9건 |
| 메뉴 조회 p95 | 29.69초 | 17.12초 | 17.39초 |
| 장바구니 담기 p95 | 55.23초 | 16.59초 | 16.99초 |
| 커넥션 대기 시간 초과 | 1,807건 | 0건 | 0건 |
| 붕괴 직전 Hikari Active / Pending | 10 / 최대 124 | 최대 7 / 0 | 최대 7 / 0 |
| 붕괴 직전 CPU | 약 53% | 100% | 100% |
| GC 횟수 평균 / 최대, 멈춤 최대 | 1.5 / 5, 21ms | 1.2 / 3.4, 28ms | 2.7 / 9.0, 58ms |
| 알림 리스너 실패 | 해당 없음 | 0건 | 0건 |

| 지표 | 개선 전 | 개선 후 (캐시 켬) | 개선 후 (캐시 끔) |
|---|---|---|---|
| CPU | ![rerun baseline CPU](images/rerun-baseline-stress-cpu.png) | ![after CPU](images/after-stress-cpu.png) | ![cache-off CPU](images/cache-off-stress-cpu.png) |
| HikariCP | ![rerun baseline Hikari](images/rerun-baseline-stress-hikari.png) | ![after Hikari](images/after-stress-hikari.png) | ![cache-off Hikari](images/cache-off-stress-hikari.png) |
| HTTP | ![rerun baseline HTTP](images/rerun-baseline-stress-http.png) | ![after HTTP](images/after-stress-http.png) | ![cache-off HTTP](images/cache-off-stress-http.png) |
| Threads | ![rerun baseline Threads](images/rerun-baseline-stress-threads.png) | ![after Threads](images/after-stress-threads.png) | ![cache-off Threads](images/cache-off-stress-threads.png) |
| GC | ![rerun baseline GC](images/rerun-baseline-stress-gc.png) | ![after GC](images/after-stress-gc.png) | ![cache-off GC](images/cache-off-stress-gc.png) |

- 개선 전에는 CPU가 절반쯤 남은 상태에서 커넥션 풀이 먼저 막혔다. 커넥션 1회 사용 시간이 약 200ms로, OSIV가 PG 응답을 기다리는 동안 커넥션을 쥐고 있었다. 테이블 시퀀스의 추가 커넥션(F2)까지 겹쳐 대기 시간 초과가 1,807건 났다.
- 개선 후에는 같은 20건/s에서 커넥션은 여유가 있고, CPU 2개를 다 쓴 뒤에 무너졌다. 요청이 느려질 뿐 거의 실패하지 않는다.
- 주문 시나리오 한 번은 장바구니 조회·담기·주문 요청을 차례로 보내므로, 실패율의 분모는 주문 수가 아니라 이 시나리오의 HTTP 요청 수다. 개선 전의 주문 요청 실패(10건)가 개선 후(17건)보다 적은 것은, 개선 전에는 장바구니 단계에서 1,624건이 실패해 주문 요청까지 가지 못했기 때문이다.
- 개선 후 새 주문 알림(캐시 켬 5,609건)이 생성된 주문(5,848건)보다 적은 것은, 측정 막바지에 늦게 처리된 주문을 k6 관리자 웹소켓이 닫힌 뒤 처리했기 때문이다. 앱의 알림 리스너 실패와 ERROR 로그는 0건이다.
- 같은 날 재측정한 개선 전 결과는 원래 기준선(2026-12-01)과 같은 양상이다 (20건/s 진입 직후 붕괴, 처리된 주문 2,801 → 2,951건). 다만 원래 기준선에서는 붕괴 시점 CPU가 100%였고, 재측정에서는 커넥션이 먼저 막힌 것이 더 분명하게 보였다.

### 4.4 정합성

| 시나리오 | 기준선 | 개선 후 |
|---|---|---|
| 쿠폰 동시 발급 (100명 × 5건) | 발급 115~134장, 중복 사용자 14~25명, 응답 평균 4.4~5.2초 | 발급 100장, 거절 400건 ("이미 발급받은 쿠폰입니다."), 중복 0명, 5xx 0건, 응답 평균 2.93초 |
| 장바구니 동시 담기 (서로 다른 100명) | 9건 성공 (약 31초), 91건 500 | 100건 성공, 5xx 0건, 응답 p95 1.76초 |
| 같은 결제 ID 동시 주문 | 8명 규모만 측정 (100명은 F2로 불가) | 100명 모두 주문 1건 성공, 거절 400건 ("이미 처리 중이거나 사용된 결제입니다."), 중복 0명, 5xx 0건, 커넥션 대기 시간 초과 0건 |

## 5. 기준선 발견 사항 처리 결과

| 항목 | 내용 | 처리 | 확인 |
|---|---|---|---|
| F1 | 쿠폰 중복 발급 | #33 (사용자·쿠폰 unique 제약) | 4.4 쿠폰: 중복 0명 |
| F2 | ID 생성 전략(`AUTO`)으로 인한 커넥션 풀 교착 | #31 (`IDENTITY` 전환) | 4.4 장바구니 100/100, 4.3 커넥션 대기 시간 초과 0건 |
| F3 | PG 응답을 기다리는 동안 커넥션 점유 | #37 (OSIV 끄기) | 4.1 Hikari Active 2.04 → 0.60, 커넥션 1회 사용 약 105ms → 수 ms |
| F4 | 커넥션 병목이 서비스 전체로 번짐 | F2·F3 수정으로 해소 | 4.3 개선 후 Pending 0, 장바구니 실패 0건 |
| F5 | 결제 처리 기록 전에 실패한 주문이 취소 대상에 남지 않음 | #35 (PortOne 결제 목록 대조) | #35 PR: 기록 없는 결제 1건을 찾아 취소 요청 → 환불 작업 성공 |

## 6. 이번 측정에서 새로 발견한 사항

### N1. 알림 리스너가 커넥션을 하나 더 요구해 동시 주문 시 풀이 교착 (#39에서 수정)
- 근거: #37 반영 후 같은 결제 ID 동시 주문(100명)에서 16명만 주문에 성공하고 5xx 318건, 커넥션 대기 시간 초과(`active=10, waiting=200`), 알림 리스너 실패 14건.
- 원인: #37에서 알림 리스너에 `REQUIRES_NEW` 읽기 트랜잭션을 붙였다. Spring은 커넥션을 EntityManager가 닫힐 때 반납하는데, AFTER_COMMIT 리스너는 그 전에 실행돼 주문 1건이 커넥션 2개를 쥐었다. 주문이 한꺼번에 커밋되면 풀 10개가 서로를 기다렸다.
- 수정: 알림 응답을 커밋 전에 주문 트랜잭션 안에서 만들어 이벤트에 담고, 리스너는 전송만 하도록 바꿨다.
- 확인: 4.4 결제 시나리오 5xx 0건, 4.3 stress 리스너 실패 0건.
- 참고: 커넥션을 받지 못한 리스너 예외는 리스너의 `catch`를 거치지 않고 `TransactionSynchronization.afterCompletion threw exception`으로만 남는다. 처음에 리스너 이름으로 로그를 검색해 실패를 놓쳤다.

### N2. 개선 후 병목은 CPU
- 근거: 개선 후 stress 20건/s 단계(메뉴 조회 초당 약 400건)에서 CPU 2개가 100%에 닿고 Tomcat 스레드가 약 240개로 늘었다. 같은 시점 Hikari Pending은 0이다.
- 영향: 캐시만 쓰는 메뉴 조회도 p95 17초까지 밀렸다.
- 후속: 실제 트래픽 대비 여유가 커서 당장 조치는 필요 없다. 더 올려야 한다면 CPU 프로파일링(JSON 직렬화, JWT 검증 등)이나 인스턴스 증설을 검토한다.

### N3. 메뉴 캐시는 한계 구간의 처리량을 약 2배로 유지
- 근거: 4.2 20건/s 단계 전체 처리량 캐시 켬 280.5 TPS, 캐시 끔 143.1 TPS. 캐시를 끄면 GC 횟수가 2배 이상(평균 1.2 → 2.7) 늘고, 20건/s 단계에서 무너지기 시작하는 시점이 약 37초 빨라졌다.
- 원인: 캐시가 꺼지면 메뉴 조회마다 쿼리 실행, 엔티티 로딩, DTO 변환을 다시 해 객체를 많이 만들고 CPU를 더 쓴다.
- 참고: load2 수준에서는 응답 시간 차이가 1ms 안팎이다. 메뉴가 5개뿐이고 DB가 같은 네트워크에 있어 쿼리 자체는 가볍다.

### 측정 시 주의할 점
- 측정 중 PC 메모리가 부족했을 때 load2에서 30초 멈춤이 한 번 있었다. 다른 프로그램을 정리한 뒤 다시 측정했고, 그 측정은 비교에서 뺐다.
- Prometheus는 데이터 볼륨이 없어 환경을 내리면(`down`) 지표가 사라진다. TPS는 환경을 내리기 전에 계산한다.

## 7. 운영 환경과의 차이

baseline.md 7장과 같다. 이번 측정에서 추가로 볼 점은 다음과 같다.

- 개선 후 한계가 CPU라서, CPU 크레딧 방식인 t3.small에서는 크레딧이 소진되면 로컬보다 더 일찍 한계에 닿을 수 있다.
- 메뉴 캐시 효과는 메뉴·옵션 수가 늘거나 DB가 원격일 때 더 커질 수 있다.

## 8. 재현 방법

```powershell
# 개선 전 코드로 측정할 때 (측정 후 원래 브랜치로 돌아온다)
git checkout loadtest-baseline

# 이미지 빌드와 환경 실행
.\gradlew clean bootJar
docker compose -f loadtest/docker-compose.yml build --no-cache app
docker compose -f loadtest/docker-compose.yml up -d

# 메뉴 캐시 끄기 (켜려면 Remove-Item Env:SPRING_CACHE_TYPE 후 같은 명령)
$env:SPRING_CACHE_TYPE = "none"
docker compose -f loadtest/docker-compose.yml up -d app

# 측정마다 초기화 후 실행 (PROFILE: load1, load2, stress / TARGET: coupon, payment, cart)
docker compose -f loadtest/docker-compose.yml exec redis redis-cli FLUSHALL
docker compose -f loadtest/docker-compose.yml restart app
docker run --rm -i --network kkubeurakko-loadtest_default -v "${PWD}/loadtest:/loadtest" grafana/k6 run --quiet -e BASE_URL=http://app:8080 -e PROFILE=stress --summary-export /loadtest/results/after-stress.json /loadtest/k6/order-flow.js
```

단계별 TPS는 stress가 끝난 뒤 환경을 내리기 전에 계산한다. `$seed`에는 k6 출력의 `시드 데이터 준비 완료` 시각(UTC)을 넣는다.

```powershell
$seed = [DateTimeOffset]::Parse("2026-12-13T13:04:24Z")
$queries = [ordered]@{
  "전체"      = 'sum(rate(http_server_requests_seconds_count{uri!~"/actuator.*"}[2m]))'
  "주문 성공" = 'sum(rate(http_server_requests_seconds_count{method="POST",uri="/v1/orders",status="200"}[2m]))'
  "메뉴 조회" = 'sum(rate(http_server_requests_seconds_count{uri=~"/v1/menu.*",status="200"}[2m]))'
}
$targets = 1, 2, 5, 10, 20, 30
$start = $seed.AddSeconds(30)   # 워밍업 30초 이후 본 측정 시작
$rows = for ($i = 0; $i -lt $targets.Count; $i++) {
  $end = $start.AddSeconds(150 * ($i + 1)).ToUnixTimeSeconds()   # 단계 끝 = 2분 유지 구간 끝
  $row = [ordered]@{ "목표 주문/s" = $targets[$i] }
  foreach ($name in $queries.Keys) {
    $url = "http://localhost:9090/api/v1/query?query=" + [uri]::EscapeDataString($queries[$name]) + "&time=$end"
    $res = Invoke-RestMethod $url
    $row[$name] = if ($res.data.result.Count -gt 0) { [math]::Round([double]$res.data.result[0].value[1], 1) } else { "수집 안 됨" }
  }
  [pscustomobject]$row
}
$rows | Format-Table -AutoSize
```

알림 리스너 실패는 두 가지를 함께 센다. 커넥션을 받지 못한 경우처럼 리스너 메서드에 들어가기 전에 난 예외는 `afterCompletion threw exception`으로, 리스너가 잡은 전송 예외는 리스너의 ERROR 로그로 남는다.

```powershell
docker compose -f loadtest/docker-compose.yml logs app --since 20m | Select-String "afterCompletion threw exception|ERROR.*OrderCommitListener" | Measure-Object
```

## 9. 원본 데이터

- k6 요약: `rerun-baseline-stress.json`, `after-load2.json`, `cache-off-load2.json`, `after-stress.json`, `cache-off-stress.json`
- Grafana 캡처: `images/` (`rerun-baseline-stress-*`, `after-load2-*`, `cache-off-load2-*`, `after-stress-*`, `cache-off-stress-*`)
- 정합성(쿠폰·장바구니·결제 ID)은 k6 콘솔 출력만 남겼다.