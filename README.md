# PayFlow

**장학금 1,000건을 지급하다가 500번째 입금 직후 서버가 멈추면, 몇 번째부터 다시 보내야 할까요?**

PayFlow는 학교의 장학금 지급과 모의 은행의 입금 처리를 분리해, 두 시스템의 기록이 어긋났을 때 중복 지급을 피하는 방법을 실험하는 Java 백엔드 프로젝트입니다.

`Java 21` · `JDBC` · `H2` · `PostgreSQL 16` · `JUnit 6`

[장애 복구 설계](docs/recovery.md) · [지급 배치](src/main/java/com/payflow/recovery/DurableBatch.java) · [마감 시연 코드](src/main/java/com/payflow/operations/ScholarshipClose.java) · [개발 기록](https://velog.io/@ruddnr/series/PayFlow)

## 500번째 입금 직후 멈춘다면

모의 은행이 500번 학생의 입금을 확정한 순간, 학교가 결과를 저장하기 전에 [지급 프로세스를 강제로 종료합니다](src/test/java/com/payflow/recovery/CrashWorker.java). 재시작한 학교 시스템은 저장된 지급 상태에 따라 다음 행동을 결정합니다.

| 지급 순번 | 학교에 남은 상태 | 재개할 때 하는 일 |
| --- | --- | --- |
| 1~499 | 완료 | 이미 확정된 499건은 건너뜁니다. |
| 500 | 확인 중 | 원래 지급 ID로 은행을 조회해 입금을 확인합니다. |
| 501~1,000 | 미제출 | 남은 500건을 처음으로 송금합니다. |

**조회 1회와 신규 송금 500회**로 지급을 마칩니다. [복구 테스트](src/test/java/com/payflow/recovery/CrashRecoveryTest.java)는 학생 1,000명의 잔액과 지급 ID별 입금 내역을 전부 확인하고, 같은 배치를 다시 실행해도 은행 호출이 늘지 않는지 검사합니다.

## 직접 실행하기

JDK 21과 저장소에 포함된 Gradle Wrapper를 사용합니다. 첫 실행에는 의존성을 내려받을 인터넷 연결이 필요합니다. 기본 테스트와 마감 시연은 내장 H2에서 실행됩니다.

```bash
git clone https://github.com/GyeungUk/PayFlow.git
cd PayFlow
./gradlew test --tests 'com.payflow.recovery.CrashRecoveryTest'
./gradlew -q scholarshipClose
```

## 두 모의 은행에 맡긴 1억 원은 어떻게 마감할까?

마감 시연에서는 학교가 두 모의 은행에 각각 5천만 원을 예치하고, 학생 1,000명에게 10만 원씩 지급하는 명단을 승인합니다. 위의 강제 종료 실험과 별개로, 여기서는 입금 후 응답 유실과 계좌 오류, 통신 중단을 함께 재현합니다.

| 마감 결과 | 건수 | 금액 | 확인 근거 |
| --- | ---: | ---: | --- |
| 입금 완료 | 998 | 99,800,000원 | 500번은 응답이 끊겼지만 조회로 입금을 확인했습니다. |
| 지급 거절 | 1 | 100,000원 | 999번 학생의 수취 계좌가 없습니다. |
| 확인 중 | 1 | 100,000원 | 1,000번은 은행 결과를 확인할 수 없어 담당자와 사유를 기록하고 이월합니다. |
| **승인 합계** | **1,000** | **100,000,000원** | **입금 완료액과 두 은행의 학교 계좌 잔액을 합산합니다.** |

[마감 테스트](src/test/java/com/payflow/operations/Lesson48Test.java)는 같은 승인 명단을 두 번 전달해도 송금 요청이 1,000회만 발생하는지, 학교 기록과 은행 내역을 대조했을 때 1,000번만 미확정으로 남는지 확인합니다.

## 설계와 코드

| 다루는 문제 | 구현 방식 |
| --- | --- |
| 중복 지급 | [PayoutService](src/main/java/com/payflow/payout/PayoutService.java)는 은행 호출 전에 지급 ID와 요청을 저장합니다. 같은 ID에 계좌나 금액이 다르면 요청을 거절합니다. |
| 잔액 경합 | [JdbcBank](src/main/java/com/payflow/bank/JdbcBank.java)는 계좌 ID 순서로 행을 잠그고, 두 계좌의 잔액과 지급 결과를 한 트랜잭션에서 저장합니다. |
| 마감 원장 | [JournalBank](src/main/java/com/payflow/office/JournalBank.java)는 한 거래의 차변과 대변을 함께 기록합니다. [Reconciliation](src/main/java/com/payflow/closing/Reconciliation.java)은 학교와 은행의 지급 ID, 계좌, 금액, 상태를 비교합니다. |
| 승인 명단 전달 | [ApprovalDesk](src/main/java/com/payflow/office/ApprovalDesk.java)는 승인된 명단의 버전을 확인합니다. [ApprovalOutbox](src/main/java/com/payflow/gateway/ApprovalOutbox.java)는 승인 근거와 전달할 명단을 함께 저장합니다. |

## 테스트

로컬에서 기본 테스트 102개와 PostgreSQL 통합 테스트 1개를 실행했습니다. 실패하거나 건너뛴 테스트는 없습니다.

| 명령 | 검증 범위 |
| --- | --- |
| `./gradlew test` | H2 기반 지급·복구, HTTP 응답 유실, 원장 대사 등 기본 테스트 |
| `./scripts/test-postgres.sh` | PostgreSQL 16에서 JVM 4개가 같은 명단 64건을 처리하는 [동시 실행 테스트](src/postgresTest/java/com/payflow/recovery/PostgresRecoveryTest.java) |
| `./scripts/verify-recovery.sh` | 두 테스트 묶음을 차례로 실행하고 결과를 `build/recovery-report.json`에 저장 |

PostgreSQL 테스트에는 Bash, Python 3, OpenSSL, PostgreSQL 16 서버 도구가 필요합니다. `pg_config`가 다른 버전을 가리키면 `PG_BIN`에 16 버전의 `bin` 경로를 지정하세요. 스크립트는 일반 사용자 권한으로 임시 클러스터를 생성하고 테스트 후 정리합니다.

**검증 범위** · 모든 거래는 가상 데이터로 재현합니다. 실제 은행망과 연결하지 않으며, 지급은 건별로 확정됩니다. 장애 후에는 `resume`을 호출해야 합니다. [복구 문서](docs/recovery.md)에서 재송금 조건과 아직 남아 있는 장애 구간을 설명합니다.
