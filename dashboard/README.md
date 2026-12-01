# Balance Service test dashboard

[English](#english) · [فارسی](#فارسی)

## English

The Next.js dashboard shows captured Maven test results across **Standard**, **Database**, and **MCP**. Select a test to see its assertion, recorded result and duration, normalized JUnit output, and Java source. The Database section includes 11 integration tests for SQL Server 2022.

From this directory, install the pinned dependencies and start the dashboard.

```sh
npm ci
npm run dev
```

Open [English](http://localhost:3000/en/) or [فارسی](http://localhost:3000/fa/). The checked-in report works without Docker or a running Java service.

The **Project guide** in the dashboard covers local setup, Spring profiles, SQL Server, REST and MCP examples, test reporting, and troubleshooting. [English guide](https://maslri.github.io/concurrent-balance-service/en/guide/) · [Persian guide](https://maslri.github.io/concurrent-balance-service/fa/guide/)

To refresh the snapshot, run `mvn -Pdb-it clean verify` from the repository root with Java 21 and Docker running. Then run `npm run report` here. Review and commit `data/report.json` with the matching test code. The importer keeps test names, outcomes, timings, report date, and Java version. It omits raw console logs and stack traces, which can contain machine paths or credentials.

`npm run build` writes the static site to `out/`. For a manual build under a subpath, set `DASHBOARD_BASE_PATH` to that path before building.

### Publish on GitHub Pages

In the repository, open **Settings → Pages** and set **Build and deployment → Source** to **GitHub Actions**. Push `main` to trigger **Deploy test dashboard**. If the branch was already pushed before Pages was enabled, open that workflow in **Actions**, select **Run workflow**, and choose `main`.

The workflow builds the checked-in JUnit snapshot and gets the site's base path from GitHub Pages. After a successful deployment, open either language from the repository README. [English dashboard](https://maslri.github.io/concurrent-balance-service/en/) · [Persian dashboard](https://maslri.github.io/concurrent-balance-service/fa/)

The overview-to-suite-to-test navigation draws on the open-source [Allure Report 3](https://github.com/allure-framework/allure3), and the portable JUnit report format draws on [test-results-dashboard](https://github.com/NickLiapin/test-results-dashboard).

## فارسی

داشبورد Next.js نتیجه‌های ثبت‌شدهٔ Maven را در سه بخش **عادی**، **دیتابیس** و **MCP** نشان می‌دهد. با انتخاب هر تست، شرط بررسی‌شده، وضعیت، زمان، خروجی JUnit و لینک کد جاوا را می‌بینید. بخش دیتابیس شامل ۱۱ تست یکپارچه برای SQL Server 2022 است.

در پوشهٔ داشبورد `npm ci` و سپس `npm run dev` را اجرا کنید. برای نمایش گزارش موجود، نیازی به اجرا کردن Docker یا سرویس جاوا نیست. [داشبورد فارسی](http://localhost:3000/fa/) · [داشبورد انگلیسی](http://localhost:3000/en/)

از بالای داشبورد وارد **راهنمای پروژه** شوید. راهنما دستورهای اجرای سرویس، SQL Server، REST و MCP، تهیهٔ گزارش تست و رفع خطاهای رایج را دارد. [راهنمای فارسی](https://maslri.github.io/concurrent-balance-service/fa/guide/) · [راهنمای انگلیسی](https://maslri.github.io/concurrent-balance-service/en/guide/)

برای تازه‌کردن گزارش، با Java 21 و Docker در ریشهٔ مخزن `mvn -Pdb-it clean verify` را اجرا کنید و سپس در پوشهٔ داشبورد `npm run report` را بزنید. گزارش شامل نتیجه و زمان هر تست است. متن خام لاگ و خطاها منتشر نمی‌شود تا مسیرهای محلی یا اطلاعات اتصال وارد خروجی عمومی نشوند.

دستور `npm run build` فایل‌های سایت را در `out/` می‌سازد. برای ساخت دستی زیر یک مسیر، پیش از build همان مسیر را در `DASHBOARD_BASE_PATH` بگذارید.

### انتشار روی GitHub Pages

در تنظیمات مخزن به **Settings → Pages** بروید و در بخش **Build and deployment**، مقدار **Source** را روی **GitHub Actions** بگذارید. سپس شاخهٔ `main` را push کنید تا گردش‌کار **Deploy test dashboard** اجرا شود. اگر قبل از فعال‌سازی Pages شاخه را push کرده‌اید، از تب **Actions** همین گردش‌کار را روی `main` با **Run workflow** اجرا کنید.

گردش‌کار گزارش JUnit ذخیره‌شده را منتشر می‌کند و مسیر سایت را از GitHub Pages می‌گیرد. بعد از انتشار موفق، لینک‌های هر دو زبان در README مخزن قابل استفاده‌اند. [داشبورد فارسی](https://maslri.github.io/concurrent-balance-service/fa/) · [داشبورد انگلیسی](https://maslri.github.io/concurrent-balance-service/en/)
