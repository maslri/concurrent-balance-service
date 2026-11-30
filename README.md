# Concurrent Balance Service

A Java 21 service for crediting, debiting, and transferring funds. Account-level locking protects balances, transfers update both sides as one operation, and retrying an identical successful transaction ID applies its effect once per service instance.

| Requirement | Behavior |
| --- | --- |
| Two withdrawals race for the same funds | Each checks the balance under the account lock. A withdrawal that exceeds the remaining balance fails. |
| A transfer cannot complete | Both balances stay at their previous values when validation or arithmetic fails. |
| An identical successful request is retried | The retry returns normally without changing any balance. |
| A successful transaction ID is reused with different details | The service rejects the request as a conflict. |

[Build and run tests](#build-and-run-tests) · [Design](#design) · [Test coverage](#test-coverage) · [Trade-offs](#trade-offs)

![Concurrent debit test walkthrough: two requests withdraw 700 from an account with 1,000. One succeeds, one is rejected, and the final balance is 300.](docs/diagrams/concurrent-debit.gif)

*Illustrated schedule for `onlyOneOfTwoConcurrentDebitsSucceeds`. Either worker may acquire the lock first.*

## Build and run tests

Use **JDK 21** and **Maven 3.6.3+** from the directory containing [pom.xml](pom.xml). The first build may need internet access to resolve dependencies.

```sh
mvn -v
mvn test
mvn package
```

`mvn -v` should report Java 21. `mvn package` runs the tests and creates `target/balance-service-0.1.0-SNAPSHOT.jar`. The current suite has **28 test invocations**. No external service or environment configuration is required.

The public API is the Java [BalanceService](src/main/java/interview/balance/BalanceService.java) interface. Instantiate the service once and reuse it for related calls:

```java
import interview.balance.BalanceService;
import interview.balance.InMemoryBalanceService;
import java.util.Map;

class Example {
    public static void main(String[] args) {
        BalanceService service = new InMemoryBalanceService(
                Map.of("A", 1000L, "B", 500L));

        service.transfer("A", "B", 200L, "tx-001");
        service.transfer("A", "B", 200L, "tx-001"); // retry

        System.out.println(service.getBalance("A")); // 800
        System.out.println(service.getBalance("B")); // 700
    }
}
```

Spring Boot supplies the application entry point and Maven packaging. The [BalanceApplication](src/main/java/interview/balance/BalanceApplication.java) starts the Spring context. Callers and tests construct the in-memory service directly with their initial accounts. The project exposes a Java API only.

## Design

```mermaid
flowchart LR
    Caller["Caller or JUnit test"] --> API["BalanceService"]
    API --> Service["InMemoryBalanceService"]
    Service --> Registry["Successful transaction registry"]
    Service --> Accounts["Account objects with individual locks"]
    Accounts --> Arithmetic["BalanceChange: validation and arithmetic"]
```

| Component | Responsibility |
| --- | --- |
| `InMemoryBalanceService` | Validates IDs, routes calls to accounts, orders transfer locks, and coordinates retries. Initial accounts are supplied to its constructor and the account registry is fixed afterward. |
| `Account` | Owns one mutable balance and one `ReentrantLock`. Reads, checks, and writes for the same account use that lock. |
| `BalanceChange` | Calculates a candidate balance, rejects nonpositive amounts and insufficient funds, and uses `Math.addExact` to detect overflow. |

### Transfer and lock order

Transfers acquire both account locks in ascending account ID order, regardless of the direction of the transfer. With accounts A and B, both A → B and B → A acquire A before B. This prevents a circular wait between transfers. Once both locks are held, the service computes the debit and credit in local variables. It writes the two balances only after both calculations succeed. The locks are released in reverse order via `finally`, including on failure.

```mermaid
flowchart TD
    Start["Validate IDs and resolve both accounts"] --> Locks["Take both locks in account ID order"]
    Locks --> Calculate["Compute source debit and destination credit"]
    Calculate -->|Both succeed| Write["Write both balances"]
    Calculate -->|Either fails| Reject["Propagate error; both balances remain unchanged"]
    Write --> Release["Release locks in reverse order"]
    Reject --> Release
```

A single `getBalance` uses the account lock. Two separate calls can observe different points in time, so callers should treat each result as a single-account read.

### Transaction IDs and retries

`ConcurrentHashMap.compute` coordinates requests for the same transaction ID. An unseen ID runs the operation and records the request after success. A simultaneous duplicate observes the recorded request once the first successful operation finishes. Each record includes the operation, source or target account, transfer destination when applicable, and amount.

| State of the transaction ID | Behavior |
| --- | --- |
| Unseen | Execute the operation and record the request on success. |
| Successful, identical request | Return normally without reapplying the operation. |
| Successful, different request | Throw `IllegalArgumentException`; keep the original record. |
| Previous attempt failed | The failure leaves no success record. A retry can execute if the request can now succeed. |

![Retry test walkthrough: two identical credits share tx-1. The first successful execution adds 200 to 1,000 and the retry returns without a second credit.](docs/diagrams/concurrent-retry.gif)

*Illustrated schedule for `concurrentRetriesWithSameTransactionIdCreditOnlyOnce`. The same retry policy applies to debit and transfer.*

### Validation

| Condition | Service behavior |
| --- | --- |
| Unknown account, null or blank operational ID, nonpositive amount, or transfer to the same account | `IllegalArgumentException` |
| Debit or transfer exceeds the source balance | `IllegalStateException` |
| Credit or transfer would overflow a `long` balance | `ArithmeticException` |

Balances and amounts use integer units. Initial balances must be present and nonnegative. Transaction IDs are scoped to a service instance and shared across all three write operations.

## Test coverage

| Suite | Invocations | What it checks |
| --- | ---: | --- |
| [BalanceChangeTest](src/test/java/interview/balance/BalanceChangeTest.java) | 9 | Arithmetic, exact withdrawal, invalid amounts, insufficient funds, and overflow |
| [AccountTest](src/test/java/interview/balance/AccountTest.java) | 2 | Competing withdrawals and progress on account B while account A is locked |
| [InMemoryBalanceServiceTest](src/test/java/interview/balance/InMemoryBalanceServiceTest.java) | 17 | Account routing, validation, transfer failure and atomicity, opposite-direction transfers, retries, ID conflicts, and 300 mixed operations with distinct IDs |

Concurrent tests coordinate the start with latches and use bounded waits on worker futures before reading balances. The account independence test holds A's lock while a separate worker credits B. The animations illustrate possible schedules; actual outcomes are checked by JUnit.

## Trade-offs

- **Per-account locks.** Independent accounts have separate locks, while a busy account serializes its updates. Transfers hold two locks briefly. The transaction registry can also delay distinct IDs that contend for the same internal hash bin while a callback is running.
- **In-memory state.** Account balances and successful IDs live in one service instance. A restart loses both, and another instance has its own state. The registry grows with the number of successful IDs. Evicting records would require an explicit retry window, since an expired retry could be applied again.
- **Durable deployment.** For a multi-instance service that must survive restarts, a follow-up design would commit the balance changes and a uniquely constrained transaction record in one database transaction.
- **Performance evidence.** The tests check correctness and completion under controlled concurrency. No throughput or latency benchmark is included.
