# Concurrent Balance Service

[English](#english) · [فارسی](#فارسی)

<div lang="en" dir="ltr" align="left">

## English

This Java 21 service handles balance checks, credits, withdrawals, and transfers through Java, REST, or an optional MCP profile. It runs in memory by default and has a SQL Server mode for keeping balances and transaction history across restarts. In the first test below, two requests each try to withdraw 700 from an account that holds 1,000. One succeeds, the other is declined, and the account ends at 300.

| What happens? | What the service does |
| :---: | :---: |
| Two requests try to spend the same funds | Each checks the balance when it gets the account lock. The later request sees whatever funds are left. |
| A transfer fails a check or would overflow the destination balance | Both accounts keep their existing balances. |
| A caller retries a successful request with the same details | The call succeeds and leaves the balances as they are. |
| A caller reuses a successful transaction ID with different details | The service reports a conflict. |

[Challenge questions](#challenge-questions) · [Build and run tests](#build-and-run-tests) · [REST API](#rest-api) · [SQL Server setup](#sql-server-setup) · [Local MCP demo](#local-mcp-demo) · [Design](#design) · [Test coverage](#test-coverage) · [Test dashboard](dashboard/README.md)

![Concurrent debit test walkthrough: two requests withdraw 700 from an account with 1,000. One succeeds, one is rejected, and the final balance is 300.](docs/diagrams/concurrent-debit.gif)

*One possible run of `onlyOneOfTwoConcurrentDebitsSucceeds`.*

### Build and run tests

You’ll need **JDK 21** and **Maven 3.6.3 or later**. Open a terminal in the folder with [pom.xml](pom.xml) and run the commands below. Maven may download dependencies the first time.

```sh
mvn -v
mvn test
mvn package
```

Check that `mvn -v` reports Java 21. `mvn test` runs **62 tests**, including REST and MCP coverage, without Docker or a database. `mvn package` also builds `target/balance-service-0.1.0-SNAPSHOT.jar`.

To call the service from Java, create an [InMemoryBalanceService](src/main/java/interview/balance/InMemoryBalanceService.java) with the opening balances and keep using that instance. In the example below, the second call retries the same transfer. A ends at 800 and B at 700.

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

[BalanceApplication](src/main/java/interview/balance/BalanceApplication.java) starts Spring Boot. The Java example calls [BalanceService](src/main/java/interview/balance/BalanceService.java) directly. The REST controller calls the same interface.

### REST API

Start the memory demo locally with `mvn spring-boot:run "-Dspring-boot.run.arguments=--server.address=127.0.0.1"`. It opens accounts A and B with balances 1,000 and 500. For example, `curl http://127.0.0.1:8080/api/v1/accounts/A/balance` returns the balance of A. The demo has no authentication and is intended for local use.

| Method and path | Request fields | Success |
| :---: | :---: | :---: |
| `GET /api/v1/accounts/{accountId}/balance` | Account ID in the path | `200` with balance JSON |
| `POST /api/v1/accounts/{accountId}/credits` | `amount`, `transactionId` | `204` |
| `POST /api/v1/accounts/{accountId}/debits` | `amount`, `transactionId` | `204` |
| `POST /api/v1/transfers` | `sourceAccountId`, `destinationAccountId`, `amount`, `transactionId` | `204` |

For the errors handled by the API, read the `code` field in the `application/problem+json` response. For example, insufficient funds and balance overflow both return `422`, but their codes tell you which problem occurred. An unknown account returns `404` and reusing a successful transaction ID with different details returns `409`.

### SQL Server setup

If you already have a SQL Server container on local port `14333`, use it. Enter its password with the first two commands below, then skip the Compose commands. If you need a new container, choose a local development password and run all four commands to start it with [compose.yaml](compose.yaml). Set the EULA variable after accepting the Microsoft SQL Server EULA.

```powershell
$sqlPassword = Read-Host 'Local SQL Server password' -AsSecureString
$env:BALANCE_DB_PASSWORD = [System.Net.NetworkCredential]::new('', $sqlPassword).Password
$env:MSSQL_ACCEPT_EULA = 'Y'
docker compose up -d sqlserver
```

Once SQL Server is ready, open `sqlcmd` using the command for your container. Enter the same password when prompted.

```powershell
docker compose exec sqlserver /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C
# If you already run balance-sql, use this instead:
docker exec -it balance-sql /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C
```

Create an empty database for the app. If you have already created `balance_service`, skip this step and exit `sqlcmd`.

```sql
CREATE DATABASE balance_service;
GO
EXIT
```

Back in the PowerShell session where you set the password, start the app with the `db` profile.

```powershell
$env:BALANCE_DB_URL = 'jdbc:sqlserver://localhost:14333;databaseName=balance_service;encrypt=true;trustServerCertificate=true'
$env:BALANCE_DB_USER = 'sa'
$env:BALANCE_DB_SEED_DEMO = 'true'
mvn spring-boot:run "-Dspring-boot.run.profiles=db" "-Dspring-boot.run.arguments=--server.address=127.0.0.1"
```

Flyway creates [the schema](src/main/resources/db/migration/V1__create_balance_tables.sql). The optional seed adds A and B if missing. It leaves existing balances alone. The local example trusts the container certificate and uses `sa`. Use a scoped login and a verifiable certificate in a deployed environment.

The [JDBC implementation](src/main/java/interview/balance/SqlServerBalanceService.java) locks accounts in the same order as the memory version, using SQL Server update locks. It saves the request and all balance changes in the same database transaction. A failure rolls back both. A unique transaction ID coordinates separate service instances. With the DB profile, IDs are case-sensitive, at most 128 UTF-16 code units long, and cannot end in an ASCII space.

To run all **73 tests**, start Docker and run `mvn -Pdb-it verify`. Testcontainers starts a separate SQL Server for the 11 database tests and accepts the SQL Server image EULA. You can run this command without setting up the demo database first.

### Local MCP demo

The `mcp` profile lets a local client read and update demo balances at **`http://127.0.0.1:8080/mcp`** over Streamable HTTP. It uses the same `BalanceService` as REST and needs no model API key. The endpoint is disabled by default.

| Tool | Required arguments |
| :---: | :---: |
| `get_balance` | `accountId` |
| `credit` | `accountId`, `amount`, `transactionId` |
| `debit` | `accountId`, `amount`, `transactionId` |
| `transfer` | `sourceAccountId`, `destinationAccountId`, `amount`, `transactionId` |

Send amounts as quoted positive whole numbers, such as `"200"`. Use a new `transactionId` for each new operation. If you retry a successful operation with the same ID and arguments, the tool returns the same receipt and leaves balances as they are. Reusing the ID with different arguments or for another operation returns a tool error. REST and MCP share this transaction history.

```powershell
mvn spring-boot:run "-Dspring-boot.run.profiles=mcp"
```

In another PowerShell window, connect to the server and list its tools. You should see `get_balance`, `credit`, `debit`, and `transfer`.

```powershell
$mcp = @{
    Uri = 'http://127.0.0.1:8080/mcp'
    Method = 'Post'
    ContentType = 'application/json'
    Headers = @{
        Accept = 'application/json, text/event-stream'
        'MCP-Protocol-Version' = '2025-03-26'
    }
}

Invoke-RestMethod @mcp -Body '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-03-26","capabilities":{},"clientInfo":{"name":"demo","version":"1.0"}}}'
Invoke-RestMethod @mcp -Body '{"jsonrpc":"2.0","method":"notifications/initialized"}' | Out-Null
(Invoke-RestMethod @mcp -Body '{"jsonrpc":"2.0","id":2,"method":"tools/list"}').result.tools.name
```

With fresh demo accounts, credit A with 200, withdraw 100 from A, then transfer 200 from A to B. The last transfer call retries the same operation.

```powershell
function Invoke-BalanceTool($id, $name, $arguments) {
    $body = @{
        jsonrpc = '2.0'
        id = $id
        method = 'tools/call'
        params = @{ name = $name; arguments = $arguments }
    } | ConvertTo-Json -Depth 5 -Compress

    $response = Invoke-RestMethod @mcp -Body $body
    if ($response.error) { throw $response.error.message }
    if ($response.result.isError) { throw ($response.result.content.text -join ' ') }
    $response.result.structuredContent
}

Invoke-BalanceTool 3 'credit' @{ accountId = 'A'; amount = '200'; transactionId = 'mcp-demo-credit-1' }
Invoke-BalanceTool 4 'debit' @{ accountId = 'A'; amount = '100'; transactionId = 'mcp-demo-debit-1' }

$transfer = @{
    sourceAccountId = 'A'
    destinationAccountId = 'B'
    amount = '200'
    transactionId = 'mcp-demo-transfer-1'
}
Invoke-BalanceTool 5 'transfer' $transfer
Invoke-BalanceTool 6 'transfer' $transfer

Invoke-BalanceTool 7 'get_balance' @{ accountId = 'A' }
Invoke-BalanceTool 8 'get_balance' @{ accountId = 'B' }
```

Both transfer calls return `{"transactionId":"mcp-demo-transfer-1","status":"ok"}`. Only one transfer is applied, so A ends at `"900"` and B at `"700"`. Balances are decimal strings so clients can represent the full Java `long` range exactly. To use SQL Server for any of the tools, set the database variables as above and replace `mcp` with `db,mcp` in the startup command. The profile binds the app to localhost for a demo with test data.

### Design

```mermaid
flowchart LR
    Caller["REST, MCP, or Java caller"] --> API["BalanceService"]
    API --> Service["InMemoryBalanceService"]
    API --> Jdbc["SqlServerBalanceService (db profile)"]
    Jdbc --> Sql["SQL Server: accounts and transactions"]
    Service --> Registry["Successful transaction registry"]
    Service --> Accounts["Account objects with individual locks"]
    Accounts --> Arithmetic["BalanceChange: validation and arithmetic"]
```

| Component | Responsibility |
| :---: | :---: |
| `InMemoryBalanceService` | Validates IDs, routes calls to accounts, orders transfer locks, and coordinates retries. Initial accounts are supplied to its constructor and the account registry is fixed afterward. |
| `Account` | Owns one mutable balance and one `ReentrantLock`. Reads, checks, and writes for the same account use that lock. |
| `BalanceChange` | Calculates a candidate balance, rejects nonpositive amounts and insufficient funds, and uses `Math.addExact` to detect overflow. |

#### Transfer and lock order

The following flow shows the in-memory implementation. The DB profile follows the same account order and releases its database locks when the transaction ends.

Say two transfers arrive together, one from A to B and one from B to A. If each grabs its source account first, each can end up holding the lock the other needs. The service uses account IDs to decide which lock comes first, so both transfers lock A before B.

With both locks held, the service works out what the two balances would be. It writes them only if both calculations succeed. That matters when, for example, the debit is valid but the credit would overflow. The `finally` blocks release the locks in reverse order even if a calculation throws.

```mermaid
flowchart TD
    Start["Validate IDs and resolve both accounts"] --> Locks["Take both locks in account ID order"]
    Locks --> Calculate["Compute source debit and destination credit"]
    Calculate -->|Both succeed| Write["Write both balances"]
    Calculate -->|Either fails| Reject["Propagate error; both balances remain unchanged"]
    Write --> Release["Release locks in reverse order"]
    Reject --> Release
```

`getBalance` locks the account it reads. If you call it for A and then for B, a transfer could finish between those two calls. Each result describes its own account at the time it was read.

#### Transaction IDs and retries

Suppose a credit goes through but the caller never receives the reply. The caller can send the same request again with the same ID. `ConcurrentHashMap.compute` makes concurrent callers with that ID take turns checking the record. The service saves the operation type, account IDs, and amount after success, so it can tell a genuine retry from an ID reused for another operation.

| State of the transaction ID | Behavior |
| :---: | :---: |
| New ID | Run the operation and save its details if it succeeds. |
| Same request as a prior success | Return without moving money again. |
| Same ID, different details | Throw `IllegalArgumentException` and keep the original record. |
| Previous attempt failed | Leave the ID available. For example, a withdrawal that failed for lack of funds can succeed after a deposit. |

![Retry test walkthrough: two identical credits share tx-1. The first successful execution adds 200 to 1,000 and the retry returns without a second credit.](docs/diagrams/concurrent-retry.gif)

*One possible run of `concurrentRetriesWithSameTransactionIdCreditOnlyOnce`. Withdrawals and transfers follow the same rule.*

#### Validation

| Condition | Service behavior |
| :---: | :---: |
| Unknown account, null or blank operational ID, nonpositive amount, or transfer to the same account | `IllegalArgumentException` |
| Debit or transfer exceeds the source balance | `IllegalStateException` |
| Credit or transfer would overflow a `long` balance | `ArithmeticException` |

Balances and amounts use integer units. Initial balances must be present and nonnegative. Transaction IDs are scoped to a service instance and shared across all three write operations.

### Test coverage

The test dashboard shows the recorded status, duration, and JUnit output for each test in the Standard, Database, and MCP sections. The hosted dashboard becomes available after the GitHub Pages deployment succeeds. [Open in English](https://maslri.github.io/concurrent-balance-service/en/) · [Open in Persian](https://maslri.github.io/concurrent-balance-service/fa/) · [Local setup](dashboard/README.md)

| Suite | Invocations | What it checks |
| :---: | :---: | :---: |
| [BalanceChangeTest](src/test/java/interview/balance/BalanceChangeTest.java) | 9 | Arithmetic, exact withdrawal, invalid amounts, insufficient funds, and overflow |
| [AccountTest](src/test/java/interview/balance/AccountTest.java) | 2 | Competing withdrawals and progress on account B while account A is locked |
| [InMemoryBalanceServiceTest](src/test/java/interview/balance/InMemoryBalanceServiceTest.java) | 17 | Account routing, validation, transfer failure and atomicity, opposite-direction transfers, retries, ID conflicts, and 300 mixed operations with distinct IDs |
| [BalanceControllerTest](src/test/java/interview/balance/BalanceControllerTest.java) | 19 | REST reads and writes, retries, validation, problem responses, and MCP opt-in |
| [BalanceMcpTest](src/test/java/interview/balance/BalanceMcpTest.java) | 15 | Protocol initialization, discovery, exact balance reads, write retries, transaction conflicts, and invalid input |
| [SqlServerBalanceServiceIT](src/test/java/interview/balance/SqlServerBalanceServiceIT.java) | 11 | REST and MCP over SQL Server, concurrent MCP retries, separate service instances, competing withdrawals, reverse transfers, and rollback after a failed second update |

In the concurrency tests, latches let the workers start from a shared checkpoint. The tests wait for their results with a timeout before checking the balances. One test deliberately holds A’s lock and checks that a separate worker can credit B before A’s lock is released. The GIFs show possible run orders, while JUnit checks what actually happened.

### Trade-offs

- **Where requests can wait.** A busy account processes its updates one at a time. Transfers hold two account locks. Even requests with different IDs can briefly wait for each other if those IDs land in the same internal bucket of the transaction map.
- **What stays in memory.** In memory mode, each service instance holds its own balances and successful transaction IDs. Restarting it clears both. Records grow with the number of successful IDs in either mode. Deleting them would need a defined retry window because an ID can execute again once its record is gone.
- **What SQL Server adds.** Instances share balances and transaction history when connected to the same database. The DB mode adds connection and lock overhead in exchange for durability and a shared record of successful requests.
- **What we measured.** The tests check results and whether the concurrent work finishes. Throughput and latency would need a separate benchmark.

### Challenge questions

These questions follow the challenge's README and technical review sections.

| Question from the challenge | Answer for this implementation |
| :---: | :---: |
| **Architecture. What is the overall structure? What are the main components?** | The Java interface `BalanceService` is the entry point for callers and the REST controller. The app uses `InMemoryBalanceService` by default and `SqlServerBalanceService` with the `db` profile. The controller handles HTTP, `BalanceChange` checks amounts and calculates balances, and the selected implementation owns updates and transaction history. See [Design](#design). |
| **Concurrency. How did you make the service thread-safe, and why this approach?** | In memory mode, each account has its own `ReentrantLock`. SQL Server mode uses update locks within a database transaction, so the protection holds across app instances using the same database. Both approaches keep the balance read, check, and update under the same protection. A single global lock would make unrelated accounts wait for one another. |
| **What happens when two operations run concurrently on one account?** | One update proceeds first. The other checks the balance after that update completes or rolls back. With 1,000 in the account and two distinct withdrawals of 700, exactly one succeeds and 300 remains. The order can vary and the final balance is predictable. |
| **Idempotency. How do you prevent a transaction from running twice? What if copies arrive simultaneously?** | In memory mode, `ConcurrentHashMap.compute` coordinates requests for the same ID. SQL Server uses a unique transaction key and commits its record with the balance changes. A successful request with identical details returns normally on retry. A concurrent duplicate either sees the committed record or loses the insert race and checks it after rollback. Different details for a successful ID produce a conflict. A failed operation leaves the ID available. |
| **Transfer. How did you make transfers atomic? What happens on failure?** | Both implementations calculate the two new balances before writing either one. In memory, both account locks remain held through the writes. With SQL Server, both writes and the transaction record share one transaction. If the second write fails, rollback undoes the first write and the transaction record. A database test deliberately causes that failure. |
| **Can transfers deadlock? What would cause it, and how do you prevent it?** | If A → B locked A first and B → A locked B first, both could wait in a circle. Both paths instead take locks in ascending account ID order, so this cycle cannot occur in the in-memory implementation. SQL Server can still detect deadlocks involving other database work and roll back a victim transaction. Account ordering reduces the risk from this service. The app currently lets that failure reach the caller. |
| **What happens if the source and destination are the same account?** | The service rejects the request before changing a balance or recording a successful ID. REST returns `400` with `SAME_ACCOUNT_TRANSFER`. This makes a bad destination visible to the caller. |
| **What tests support the design?** | A one-account test checks which withdrawals succeed and verifies the final balance. The suite also checks progress on an unrelated account, mixed operations across accounts, repeated IDs for credit/debit/transfer, and rollback after the first SQL update. See [Test coverage](#test-coverage). |

#### Why use the optional infrastructure?

| Technology | Why use it and what does it solve? | Trade-off |
| :---: | :---: | :---: |
| **REST** | Reviewers can exercise the service and its retry behavior from an HTTP client. | It adds request validation, error mapping, and tests for the HTTP contract. |
| **SQL Server and Flyway** | SQL Server keeps state across app restarts and lets app instances share one transaction history. Flyway creates the same schema from a fresh database. | Connections, database locks, migrations, and the growing transaction history need to be managed. |
| **MCP** | A local client can check balances, credit, debit, and transfer through the same service as REST. | It adds a protocol adapter and dependencies. The endpoint stays off until the `mcp` profile is enabled. |
| **Docker Compose and Testcontainers** | Compose makes a local SQL Server easy to start. Testcontainers provides an isolated SQL Server to test the actual SQL and transaction behavior. | Database tests need Docker and an image download on first use. The default 62 tests run without them. |

**What is implemented, what is left, and what would come next?** The submission includes the core operations through REST and MCP, both storage modes, and concurrency and failure tests. Redis, Kafka, authentication, and a performance benchmark are outside this version. With more time, the next steps would be a retry policy for transient database failures and a benchmark comparing a busy account with traffic spread across multiple accounts. The [trade-offs](#trade-offs) section explains where requests can wait and what happens when old transaction records are deleted.

</div>

---

<div lang="fa" dir="rtl" align="right" style="font-family: Vazirmatn, sans-serif;">

## فارسی

این پروژه با **Java 21** استعلام موجودی، واریز، برداشت و انتقال وجه را از طریق جاوا، REST و پروفایل اختیاری MCP ارائه می‌دهد. پیش‌فرض آن حافظه‌ای است و نسخه SQL Server می‌تواند موجودی و سابقه تراکنش‌ها را بعد از راه‌اندازی دوباره نگه دارد. در تست زیر، دو درخواست هم‌زمان می‌خواهند هرکدام ۷۰۰ واحد از حسابی با موجودی ۱۰۰۰ برداشت کنند. یکی موفق می‌شود، دیگری رد می‌شود و ۳۰۰ واحد در حساب می‌ماند.

| سناریو | رفتار سرویس |
| :---: | :---: |
| دو درخواست از یک موجودی برداشت می‌کنند | هر درخواست وقتی قفل را گرفت، مانده همان لحظه را می‌بیند و با همان عدد تصمیم می‌گیرد. |
| انتقال رد می‌شود یا موجودی مقصد سرریز می‌کند | موجودی هیچ‌کدام از حساب‌ها تغییر نمی‌کند. |
| درخواست موفق دوباره با همان شناسه و اطلاعات می‌رسد | فراخوانی بدون خطا تمام می‌شود و پول دوباره جابه‌جا نمی‌شود. |
| شناسه یک تراکنش موفق برای درخواستی متفاوت استفاده می‌شود | سرویس درخواست جدید را به‌دلیل تعارض رد می‌کند. |

[پاسخ به سؤال‌های پروژه](#پرسش-و-پاسخ-پروژه) · [ساخت و اجرای تست](#ساخت-و-اجرای-تست) · [رابط REST](#رابط-rest) · [راه‌اندازی دیتابیس](#دیتابیس-sql-server) · [دموی MCP](#دموی-mcp) · [طراحی](#طراحی) · [پوشش تست](#پوشش-تست) · [داشبورد تست](dashboard/README.md#فارسی)

![دو برداشت هم‌زمان ۷۰۰ واحدی از موجودی ۱۰۰۰. یکی موفق می‌شود، دیگری رد می‌شود و مانده نهایی ۳۰۰ است.](docs/diagrams/concurrent-debit.gif)

*یکی از حالت‌هایی که در تست `onlyOneOfTwoConcurrentDebitsSucceeds` ممکن است رخ دهد.*

### ساخت و اجرای تست

برای اجرا **JDK 21** و **Maven 3.6.3 یا بالاتر** کافی است. ترمینال را در پوشه [pom.xml](pom.xml) باز کنید. بار اول ممکن است Maven بعضی وابستگی‌ها را دانلود کند.

<div dir="ltr" align="left">

```sh
mvn -v
mvn test
mvn package
```

</div>

اول ببینید که `mvn -v` نسخه ۲۱ جاوا را نشان می‌دهد. `mvn test` **۶۲ تست** از جمله تست‌های REST و MCP را بدون نیاز به Docker یا دیتابیس اجرا می‌کند. `mvn package` علاوه بر اجرای تست‌ها، فایل `target/balance-service-0.1.0-SNAPSHOT.jar` را می‌سازد.

برای استفاده از سرویس در جاوا، یک [InMemoryBalanceService](src/main/java/interview/balance/InMemoryBalanceService.java) با موجودی‌های اولیه بسازید و همان نمونه را برای درخواست‌های بعدی نگه دارید. در مثال زیر درخواست انتقال دو بار فرستاده می‌شود و در نهایت مانده A برابر ۸۰۰ و مانده B برابر ۷۰۰ است.

<div dir="ltr" align="left">

```java
import interview.balance.BalanceService;
import interview.balance.InMemoryBalanceService;
import java.util.Map;

class Example {
    public static void main(String[] args) {
        BalanceService service = new InMemoryBalanceService(
                Map.of("A", 1000L, "B", 500L));

        service.transfer("A", "B", 200L, "tx-001");
        service.transfer("A", "B", 200L, "tx-001"); // ارسال دوباره همان درخواست

        System.out.println(service.getBalance("A")); // 800
        System.out.println(service.getBalance("B")); // 700
    }
}
```

</div>

[BalanceApplication](src/main/java/interview/balance/BalanceApplication.java) برنامه را با Spring Boot راه می‌اندازد. مثال بالا و Controller هر دو متدهای [BalanceService](src/main/java/interview/balance/BalanceService.java) را صدا می‌زنند.

### رابط REST

برای اجرای نسخه حافظه‌ای در سیستم خودتان، دستور `mvn spring-boot:run "-Dspring-boot.run.arguments=--server.address=127.0.0.1"` را بزنید. حساب A با ۱۰۰۰ و حساب B با ۵۰۰ شروع می‌شوند. دمو احراز هویت ندارد و برای اجرای محلی است.

| متد و مسیر | ورودی | پاسخ موفق |
| :---: | :---: | :---: |
| `GET /api/v1/accounts/{accountId}/balance` | شناسه حساب در مسیر | `200` و JSON موجودی |
| `POST /api/v1/accounts/{accountId}/credits` | `amount` و `transactionId` | `204` |
| `POST /api/v1/accounts/{accountId}/debits` | `amount` و `transactionId` | `204` |
| `POST /api/v1/transfers` | `sourceAccountId`، `destinationAccountId`، `amount` و `transactionId` | `204` |

در خطاهایی که API مدیریت می‌کند، علت را از فیلد `code` در پاسخ `application/problem+json` بخوانید. مثلاً کمبود موجودی و سرریز هر دو `422` می‌دهند، اما کدشان فرق دارد. حساب ناشناخته `404` می‌گیرد و اگر شناسه یک تراکنش موفق را با اطلاعات متفاوت بفرستید، پاسخ `409` است.

### دیتابیس SQL Server

[دستورهای کامل راه‌اندازی در PowerShell](#sql-server-setup) در بخش انگلیسی آمده‌اند. اگر SQL Server روی پورت محلی `14333` در حال اجراست، همان را استفاده کنید. اگر کانتینر ندارید، با [compose.yaml](compose.yaml) یکی بالا بیاورید. برای اولین اجرا یک دیتابیس خالی به نام `balance_service` بسازید و آدرس، نام کاربر و رمز را با متغیرهای محیطی `BALANCE_DB_URL`، `BALANCE_DB_USER` و `BALANCE_DB_PASSWORD` به برنامه بدهید.

با پروفایل Spring به نام `db`، Flyway جدول‌ها را می‌سازد. اگر `BALANCE_DB_SEED_DEMO=true` باشد، حساب‌های A و B فقط در صورت نبودن ساخته می‌شوند. مانده‌های قبلی دست‌نخورده می‌مانند.

در نسخه JDBC، قفل حساب‌ها در SQL Server و به ترتیب ثابت گرفته می‌شود. ثبت درخواست و تغییر مانده‌ها در **همان تراکنش** انجام می‌شوند. اگر یکی از تغییرها شکست بخورد، هر دو بخش rollback می‌شوند. کلید یکتای شناسه تراکنش هم بین نمونه‌های مختلف سرویس مشترک است. در این پروفایل، شناسه‌ها به بزرگی و کوچکی حروف حساس‌اند، حداکثر ۱۲۸ واحد UTF-16 دارند و نباید با فاصله معمولی تمام شوند.

برای اجرای هر **۷۳ تست**، Docker را روشن کنید و `mvn -Pdb-it verify` را بزنید. Testcontainers برای ۱۱ تست دیتابیس یک SQL Server جداگانه راه می‌اندازد و مجوز ایمیج SQL Server را می‌پذیرد. برای این دستور لازم نیست اول دیتابیس دمو را بسازید.

### دموی MCP

پروفایل `mcp` ابزارهای زیر را روی **`http://127.0.0.1:8080/mcp`** فعال می‌کند. همه ابزارها از همان سرویس REST استفاده می‌کنند و برای دمو به کلید API مدل نیاز ندارند.

| ابزار | ورودی‌های اجباری |
| :---: | :---: |
| موجودی `get_balance` | `accountId` |
| واریز `credit` | `accountId`، `amount`، `transactionId` |
| برداشت `debit` | `accountId`، `amount`، `transactionId` |
| انتقال `transfer` | `sourceAccountId`، `destinationAccountId`، `amount`، `transactionId` |

مبلغ باید عدد صحیح مثبت داخل گیومه باشد، مثل `"200"`. برای عملیات جدید شناسه تازه بدهید. اگر پاسخ موفق به دستتان نرسید، با همان شناسه و ورودی‌ها دوباره درخواست بدهید. همان رسید برمی‌گردد و موجودی دوباره تغییر نمی‌کند. اگر ورودی‌ها یا نوع عملیات عوض شوند، استفاده از شناسه قبلی خطا می‌دهد. REST و MCP سابقه تراکنش مشترک دارند.

<div dir="ltr" align="left">

```powershell
mvn spring-boot:run "-Dspring-boot.run.profiles=mcp"
```

</div>

آدرس بالا را به یک کلاینت محلی با پشتیبانی از Streamable HTTP بدهید یا نمونه PowerShell را در پنجره دیگری اجرا کنید. دستور `tools/list` هر چهار ابزار را نشان می‌دهد. نمونه ابتدا ۲۰۰ واحد به A واریز می‌کند، ۱۰۰ واحد از A برمی‌دارد و سپس درخواست انتقال ۲۰۰ واحد از A به B را دو بار می‌فرستد. هر دو بار همان رسید برمی‌گردد و انتقال فقط یک بار انجام می‌شود. در اجرای تازه، موجودی نهایی A برابر `"900"` و B برابر `"700"` است. برای استفاده از SQL Server با همین ابزارها، ابتدا متغیرهای دیتابیس را تنظیم کنید و برنامه را با `db,mcp` اجرا کنید. [نمونه درخواست‌های PowerShell](#local-mcp-demo)

### طراحی

```mermaid
flowchart LR
    Caller["REST، MCP یا فراخواننده جاوا"] --> API["BalanceService"]
    API --> Service["InMemoryBalanceService"]
    API --> Jdbc["SqlServerBalanceService (پروفایل db)"]
    Jdbc --> Sql["جدول‌های حساب و تراکنش در SQL Server"]
    Service --> Registry["سابقه تراکنش‌های موفق"]
    Service --> Accounts["حساب‌ها با قفل مستقل"]
    Accounts --> Arithmetic["BalanceChange: اعتبارسنجی و محاسبه"]
```

| جزء | مسئولیت |
| :---: | :---: |
| `InMemoryBalanceService` | اعتبارسنجی شناسه‌ها، پیدا کردن حساب‌ها، تعیین ترتیب قفل‌های انتقال و هماهنگ‌کردن درخواست‌های تکراری. حساب‌های اولیه به سازنده داده می‌شوند و فهرست حساب‌ها بعد از ساخت ثابت می‌ماند. |
| `Account` | نگهداری موجودی و یک `ReentrantLock` برای هر حساب. خواندن، بررسی و نوشتن موجودی همان حساب با این قفل هماهنگ می‌شود. |
| `BalanceChange` | محاسبه مانده جدید، رد مبلغ صفر یا منفی و برداشت بیش از موجودی، و تشخیص سرریز با `Math.addExact`. |

#### انتقال و ترتیب گرفتن قفل‌ها

نمودار این بخش پیاده‌سازی حافظه‌ای را نشان می‌دهد. نسخه دیتابیسی نیز قفل حساب‌ها را به همین ترتیب می‌گیرد و با پایان تراکنش، قفل‌های دیتابیس آزاد می‌شوند.

فرض کنید هم‌زمان یک انتقال از A به B و یکی از B به A برسد. اگر هر درخواست اول قفل حساب مبدأ را بگیرد، ممکن است هرکدام قفلی را نگه دارد که دیگری منتظرش است. برای جلوگیری از این وضعیت، سرویس ترتیب قفل‌ها را از روی شناسه حساب تعیین می‌کند. در هر دو جهت، اول A قفل می‌شود و بعد B.

سرویس وقتی هر دو قفل را دارد، مانده جدید دو حساب را حساب می‌کند و فقط وقتی هر دو محاسبه موفق باشند، آن‌ها را می‌نویسد. مثلاً اگر کسر مبلغ از مبدأ ممکن باشد اما جمع مبلغ با مانده مقصد سرریز کند، موجودی هیچ حسابی عوض نمی‌شود. بلوک‌های `finally` قفل‌ها را به ترتیب معکوس آزاد می‌کنند، حتی اگر محاسبه به خطا بخورد.

```mermaid
flowchart TD
    Start["اعتبارسنجی شناسه‌ها و پیدا کردن هر دو حساب"] --> Locks["گرفتن هر دو قفل به ترتیب شناسه حساب"]
    Locks --> Calculate["محاسبه مانده جدید مبدأ و مقصد"]
    Calculate -->|"هر دو موفق"| Write["ثبت هر دو مانده"]
    Calculate -->|"یکی ناموفق"| Reject["گزارش خطا و حفظ هر دو مانده"]
    Write --> Release["آزاد کردن قفل‌ها به ترتیب معکوس"]
    Reject --> Release
```

`getBalance` برای خواندن موجودی، قفل همان حساب را می‌گیرد. اگر اول A و بعد B را بخوانید، ممکن است در فاصله دو فراخوانی یک انتقال کامل شود. بنابراین هر عدد مانده حساب خودش را در لحظه خواندن نشان می‌دهد.

#### شناسه تراکنش و ارسال دوباره

فرض کنید واریز انجام شده اما پاسخ به دست فراخواننده نرسیده است. می‌تواند همان درخواست را با همان شناسه دوباره بفرستد. اگر دو درخواست با یک شناسه هم‌زمان برسند، `ConcurrentHashMap.compute` باعث می‌شود بررسی سابقه آن شناسه به نوبت انجام شود. سرویس بعد از موفقیت، نوع عملیات، شناسه حساب‌ها و مبلغ را ذخیره می‌کند تا بتواند فرق بین تکرار همان درخواست و استفاده از شناسه برای کاری دیگر را تشخیص دهد.

| وضعیت شناسه تراکنش | رفتار |
| :---: | :---: |
| شناسه تازه | سرویس عملیات را اجرا می‌کند و اگر موفق شد، جزئیات را نگه می‌دارد. |
| همان درخواست قبلاً موفق شده | فراخوانی تمام می‌شود و پول دوباره جابه‌جا نمی‌شود. |
| شناسه یکی است ولی جزئیات فرق دارند | سرویس `IllegalArgumentException` می‌دهد و سابقه قبلی را نگه می‌دارد. |
| تلاش قبلی ناموفق بوده | شناسه هنوز قابل استفاده است. مثلاً برداشتی که به‌دلیل کمبود موجودی رد شده، ممکن است بعد از واریز موفق شود. |

![دو واریز هم‌زمان ۲۰۰ واحدی با شناسه tx-1. هر دو فراخوانی برمی‌گردند و موجودی فقط یک بار، از ۱۰۰۰ به ۱۲۰۰، افزایش می‌یابد.](docs/diagrams/concurrent-retry.gif)

*یکی از حالت‌های اجرای تست `concurrentRetriesWithSameTransactionIdCreditOnlyOnce`. همین قاعده برای برداشت و انتقال هم برقرار است.*

#### اعتبارسنجی

| شرط | رفتار سرویس |
| :---: | :---: |
| حساب ناشناخته، شناسه تهی یا خالی، مبلغ صفر یا منفی، یا انتقال به همان حساب | `IllegalArgumentException` |
| مبلغ برداشت یا انتقال بیشتر از موجودی مبدأ باشد | `IllegalStateException` |
| واریز یا انتقال باعث سرریز مانده از محدوده `long` شود | `ArithmeticException` |

مبلغ‌ها و مانده‌ها با واحدهای صحیح بیان می‌شوند. موجودی اولیه هر حساب باید مشخص و نامنفی باشد. شناسه تراکنش در محدوده یک نمونه سرویس تعریف می‌شود و فضای شناسه‌ها بین هر سه عملیات مشترک است.

### پوشش تست

داشبورد، وضعیت، زمان اجرا و خروجی JUnit هر تست را در سه بخش عادی، دیتابیس و MCP نشان می‌دهد. نسخهٔ آنلاین پس از انتشار موفق روی GitHub Pages در دسترس است. [داشبورد فارسی](https://maslri.github.io/concurrent-balance-service/fa/) · [داشبورد انگلیسی](https://maslri.github.io/concurrent-balance-service/en/) · [راهنمای اجرای محلی](dashboard/README.md#فارسی)

| مجموعه تست | تعداد اجرا | موارد بررسی |
| :---: | :---: | :---: |
| [BalanceChangeTest](src/test/java/interview/balance/BalanceChangeTest.java) | ۹ | محاسبه مانده، برداشت کل موجودی، مبلغ نامعتبر، کمبود موجودی و سرریز |
| [AccountTest](src/test/java/interview/balance/AccountTest.java) | ۲ | رقابت دو برداشت و ادامه عملیات حساب B در حالی که قفل A گرفته شده است |
| [InMemoryBalanceServiceTest](src/test/java/interview/balance/InMemoryBalanceServiceTest.java) | ۱۷ | پیدا کردن حساب، اعتبارسنجی، خطا و اتمیک بودن انتقال، انتقال‌های معکوس هم‌زمان، تکرار و تعارض شناسه، و ۳۰۰ عملیات ترکیبی با شناسه‌های متفاوت |
| [BalanceControllerTest](src/test/java/interview/balance/BalanceControllerTest.java) | ۱۹ | خواندن و نوشتن از REST، تکرار درخواست، اعتبارسنجی، پاسخ خطا و غیرفعال بودن پیش‌فرض MCP |
| [BalanceMcpTest](src/test/java/interview/balance/BalanceMcpTest.java) | ۱۵ | شروع ارتباط MCP، فهرست ابزارها، خواندن دقیق موجودی، تکرار عملیات، تعارض شناسه و ورودی نامعتبر |
| [SqlServerBalanceServiceIT](src/test/java/interview/balance/SqlServerBalanceServiceIT.java) | ۱۱ | اجرای REST و MCP روی SQL Server، تکرار هم‌زمان انتقال از MCP، نمونه‌های مستقل سرویس، رقابت و rollback پس از خطای نوشتن مانده مقصد |

در تست‌های هم‌زمان، نخ‌ها با `CountDownLatch` از یک نقطه آماده شروع می‌شوند. تست با `Future.get` تا مهلت مشخصی منتظر نتیجه می‌ماند و بعد مانده‌ها را می‌خواند. در یکی از تست‌ها، عمداً قفل A را نگه می‌داریم تا ببینیم آیا واریز به B پیش از آزاد شدن آن تمام می‌شود. GIFها چند ترتیب ممکن را نشان می‌دهند و نتیجه واقعی را JUnit بررسی می‌کند.

### ملاحظات طراحی

- **درخواست‌ها کجا منتظر می‌مانند؟** تغییرات یک حساب شلوغ به نوبت انجام می‌شوند و هر انتقال دو قفل می‌گیرد. گاهی حتی دو شناسه متفاوت هم منتظر هم می‌مانند، چون هر دو در یک بخش از جدول هش تراکنش‌ها قرار گرفته‌اند.
- **چه چیزهایی در حافظه می‌مانند؟** در حالت حافظه‌ای، هر نمونه سرویس مانده‌ها و شناسه‌های موفق خودش را دارد و با راه‌اندازی دوباره هر دو از دست می‌روند. در هر دو حالت سابقه با تعداد تراکنش‌های موفق بزرگ می‌شود. پیش از پاک کردن سابقه‌های قدیمی باید بازه مجاز ارسال دوباره درخواست را مشخص کنیم.
- **SQL Server چه چیزی اضافه می‌کند؟** اگر چند نمونه سرویس به یک دیتابیس وصل باشند، مانده‌ها و سابقه تراکنش را مشترک می‌بینند. پایداری داده‌ها در ازای هزینه اتصال و قفل‌های دیتابیس به دست می‌آید.
- **تست‌ها چه چیزی را می‌سنجند؟** درستی نتیجه و به پایان رسیدن عملیات هم‌زمان. برای اندازه‌گیری توان عملیاتی و تأخیر، بنچمارک جدا لازم است.

### پرسش و پاسخ پروژه

این پرسش‌ها از بخش‌های README و بررسی فنی صورت‌مسئله آمده‌اند.

| سؤال صورت‌مسئله | پاسخ در این پروژه |
| :---: | :---: |
| **ساختار کلی راهکار چیست؟ اجزای اصلی سیستم چه هستند؟** | فراخواننده جاوا و کنترلر REST هر دو با `BalanceService` کار می‌کنند. حالت پیش‌فرض از `InMemoryBalanceService` و پروفایل `db` از `SqlServerBalanceService` استفاده می‌کند. کنترلر مسئول HTTP است، `BalanceChange` مبلغ و مانده را بررسی و محاسبه می‌کند و پیاده‌سازی سرویس تغییر مانده و سابقه تراکنش‌ها را مدیریت می‌کند. [نمودار طراحی](#طراحی) |
| **Thread safety را چطور تضمین کردید و چرا این روش را انتخاب کردید؟** | در نسخه حافظه‌ای هر حساب `ReentrantLock` خودش را دارد. در SQL Server خواندن و تغییر مانده زیر قفل دیتابیس و در یک تراکنش انجام می‌شود تا چند نمونه برنامه هم هماهنگ باشند. خواندن، بررسی و نوشتن مانده با همان قفل محافظت می‌شوند. قفل سراسری باعث می‌شد حساب‌های مستقل هم منتظر یکدیگر بمانند. |
| **در عملیات هم‌زمان روی یک حساب چه اتفاقی می‌افتد؟** | یکی اول تغییر را انجام می‌دهد و دیگری پس از پایان آن عملیات، موجودی را می‌خواند. اگر حساب ۱۰۰۰ واحد داشته باشد و دو برداشت مستقل ۷۰۰ واحدی برسند، دقیقاً یکی موفق می‌شود و ۳۰۰ واحد می‌ماند. اینکه کدام درخواست اول اجرا شود به زمان‌بندی بستگی دارد. |
| **چطور جلوی اجرای دوباره تراکنش را می‌گیرید؟ اگر چند نسخه هم‌زمان برسند چه می‌شود؟** | در حالت حافظه‌ای، `ConcurrentHashMap.compute` درخواست‌های یک شناسه را هماهنگ می‌کند. در SQL Server، کلید یکتا جلوی ثبت دوباره را می‌گیرد و رکورد شناسه با تغییر مانده‌ها commit می‌شود. درخواست هم‌زمان یا رکورد موفق را می‌بیند یا در رقابت درج می‌بازد و پس از rollback آن را می‌خواند. درخواست یکسان دوباره اثر نمی‌گذارد، اطلاعات متفاوت موجب تعارض می‌شود و عملیات ناموفق شناسه را مصرف نمی‌کند. |
| **چطور اتمیک بودن انتقال را تضمین کردید؟ اگر عملیات شکست بخورد چه می‌شود؟** | مانده جدید هر دو حساب پیش از نوشتن محاسبه می‌شود. حالت حافظه‌ای هر دو قفل را تا ثبت مانده‌ها نگه می‌دارد. در SQL Server، دو به‌روزرسانی و رکورد تراکنش در یک تراکنش‌اند. اگر نوشتن مانده مقصد شکست بخورد، نوشتن مانده مبدأ و درج رکورد هم برمی‌گردند. یک تست دیتابیسی همین خرابی را عمداً ایجاد می‌کند. |
| **آیا deadlock ممکن است؟ چه شرایطی باعث آن می‌شود و چطور جلویش را می‌گیرید؟** | اگر انتقال A به B اول A را قفل کند و انتقال B به A اول B را، هرکدام می‌تواند در انتظار دیگری بماند. هر دو جهت قفل‌ها را به ترتیب صعودی شناسه می‌گیرند تا این چرخه در نسخه حافظه‌ای شکل نگیرد. در SQL Server ممکن است عملیات دیگر دیتابیس باعث deadlock شود. SQL Server یکی از تراکنش‌ها را rollback می‌کند و برنامه فعلاً خطا را به فراخواننده می‌رساند. |
| **اگر مبدأ و مقصد یک حساب باشند چه می‌شود؟** | سرویس پیش از تغییر مانده یا ثبت شناسه موفق درخواست را رد می‌کند. REST پاسخ `400` با کد `SAME_ACCOUNT_TRANSFER` می‌دهد تا فراخواننده متوجه اشتباه مقصد شود. |
| **برای سناریوهای حساس چه تست‌هایی دارید؟** | تست‌ها رقابت روی یک حساب، ادامه کار حساب مستقل، عملیات ترکیبی روی چند حساب، ارسال دوباره هر سه نوع درخواست و rollback پس از نوشتن مانده مبدأ را بررسی می‌کنند. [جدول پوشش تست](#پوشش-تست) |

#### چرا از زیرساخت‌های اختیاری استفاده کردید؟

| فناوری | چرا انتخاب شد و چه مشکلی را حل می‌کند؟ | هزینه |
| :---: | :---: | :---: |
| **REST** | ارزیاب می‌تواند با یک ابزار HTTP، خود سرویس و رفتار درخواست تکراری را امتحان کند. | اعتبارسنجی ورودی، نگاشت خطا و تست قرارداد HTTP هم لازم می‌شوند. |
| **SQL Server و Flyway** | با SQL Server مانده‌ها و سابقه تراکنش بعد از راه‌اندازی دوباره برنامه باقی می‌مانند و بین نمونه‌های سرویس مشترک‌اند. Flyway ساخت همان جدول‌ها را در یک دیتابیس خالی تکرارپذیر می‌کند. | اتصال، قفل‌های دیتابیس، migration و رشد سابقه نیاز به مدیریت دارند. |
| **MCP** | یک کلاینت محلی می‌تواند موجودی بگیرد و واریز، برداشت و انتقال را از همان سرویس REST انجام دهد. | یک رابط ارتباطی و وابستگی اضافه دارد. مسیر تا زمان فعال‌کردن پروفایل `mcp` خاموش است. |
| **Docker Compose و Testcontainers** | Compose بالا آوردن SQL Server محلی را ساده می‌کند. Testcontainers هم برای تست SQL و رفتار واقعی تراکنش، یک SQL Server جداگانه می‌سازد. | مجموعه تست دیتابیس به Docker و دریافت ایمیج در اولین اجرا نیاز دارد. ۶۲ تست پیش‌فرض بدون آن اجرا می‌شوند. |

**چه بخش‌هایی انجام شدند، چه چیزهایی باقی مانده و با زمان بیشتر چطور ادامه می‌دادید؟** عملیات اصلی از REST و MCP، هر دو روش ذخیره‌سازی و تست‌های رقابت و خطا پیاده شده‌اند. Redis، Kafka، احراز هویت و بنچمارک در محدوده این نسخه نیستند. در ادامه ابتدا برای خطاهای گذرای دیتابیس سیاست retry تعریف می‌کردم، بعد کارایی یک حساب پرترافیک را با بار پخش‌شده بین چند حساب مقایسه می‌کردم. محدودیت‌های نگهداری سابقه و محل انتظار درخواست‌ها در [ملاحظات طراحی](#ملاحظات-طراحی) آمده‌اند.

</div>
