# Concurrent Balance Service

[English](#english) · [فارسی](#فارسی)

## English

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

### Build and run tests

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

### Design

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

#### Transfer and lock order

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

#### Transaction IDs and retries

`ConcurrentHashMap.compute` coordinates requests for the same transaction ID. An unseen ID runs the operation and records the request after success. A simultaneous duplicate observes the recorded request once the first successful operation finishes. Each record includes the operation, source or target account, transfer destination when applicable, and amount.

| State of the transaction ID | Behavior |
| --- | --- |
| Unseen | Execute the operation and record the request on success. |
| Successful, identical request | Return normally without reapplying the operation. |
| Successful, different request | Throw `IllegalArgumentException`; keep the original record. |
| Previous attempt failed | The failure leaves no success record. A retry can execute if the request can now succeed. |

![Retry test walkthrough: two identical credits share tx-1. The first successful execution adds 200 to 1,000 and the retry returns without a second credit.](docs/diagrams/concurrent-retry.gif)

*Illustrated schedule for `concurrentRetriesWithSameTransactionIdCreditOnlyOnce`. The same retry policy applies to debit and transfer.*

#### Validation

| Condition | Service behavior |
| --- | --- |
| Unknown account, null or blank operational ID, nonpositive amount, or transfer to the same account | `IllegalArgumentException` |
| Debit or transfer exceeds the source balance | `IllegalStateException` |
| Credit or transfer would overflow a `long` balance | `ArithmeticException` |

Balances and amounts use integer units. Initial balances must be present and nonnegative. Transaction IDs are scoped to a service instance and shared across all three write operations.

### Test coverage

| Suite | Invocations | What it checks |
| --- | ---: | --- |
| [BalanceChangeTest](src/test/java/interview/balance/BalanceChangeTest.java) | 9 | Arithmetic, exact withdrawal, invalid amounts, insufficient funds, and overflow |
| [AccountTest](src/test/java/interview/balance/AccountTest.java) | 2 | Competing withdrawals and progress on account B while account A is locked |
| [InMemoryBalanceServiceTest](src/test/java/interview/balance/InMemoryBalanceServiceTest.java) | 17 | Account routing, validation, transfer failure and atomicity, opposite-direction transfers, retries, ID conflicts, and 300 mixed operations with distinct IDs |

Concurrent tests coordinate the start with latches and use bounded waits on worker futures before reading balances. The account independence test holds A's lock while a separate worker credits B. The animations illustrate possible schedules; actual outcomes are checked by JUnit.

### Trade-offs

- **Per-account locks.** Independent accounts have separate locks, while a busy account serializes its updates. Transfers hold two locks briefly. The transaction registry can also delay distinct IDs that contend for the same internal hash bin while a callback is running.
- **In-memory state.** Account balances and successful IDs live in one service instance. A restart loses both, and another instance has its own state. The registry grows with the number of successful IDs. Evicting records would require an explicit retry window, since an expired retry could be applied again.
- **Durable deployment.** For a multi-instance service that must survive restarts, a follow-up design would commit the balance changes and a uniquely constrained transaction record in one database transaction.
- **Performance evidence.** The tests check correctness and completion under controlled concurrency. No throughput or latency benchmark is included.

---

## فارسی

سرویس مدیریت موجودی حساب با **Java 21** برای واریز، برداشت و انتقال وجه. هر حساب قفل مستقل دارد. انتقال هر دو موجودی را به‌صورت اتمیک تغییر می‌دهد و تکرار یک درخواست موفق با همان شناسه، در همان نمونه سرویس فقط یک بار اثر می‌گذارد.

| سناریو | رفتار سرویس |
| --- | --- |
| دو برداشت هم‌زمان از یک حساب | هر برداشت موجودی را زیر قفل حساب بررسی می‌کند. اگر مانده کافی نباشد، برداشت رد می‌شود. |
| انتقال با خطای اعتبارسنجی یا سرریز | موجودی هر دو حساب روی مقدار قبلی می‌ماند. |
| تکرار یک درخواست موفق با همان اطلاعات | سرویس بدون خطا برمی‌گردد و موجودی دوباره تغییر نمی‌کند. |
| استفاده از شناسه‌ یک تراکنش موفق برای درخواستی متفاوت | درخواست جدید به‌دلیل تعارض رد می‌شود. |

[ساخت و اجرای تست](#ساخت-و-اجرای-تست) · [طراحی](#طراحی) · [پوشش تست](#پوشش-تست) · [محدودیت‌های طراحی](#ملاحظات-طراحی)

![دو برداشت هم‌زمان ۷۰۰ واحدی از موجودی ۱۰۰۰. یکی موفق می‌شود، دیگری رد می‌شود و مانده نهایی ۳۰۰ است.](docs/diagrams/concurrent-debit.gif)

*یک ترتیب اجرای ممکن برای تست `onlyOneOfTwoConcurrentDebitsSucceeds`. هرکدام از دو نخ ممکن است قفل را اول بگیرد.*

### ساخت و اجرای تست

از **JDK 21** و **Maven 3.6.3 یا بالاتر** استفاده کنید. دستورها را در پوشه‌ای اجرا کنید که [pom.xml](pom.xml) در آن قرار دارد. اولین ساخت ممکن است برای دریافت وابستگی‌ها به اینترنت نیاز داشته باشد.

```sh
mvn -v
mvn test
mvn package
```

در خروجی `mvn -v` باید Java 21 را ببینید. `mvn package` تست‌ها را اجرا می‌کند و فایل `target/balance-service-0.1.0-SNAPSHOT.jar` را می‌سازد. مجموعه فعلی **۲۸ اجرای تست** دارد و برای اجرای آن به سرویس بیرونی یا تنظیمات محیطی پروژه نیاز نیست.

رابط عمومی پروژه [BalanceService](src/main/java/interview/balance/BalanceService.java) است. یک نمونه از سرویس بسازید و برای فراخوانی‌های مرتبط از همان نمونه استفاده کنید:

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

Spring Boot نقطه ورود برنامه و بسته‌بندی Maven را فراهم می‌کند. کلاس [BalanceApplication](src/main/java/interview/balance/BalanceApplication.java) محیط Spring را راه‌اندازی می‌کند. فراخواننده‌ها و تست‌ها سرویس حافظه‌ای را مستقیم، با موجودی‌های اولیه خودشان، می‌سازند. رابط سرویس از نوع Java API است.

### طراحی

```mermaid
flowchart LR
    Caller["فراخواننده یا تست JUnit"] --> API["BalanceService"]
    API --> Service["InMemoryBalanceService"]
    Service --> Registry["سابقه تراکنش‌های موفق"]
    Service --> Accounts["حساب‌ها با قفل مستقل"]
    Accounts --> Arithmetic["BalanceChange: اعتبارسنجی و محاسبه"]
```

| جزء | مسئولیت |
| --- | --- |
| `InMemoryBalanceService` | اعتبارسنجی شناسه‌ها، پیدا کردن حساب‌ها، تعیین ترتیب قفل‌های انتقال و هماهنگ‌کردن درخواست‌های تکراری. حساب‌های اولیه به سازنده داده می‌شوند و فهرست حساب‌ها بعد از ساخت ثابت می‌ماند. |
| `Account` | نگهداری موجودی و یک `ReentrantLock` برای هر حساب. خواندن، بررسی و نوشتن موجودی همان حساب با این قفل هماهنگ می‌شود. |
| `BalanceChange` | محاسبه مانده جدید، رد مبلغ صفر یا منفی و برداشت بیش از موجودی، و تشخیص سرریز با `Math.addExact`. |

#### انتقال و ترتیب گرفتن قفل‌ها

انتقال، فارغ از جهت آن، هر دو قفل را به ترتیب صعودی شناسه حساب‌ها می‌گیرد. انتقال از A به B و از B به A هر دو اول قفل A و بعد قفل B را می‌گیرند. این ترتیب از چرخه انتظار بین انتقال‌ها جلوگیری می‌کند. در حالی که هر دو قفل گرفته شده‌اند، مانده جدید مبدأ و مقصد در دو متغیر محلی محاسبه می‌شوند. هر دو مانده فقط بعد از موفقیت هر دو محاسبه ثبت می‌شوند. قفل‌ها با `finally` و به ترتیب معکوس آزاد می‌شوند، حتی وقتی محاسبه خطا بدهد.

```mermaid
flowchart TD
    Start["اعتبارسنجی شناسه‌ها و پیدا کردن هر دو حساب"] --> Locks["گرفتن هر دو قفل به ترتیب شناسه حساب"]
    Locks --> Calculate["محاسبه مانده جدید مبدأ و مقصد"]
    Calculate -->|"هر دو موفق"| Write["ثبت هر دو مانده"]
    Calculate -->|"یکی ناموفق"| Reject["گزارش خطا و حفظ هر دو مانده"]
    Write --> Release["آزاد کردن قفل‌ها به ترتیب معکوس"]
    Reject --> Release
```

هر فراخوانی `getBalance` قفل همان حساب را می‌گیرد. دو فراخوانی جدا ممکن است مانده‌ها را در دو لحظه متفاوت بخوانند، پس هر نتیجه فقط وضعیت همان حساب را نشان می‌دهد.

#### شناسه تراکنش و ارسال دوباره

`ConcurrentHashMap.compute` درخواست‌های دارای یک شناسه تراکنش را هماهنگ می‌کند. برای شناسه تازه، عملیات اجرا می‌شود و مشخصات درخواست بعد از موفقیت ثبت می‌شوند. اگر درخواست تکراری هم‌زمان برسد، پس از تکمیل اجرای موفق، سابقه ثبت‌شده را می‌بیند. هر سابقه شامل نوع عملیات، شناسه حساب یا مبدأ، شناسه مقصد در انتقال، و مبلغ است.

| وضعیت شناسه تراکنش | رفتار |
| --- | --- |
| شناسه تازه | عملیات اجرا می‌شود و در صورت موفقیت، مشخصات ثبت می‌شوند. |
| سابقه موفق با اطلاعات یکسان | سرویس بدون تکرار اثر عملیات برمی‌گردد. |
| سابقه موفق با اطلاعات متفاوت | `IllegalArgumentException` رخ می‌دهد و سابقه اصلی حفظ می‌شود. |
| تلاش قبلی ناموفق بوده | رکورد موفقی ثبت نشده است. ارسال دوباره می‌تواند در صورت فراهم شدن شرایط موفق شود. |

![دو واریز هم‌زمان ۲۰۰ واحدی با شناسه tx-1. هر دو فراخوانی برمی‌گردند و موجودی فقط یک بار، از ۱۰۰۰ به ۱۲۰۰، افزایش می‌یابد.](docs/diagrams/concurrent-retry.gif)

*یک ترتیب اجرای ممکن برای تست `concurrentRetriesWithSameTransactionIdCreditOnlyOnce`. همین قاعده برای برداشت و انتقال هم برقرار است.*

#### اعتبارسنجی

| شرط | رفتار سرویس |
| --- | --- |
| حساب ناشناخته، شناسه تهی یا خالی، مبلغ صفر یا منفی، یا انتقال به همان حساب | `IllegalArgumentException` |
| مبلغ برداشت یا انتقال بیشتر از موجودی مبدأ باشد | `IllegalStateException` |
| واریز یا انتقال باعث سرریز مانده از محدوده `long` شود | `ArithmeticException` |

مبلغ‌ها و مانده‌ها با واحدهای صحیح بیان می‌شوند. موجودی اولیه هر حساب باید مشخص و نامنفی باشد. شناسه تراکنش در محدوده یک نمونه سرویس تعریف می‌شود و فضای شناسه‌ها بین هر سه عملیات مشترک است.

### پوشش تست

| مجموعه تست | تعداد اجرا | موارد بررسی |
| --- | ---: | --- |
| [BalanceChangeTest](src/test/java/interview/balance/BalanceChangeTest.java) | ۹ | محاسبه مانده، برداشت کل موجودی، مبلغ نامعتبر، کمبود موجودی و سرریز |
| [AccountTest](src/test/java/interview/balance/AccountTest.java) | ۲ | رقابت دو برداشت و ادامه عملیات حساب B در حالی که قفل A گرفته شده است |
| [InMemoryBalanceServiceTest](src/test/java/interview/balance/InMemoryBalanceServiceTest.java) | ۱۷ | پیدا کردن حساب، اعتبارسنجی، خطا و اتمیک بودن انتقال، انتقال‌های معکوس هم‌زمان، تکرار و تعارض شناسه، و ۳۰۰ عملیات ترکیبی با شناسه‌های متفاوت |

تست‌ها شروع کارها را با `CountDownLatch` هماهنگ می‌کنند و پیش از خواندن مانده نهایی، با `Future.get` تا مهلت مشخصی منتظر نتیجه نخ‌ها می‌مانند. تست استقلال حساب‌ها قفل A را نگه می‌دارد و در یک نخ دیگر به B واریز می‌کند. GIFها ترتیب‌های ممکن را نشان می‌دهند و JUnit نتیجه واقعی اجرا را بررسی می‌کند.

### ملاحظات طراحی

- **قفل جدا برای هر حساب.** حساب‌های مستقل قفل‌های جدا دارند و تغییرهای یک حساب پرترافیک به نوبت اجرا می‌شوند. انتقال هم‌زمان دو قفل می‌گیرد. شناسه‌های متفاوت هم ممکن است اگر در یک بخش داخلی از جدول هش قرار بگیرند، هنگام اجرای تابع `compute` موقتاً منتظر بمانند.
- **نگهداری وضعیت در حافظه.** مانده‌ها و سابقه تراکنش‌های موفق به یک نمونه سرویس محدودند. با راه‌اندازی دوباره از دست می‌روند و هر نمونه سابقه خودش را دارد. حافظه مورد نیاز با تعداد شناسه‌های موفق رشد می‌کند. پاک کردن سابقه به یک بازه معتبر برای retry نیاز دارد، چون درخواست منقضی‌شده ممکن است دوباره اعمال شود.
- **استقرار پایدار.** برای چند نمونه سرویس و حفظ وضعیت پس از راه‌اندازی دوباره، می‌توان تغییر مانده‌ها و ثبت شناسه تراکنش با قید یکتایی را در یک تراکنش پایگاه داده انجام داد.
- **ارزیابی کارایی.** تست‌ها درستی و کامل شدن عملیات را در سناریوهای هم‌زمان بررسی می‌کنند. این پروژه بنچمارک توان عملیاتی یا تأخیر ندارد.
