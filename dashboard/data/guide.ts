export const sections = [
  { id: "start", blocks: [
    "git clone https://github.com/maslri/concurrent-balance-service.git\nSet-Location concurrent-balance-service\nmvn -v\nmvn spring-boot:run \"-Dspring-boot.run.arguments=--server.address=127.0.0.1\"",
    "Invoke-RestMethod 'http://127.0.0.1:9090/api/v1/accounts/A/balance'",
  ] },
  { id: "modes", blocks: [
    "mvn spring-boot:run \"-Dspring-boot.run.profiles=inmemory\"\nmvn spring-boot:run \"-Dspring-boot.run.profiles=db\"\nmvn spring-boot:run \"-Dspring-boot.run.profiles=mcp\"\nmvn spring-boot:run \"-Dspring-boot.run.profiles=db,mcp\"",
    "mvn package\njava -jar target/balance-service-0.1.0-SNAPSHOT.jar --spring.profiles.active=mcp",
  ] },
  { id: "sql-server", blocks: [
    "if (-not (Test-Path .env)) { Copy-Item .env.example .env }",
    "docker compose up -d sqlserver\ndocker compose logs -f sqlserver",
    "docker compose exec sqlserver /opt/mssql-tools18/bin/sqlcmd -S localhost -U sa -C",
    "CREATE DATABASE balance_service;\nGO\nEXIT",
    "mvn spring-boot:run \"-Dspring-boot.run.profiles=db\"",
  ] },
  { id: "rest", blocks: [
    "$api = 'http://127.0.0.1:9090/api/v1'\nInvoke-RestMethod \"$api/accounts/A/balance\"\n\n$credit = @{ amount = 200; transactionId = 'guide-rest-credit-1' } | ConvertTo-Json\n(Invoke-WebRequest \"$api/accounts/A/credits\" -Method Post -ContentType 'application/json' -Body $credit).StatusCode\n\n$debit = @{ amount = 100; transactionId = 'guide-rest-debit-1' } | ConvertTo-Json\n(Invoke-WebRequest \"$api/accounts/A/debits\" -Method Post -ContentType 'application/json' -Body $debit).StatusCode",
    "$transfer = @{\n    sourceAccountId = 'A'\n    destinationAccountId = 'B'\n    amount = 200\n    transactionId = 'guide-rest-transfer-1'\n} | ConvertTo-Json\n1..2 | ForEach-Object {\n    (Invoke-WebRequest \"$api/transfers\" -Method Post -ContentType 'application/json' -Body $transfer).StatusCode\n}\nInvoke-RestMethod \"$api/accounts/A/balance\"\nInvoke-RestMethod \"$api/accounts/B/balance\"",
  ] },
  { id: "mcp", blocks: [
    "$mcp = @{\n    Uri = 'http://127.0.0.1:9090/mcp'\n    Method = 'Post'\n    ContentType = 'application/json'\n    Headers = @{\n        Accept = 'application/json, text/event-stream'\n        'MCP-Protocol-Version' = '2025-03-26'\n    }\n}\nInvoke-RestMethod @mcp -Body '{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{},\"clientInfo\":{\"name\":\"guide\",\"version\":\"1.0\"}}}'\nInvoke-RestMethod @mcp -Body '{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}' | Out-Null\n(Invoke-RestMethod @mcp -Body '{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/list\"}').result.tools.name",
    "function Invoke-GuideTool($id, $name, $arguments) {\n    $request = @{\n        jsonrpc = '2.0'\n        id = $id\n        method = 'tools/call'\n        params = @{ name = $name; arguments = $arguments }\n    } | ConvertTo-Json -Depth 5 -Compress\n    (Invoke-RestMethod @mcp -Body $request).result\n}\n\nInvoke-GuideTool 3 'get_balance' @{ accountId = 'A' }\nInvoke-GuideTool 4 'credit' @{ accountId = 'A'; amount = '200'; transactionId = 'guide-mcp-credit-1' }\nInvoke-GuideTool 5 'debit' @{ accountId = 'A'; amount = '100'; transactionId = 'guide-mcp-debit-1' }\n$transfer = @{\n    sourceAccountId = 'A'\n    destinationAccountId = 'B'\n    amount = '200'\n    transactionId = 'guide-mcp-transfer-1'\n}\nInvoke-GuideTool 6 'transfer' $transfer\nInvoke-GuideTool 7 'transfer' $transfer",
  ] },
  { id: "tests", blocks: [
    "mvn test\nmvn \"-Dtest=BalanceControllerTest\" test\nmvn \"-Dtest=BalanceMcpTest\" test",
    "mvn -Pdb-it clean verify",
    "Set-Location dashboard\nnpm ci\nnpm run report\nnpm run dev",
    "$env:DASHBOARD_BASE_PATH = '/concurrent-balance-service'\nnpm run build",
  ] },
  { id: "troubleshooting", blocks: [
    "Get-NetTCPConnection -LocalPort 9090 -State Listen\nnetsh interface ipv4 show excludedportrange protocol=tcp",
    "docker version\ndocker compose ps\ndocker compose logs --tail 50 sqlserver",
  ] },
] as const;

type Guide = {
  contents: string;
  introduction: string;
  topics: Record<(typeof sections)[number]["id"], { title: string; notes: string[] }>;
};

export const guide = {
  en: {
    contents: "On this page",
    introduction: "Run the service locally, connect SQL Server, try REST and MCP, and refresh the test dashboard.",
    topics: {
      start: { title: "Quick start", notes: [
        "Install Java 21 and Maven. Clone the repository if you need a copy, then run Maven from the repository root. Check that mvn -v reports Java 21. The default profile starts accounts A and B at 1,000 and 500.",
        "In a second PowerShell window, check that the API on port 9090 returns account A and a balance of 1,000.",
      ] },
      modes: { title: "Choose a profile", notes: [
        "Choose one command. inmemory runs REST with temporary balances. db runs REST with persistent SQL Server balances. mcp adds MCP to the in-memory service. db,mcp runs REST and MCP together against SQL Server. Stop the current instance with Ctrl+C before starting another on port 9090.",
        "You can also build the executable JAR and run it with the profile you need.",
      ] },
      "sql-server": { title: "Set up SQL Server", notes: [
        "Copy the sample .env if you do not already have one. Set BALANCE_DB_PASSWORD and, once you accept the SQL Server license, MSSQL_ACCEPT_EULA=Y. The default local settings use port 14333, database balance_service, and user sa. The demo seed setting adds missing accounts A and B while retaining their existing balances.",
        "Start Docker and bring up SQL Server. When its logs show that it accepts connections, press Ctrl+C to stop following the logs.",
        "Open sqlcmd from another terminal. Enter the local SQL Server password when prompted. If you already have a SQL Server instance, point the .env connection settings at it and skip the Compose steps.",
        "In sqlcmd, create balance_service only if it does not exist yet.",
        "Start the db profile from the repository root. Flyway applies the schema migrations and Hibernate validates the schema.",
      ] },
      rest: { title: "Try the REST API", notes: [
        "Start with a fresh in-memory run to follow the example balances. Send JSON numeric amounts in REST. Reads return HTTP 200 and successful writes return HTTP 204.",
        "Submit the same transfer twice. The second call succeeds without applying another transfer. After all these examples, A holds 900 and B holds 700. Assign a new transactionId to each new operation. Reusing an accepted ID with a different payload yields HTTP 409.",
      ] },
      mcp: { title: "Try the MCP tools", notes: [
        "Start in mcp or db,mcp mode. Point a Streamable HTTP client at http://127.0.0.1:9090/mcp or use these PowerShell commands to initialize and list the tools.",
        "Call get_balance by passing accountId. For credit and debit, add amount and transactionId. For transfer, pass sourceAccountId, destinationAccountId, amount and transactionId. MCP amounts are decimal strings, such as \"200\". Reuse the same arguments and ID on a retry.",
      ] },
      tests: { title: "Run tests and refresh the dashboard", notes: [
        "From the repository root, run all 62 standard tests or select a specific suite. These commands run without Docker.",
        "With Docker running, execute all 73 tests. Testcontainers creates an isolated SQL Server for the 11 database tests.",
        "After the complete run, import its JUnit XML and start the dashboard. Use localhost:3000/en/ for English or localhost:3000/fa/ for Persian.",
        "For GitHub Pages, export the static pages with the repository base path. The output is in dashboard/out.",
      ] },
      troubleshooting: { title: "Troubleshooting", notes: [
        "If port 9090 is unavailable, check for a listening process and a Windows TCP exclusion. A reserved port can be unavailable even when the listener list is empty.",
        "If the db profile cannot connect, check that Docker shows a Server section, SQL Server is ready, and the URL, database and credentials in .env match your running instance.",
        "If /mcp returns HTTP 404, check that you started with mcp or db,mcp. If the test dashboard shows an old run, finish the full Maven verification before importing the report.",
      ] },
    },
  },
  fa: {
    contents: "در این صفحه",
    introduction: "سرویس را محلی اجرا کنید، SQL Server را وصل کنید، REST و MCP را امتحان کنید و گزارش تست‌ها را به‌روز کنید.",
    topics: {
      start: { title: "شروع سریع", notes: [
        "Java 21 و Maven را نصب کنید. اگر پروژه را از قبل دارید، از ریشهٔ همان مخزن ادامه دهید. با mvn -v بررسی کنید که Maven از Java 21 استفاده می‌کند. در اجرای پیش‌فرض، موجودی اولیهٔ A برابر ۱٬۰۰۰ و B برابر ۵۰۰ است.",
        "در یک پنجرهٔ دیگر PowerShell، از API روی پورت ۹۰۹۰ موجودی حساب A را بگیرید. مقدار مورد انتظار ۱٬۰۰۰ است.",
      ] },
      modes: { title: "انتخاب حالت اجرا", notes: [
        "یکی از دستورها را انتخاب کنید. inmemory یعنی REST با موجودی‌های حافظه‌ای. db یعنی REST روی SQL Server. mcp ابزارهای MCP را به حالت حافظه‌ای اضافه می‌کند و db,mcp هر دو رابط را به SQL Server وصل می‌کند. قبل از تغییر حالت، اجرای فعلی روی ۹۰۹۰ را با Ctrl+C متوقف کنید.",
        "می‌توانید فایل JAR اجرایی را بسازید و پروفایل موردنظر را هنگام اجرای آن انتخاب کنید.",
      ] },
      "sql-server": { title: "راه‌اندازی SQL Server", notes: [
        "اگر فایل .env ندارید، نمونه را کپی کنید. رمز SQL Server را در BALANCE_DB_PASSWORD بگذارید و پس از پذیرش مجوز SQL Server، مقدار MSSQL_ACCEPT_EULA را Y قرار دهید. تنظیم محلی پیش‌فرض از پورت ۱۴۳۳۳، دیتابیس balance_service و کاربر sa استفاده می‌کند. تنظیم دادهٔ نمونه فقط حساب‌های A و B غایب را اضافه می‌کند.",
        "Docker را روشن کنید و SQL Server را بالا بیاورید. وقتی لاگ آماده‌بودن دیتابیس را نشان داد، با Ctrl+C دنبال‌کردن لاگ را متوقف کنید.",
        "در پنجره‌ای دیگر sqlcmd را باز کنید و در صورت درخواست، رمز را وارد کنید. اگر SQL Server آماده دارید، تنظیمات .env را به همان سرور بدهید و از مرحله‌های Compose بگذرید.",
        "اگر balance_service وجود ندارد، آن را یک‌بار در sqlcmd بسازید.",
        "از ریشهٔ مخزن حالت db را اجرا کنید. Flyway تغییرات ساختار دیتابیس را اعمال می‌کند و Hibernate آن را بررسی می‌کند.",
      ] },
      rest: { title: "آزمایش رابط REST", notes: [
        "برای رسیدن به مانده‌های این مثال، با یک اجرای حافظه‌ای تازه شروع کنید. مبلغ در JSON یک عدد است. استعلام موفق HTTP 200 و عملیات موفق HTTP 204 برمی‌گرداند.",
        "همان انتقال را دو بار بفرستید. هر دو بار پاسخ موفق می‌گیرید و انتقال یک بار انجام می‌شود. در پایان A برابر ۹۰۰ و B برابر ۷۰۰ است. برای عملیات جدید transactionId تازه بدهید. استفاده از شناسهٔ پذیرفته‌شده با ورودی متفاوت HTTP 409 می‌دهد.",
      ] },
      mcp: { title: "آزمایش ابزارهای MCP", notes: [
        "حالت mcp یا db,mcp را اجرا کنید. یک کلاینت Streamable HTTP را به http://127.0.0.1:9090/mcp وصل کنید یا با PowerShell اتصال را آغاز کنید و ابزارها را بگیرید.",
        "برای get_balance فقط accountId را بفرستید. برای credit و debit مبلغ و transactionId را هم بفرستید. برای transfer شناسهٔ مبدأ و مقصد، مبلغ و transactionId لازم است. مبلغ در MCP رشتهٔ ده‌دهی است، مثل «۲۰۰» با ارقام انگلیسی. موقع retry از همان ورودی‌ها و شناسه استفاده کنید.",
      ] },
      tests: { title: "اجرای تست و به‌روزرسانی داشبورد", notes: [
        "از ریشهٔ مخزن هر ۶۲ تست عادی یا فقط مجموعهٔ موردنظر را اجرا کنید. این دستورها بدون Docker کار می‌کنند.",
        "با Docker روشن مجموعهٔ کامل ۷۳ تست را اجرا کنید. Testcontainers برای ۱۱ تست دیتابیس یک SQL Server ایزوله بالا می‌آورد.",
        "بعد از اجرای کامل، فایل‌های JUnit XML را وارد کنید و داشبورد را بالا بیاورید. مسیر فارسی localhost:3000/fa/ و مسیر انگلیسی localhost:3000/en/ است.",
        "برای GitHub Pages، خروجی استاتیک را با مسیر مخزن بسازید. فایل‌ها در dashboard/out قرار می‌گیرند.",
      ] },
      troubleshooting: { title: "رفع خطاهای رایج", notes: [
        "اگر پورت ۹۰۹۰ در دسترس نبود، هم وجود پردازش شنونده و هم بازه‌های رزروشدهٔ TCP ویندوز را بررسی کنید. حتی بدون پردازش شنونده، ویندوز می‌تواند پورت را رزرو کرده باشد.",
        "اگر حالت db وصل نشد، بررسی کنید که Docker بخش Server را نشان می‌دهد، SQL Server آماده است و آدرس، نام دیتابیس و اطلاعات ورود در .env با همان سرور تطابق دارد.",
        "اگر مسیر /mcp پاسخ HTTP 404 داد، پروفایل mcp یا db,mcp را بررسی کنید. اگر داشبورد نتیجهٔ قدیمی نشان می‌دهد، پیش از ورود گزارش، مجموعهٔ کامل تست‌های Maven را اجرا کنید.",
      ] },
    },
  },
} satisfies Record<"en" | "fa", Guide>;
