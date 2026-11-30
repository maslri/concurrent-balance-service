# Concurrent Balance Service

[English](#english) · [فارسی](#فارسی)

## English

This Java 21 project handles credits, withdrawals, and transfers in memory. In the first test below, two requests each try to withdraw 700 from an account that holds 1,000. Either request can go first. One succeeds, the other is declined, and the account ends at 300.

| What happens? | What the service does |
| --- | --- |
| Two requests try to spend the same funds | Each checks the balance when it gets the account lock. The later request sees whatever funds are left. |
| A transfer fails a check or would overflow the destination balance | Both accounts keep their existing balances. |
| A caller retries a successful request with the same details | The call succeeds and leaves the balances as they are. |
| A caller reuses a successful transaction ID with different details | The service reports a conflict. |

[Build and run tests](#build-and-run-tests) · [Design](#design) · [Test coverage](#test-coverage) · [Trade-offs](#trade-offs)

![Concurrent debit test walkthrough: two requests withdraw 700 from an account with 1,000. One succeeds, one is rejected, and the final balance is 300.](docs/diagrams/concurrent-debit.gif)

*One possible run of `onlyOneOfTwoConcurrentDebitsSucceeds`.*

### Build and run tests

You’ll need **JDK 21** and **Maven 3.6.3 or later**. Open a terminal in the folder with [pom.xml](pom.xml) and run the commands below. Maven may download dependencies the first time.

```sh
mvn -v
mvn test
mvn package
```

Check that `mvn -v` reports Java 21. Run `mvn test` to run the **28 test cases**. If you also want the JAR, `mvn package` runs the tests and writes it to `target/balance-service-0.1.0-SNAPSHOT.jar`. Maven and the JDK are enough to run the suite.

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

[BalanceApplication](src/main/java/interview/balance/BalanceApplication.java) starts Spring Boot, and the Boot Maven plugin packages the JAR. The example and tests call the Java [BalanceService](src/main/java/interview/balance/BalanceService.java) interface directly.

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
| --- | --- |
| New ID | Run the operation and save its details if it succeeds. |
| Same request as a prior success | Return without moving money again. |
| Same ID, different details | Throw `IllegalArgumentException` and keep the original record. |
| Previous attempt failed | Leave the ID available. For example, a withdrawal that failed for lack of funds can succeed after a deposit. |

![Retry test walkthrough: two identical credits share tx-1. The first successful execution adds 200 to 1,000 and the retry returns without a second credit.](docs/diagrams/concurrent-retry.gif)

*One possible run of `concurrentRetriesWithSameTransactionIdCreditOnlyOnce`. Withdrawals and transfers follow the same rule.*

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

In the concurrency tests, latches let the workers start from a shared checkpoint. The tests wait for their results with a timeout before checking the balances. One test deliberately holds A’s lock and checks that a separate worker can credit B before A’s lock is released. The GIFs show possible run orders, while JUnit checks what actually happened.

### Trade-offs

- **Where requests can wait.** A busy account processes its updates one at a time. Transfers hold two account locks. Even requests with different IDs can briefly wait for each other if those IDs land in the same internal bucket of the transaction map.
- **What stays in memory.** Each service instance holds its own balances and successful transaction IDs. Restarting it clears both. The records grow with the number of successful IDs. Before deleting old records, we’d need to agree on how long callers may retry, because an ID can execute again once its record is gone.
- **What a durable version would need.** To share state across instances and survive restarts, the balance updates and a transaction record with a unique ID could be committed together in one database transaction.
- **What we measured.** The tests check results and whether the concurrent work finishes. Throughput and latency would need a separate benchmark.

---

## فارسی

این پروژه با **Java 21** واریز، برداشت و انتقال وجه را در حافظه مدیریت می‌کند. برای دیدن مسئله اصلی، از تست زیر شروع کنید. دو درخواست هم‌زمان می‌خواهند هرکدام ۷۰۰ واحد از حسابی با موجودی ۱۰۰۰ برداشت کنند. هرکدام زودتر قفل را بگیرد برداشت می‌کند. درخواست دیگر رد می‌شود و ۳۰۰ واحد در حساب می‌ماند.

| سناریو | رفتار سرویس |
| --- | --- |
| دو درخواست از یک موجودی برداشت می‌کنند | هر درخواست وقتی قفل را گرفت، مانده همان لحظه را می‌بیند و با همان عدد تصمیم می‌گیرد. |
| انتقال رد می‌شود یا موجودی مقصد سرریز می‌کند | موجودی هیچ‌کدام از حساب‌ها تغییر نمی‌کند. |
| درخواست موفق دوباره با همان شناسه و اطلاعات می‌رسد | فراخوانی بدون خطا تمام می‌شود و پول دوباره جابه‌جا نمی‌شود. |
| شناسه یک تراکنش موفق برای درخواستی متفاوت استفاده می‌شود | سرویس درخواست جدید را به‌دلیل تعارض رد می‌کند. |

[ساخت و اجرای تست](#ساخت-و-اجرای-تست) · [طراحی](#طراحی) · [پوشش تست](#پوشش-تست) · [محدودیت‌های طراحی](#ملاحظات-طراحی)

![دو برداشت هم‌زمان ۷۰۰ واحدی از موجودی ۱۰۰۰. یکی موفق می‌شود، دیگری رد می‌شود و مانده نهایی ۳۰۰ است.](docs/diagrams/concurrent-debit.gif)

*یکی از حالت‌هایی که در تست `onlyOneOfTwoConcurrentDebitsSucceeds` ممکن است رخ دهد.*

### ساخت و اجرای تست

برای اجرا **JDK 21** و **Maven 3.6.3 یا بالاتر** کافی است. ترمینال را در پوشه [pom.xml](pom.xml) باز کنید. بار اول ممکن است Maven بعضی وابستگی‌ها را دانلود کند.

```sh
mvn -v
mvn test
mvn package
```

اول ببینید که `mvn -v` نسخه ۲۱ جاوا را نشان می‌دهد. با `mvn test` می‌توانید **۲۸ مورد تست** را اجرا کنید. اگر فایل JAR هم می‌خواهید، `mvn package` تست‌ها را اجرا می‌کند و فایل `target/balance-service-0.1.0-SNAPSHOT.jar` را می‌سازد.

برای استفاده از سرویس در جاوا، یک [InMemoryBalanceService](src/main/java/interview/balance/InMemoryBalanceService.java) با موجودی‌های اولیه بسازید و همان نمونه را برای درخواست‌های بعدی نگه دارید. در مثال زیر درخواست انتقال دو بار فرستاده می‌شود و در نهایت مانده A برابر ۸۰۰ و مانده B برابر ۷۰۰ است.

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

[BalanceApplication](src/main/java/interview/balance/BalanceApplication.java) برنامه را با Spring Boot راه می‌اندازد و پلاگین Spring Boot در Maven فایل JAR را بسته‌بندی می‌کند. مثال بالا و تست‌ها متدهای [BalanceService](src/main/java/interview/balance/BalanceService.java) را مستقیم از جاوا صدا می‌زنند.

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
| --- | --- |
| شناسه تازه | سرویس عملیات را اجرا می‌کند و اگر موفق شد، جزئیات را نگه می‌دارد. |
| همان درخواست قبلاً موفق شده | فراخوانی تمام می‌شود و پول دوباره جابه‌جا نمی‌شود. |
| شناسه یکی است ولی جزئیات فرق دارند | سرویس `IllegalArgumentException` می‌دهد و سابقه قبلی را نگه می‌دارد. |
| تلاش قبلی ناموفق بوده | شناسه هنوز قابل استفاده است. مثلاً برداشتی که به‌دلیل کمبود موجودی رد شده، ممکن است بعد از واریز موفق شود. |

![دو واریز هم‌زمان ۲۰۰ واحدی با شناسه tx-1. هر دو فراخوانی برمی‌گردند و موجودی فقط یک بار، از ۱۰۰۰ به ۱۲۰۰، افزایش می‌یابد.](docs/diagrams/concurrent-retry.gif)

*یکی از حالت‌های اجرای تست `concurrentRetriesWithSameTransactionIdCreditOnlyOnce`. همین قاعده برای برداشت و انتقال هم برقرار است.*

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

در تست‌های هم‌زمان، نخ‌ها با `CountDownLatch` از یک نقطه آماده شروع می‌شوند. تست با `Future.get` تا مهلت مشخصی منتظر نتیجه می‌ماند و بعد مانده‌ها را می‌خواند. در یکی از تست‌ها، عمداً قفل A را نگه می‌داریم تا ببینیم آیا واریز به B پیش از آزاد شدن آن تمام می‌شود. GIFها چند ترتیب ممکن را نشان می‌دهند و نتیجه واقعی را JUnit بررسی می‌کند.

### ملاحظات طراحی

- **درخواست‌ها کجا منتظر می‌مانند؟** تغییرات یک حساب شلوغ به نوبت انجام می‌شوند و هر انتقال دو قفل می‌گیرد. گاهی حتی دو شناسه متفاوت هم منتظر هم می‌مانند، چون هر دو در یک بخش از جدول هش تراکنش‌ها قرار گرفته‌اند.
- **چه چیزهایی در حافظه می‌مانند؟** هر نمونه سرویس مانده‌ها و شناسه‌های موفق خودش را دارد. با راه‌اندازی دوباره، هر دو از دست می‌روند. سابقه هم با تعداد تراکنش‌های موفق بزرگ می‌شود. پیش از پاک کردن سابقه‌های قدیمی باید مشخص کنیم تا چه زمانی می‌شود درخواست را دوباره فرستاد، چون بعد از حذف سابقه، همان شناسه ممکن است دوباره اجرا شود.
- **برای نسخه پایدار چه چیزی لازم است؟** اگر چند نمونه سرویس داشته باشیم و بخواهیم داده‌ها بعد از راه‌اندازی دوباره باقی بمانند، می‌توانیم تغییر مانده‌ها و ثبت شناسه یکتای تراکنش را در یک تراکنش پایگاه داده انجام دهیم.
- **تست‌ها چه چیزی را می‌سنجند؟** درستی نتیجه و به پایان رسیدن عملیات هم‌زمان. برای اندازه‌گیری توان عملیاتی و تأخیر، بنچمارک جدا لازم است.
