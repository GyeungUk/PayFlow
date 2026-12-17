# 송금 응답이 끊겼을 때 다시 보내도 될까?

[PayFlow](../README.md)에서 학교가 학생에게 10만 원을 보냅니다. 은행이 요청을 받기 전에 연결이 끊길 수도 있고, 입금을 마친 뒤 응답만 사라질 수도 있습니다. 두 경우 모두 학교에는 타임아웃이 보이므로, 먼저 어느 쪽인지 확인합니다.

## 입금 직후 응답만 사라진 경우

```mermaid
sequenceDiagram
    participant S as 학교 지급 서비스
    participant D as 지급 기록
    participant B as 모의 은행
    S->>D: PAY-500 요청 저장 (CHECKING)
    S->>B: PAY-500 송금 요청
    B->>B: 10만 원 입금과 결과 확정
    B--xS: HTTP 응답 유실
    Note over S,D: 지급 상태는 CHECKING으로 유지
    S->>B: 같은 지급 ID로 결과 조회
    B-->>S: PAID
    S->>D: 지급 완료 기록 (PAID)
```

[LostResponseTest](../src/test/java/com/payflow/recovery/LostResponseTest.java)는 로컬 HTTP 서버가 입금을 마친 뒤 응답 본문을 보내기 전에 연결을 닫습니다. 학생 계좌는 2만 원에서 12만 원으로 늘고, 학교에는 확인 중으로 남습니다. 배치를 재개하면 송금 1회, 조회 1회, 원장 입금 1건으로 끝납니다.

## 조회와 재송금을 분리한 이유

[지급 서비스](../src/main/java/com/payflow/payout/PayoutService.java)는 은행 호출 전 요청을 [지급 기록](../src/main/java/com/payflow/payout/PayoutStore.java)에 저장합니다. [배치 재개](../src/main/java/com/payflow/recovery/DurableBatch.java) 시 확인 중인 건에는 조회만 수행합니다.

| 은행 조회 결과 | 배치 재개 시 동작 | 명시적으로 재시도한 경우 |
| --- | --- | --- |
| 입금 완료 또는 거절 | 해당 결과로 확정 | 기존 결과를 반환 |
| 조회 성공, 해당 ID의 기록 없음 | 확인 중 유지 | 같은 ID와 원래 요청 내용으로 송금 |
| 조회도 시간 초과 | 확인 중 유지 | 확인 중 유지 |

모의 은행은 지급 ID를 기준으로 중복 요청을 식별합니다. 같은 ID를 사용해 금액이나 수취 계좌를 바꿀 수 없습니다. 외부 은행에 이 방식을 적용하려면 그 은행의 중복 처리 규칙과 조회 결과가 확정되는 시점을 별도로 확인해야 합니다.

## 동시에 여러 작업자가 재개한다면

[PostgreSQL 테스트](../src/postgresTest/java/com/payflow/recovery/PostgresRecoveryTest.java)에서 JVM 4개가 한 명단을 동시에 처리합니다. 학교 잔액은 600만 원이고 64명에게 각각 10만 원씩 요청합니다.

- 학교에서는 지급 ID를 기본 키로 사용합니다. 최초 제출 시 요청을 새로 저장한 작업자가 은행을 호출합니다.
- [모의 은행](../src/main/java/com/payflow/bank/JdbcBank.java)은 두 계좌의 행을 계좌 ID 순서로 잠급니다. 잔액 변경과 결과 기록을 함께 커밋합니다.
- 테스트는 서로 다른 ID 64건의 송금 호출, 입금 60건, 거절 4건과 학교 잔액 0원을 확인합니다. 어떤 학생이 먼저 지급받을지는 고정하지 않습니다.

## 실험의 한계

- 배치 전체를 한 트랜잭션으로 묶지 않습니다. 중간에 멈춰도 앞에서 확정한 지급은 유지됩니다.
- 동시에 여러 작업자가 같은 미확정 건을 재시도하면 은행 호출이 겹칠 수 있습니다. 이때 중복 입금을 막으려면 은행도 같은 지급 ID를 일관되게 처리해야 합니다.
- 마감 시연에서 승인된 명단을 가져오는 호출과 전달 대기열에 기록하는 호출은 분리돼 있습니다. 두 호출 사이에서 종료될 때의 자동 복구는 보장하지 않습니다.

## 관련 테스트 실행

JDK 21을 준비하고 저장소 루트에서 실행합니다. 마지막 명령에는 [PostgreSQL 16 서버 도구](../README.md#테스트)가 필요합니다.

```bash
./gradlew test --tests 'com.payflow.payout.PayoutServiceTest' \
  --tests 'com.payflow.recovery.LostResponseTest' \
  --tests 'com.payflow.recovery.CrashRecoveryTest'
./scripts/test-postgres.sh
```
