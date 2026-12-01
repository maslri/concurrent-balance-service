import { readdir, readFile, stat, writeFile } from "node:fs/promises";
import { XMLParser } from "fast-xml-parser";

const root = new URL("../../", import.meta.url);
const reports = [
  ["surefire", "AccountTest", "core"],
  ["surefire", "BalanceChangeTest", "core"],
  ["surefire", "InMemoryBalanceServiceTest", "core"],
  ["surefire", "BalanceControllerTest", "core"],
  ["failsafe", "SqlServerBalanceServiceIT", "database", "DatabaseBalanceServiceTests"],
  ["surefire", "BalanceMcpTest", "mcp"],
];
const parser = new XMLParser({
  ignoreAttributes: false,
  attributeNamePrefix: "",
  parseAttributeValue: false,
  isArray: (name) => name === "testcase" || name === "property",
});

for (const runner of ["surefire", "failsafe"]) {
  const directory = new URL(`target/${runner}-reports/`, root);
  const expected = new Set(reports.filter(([reporter]) => reporter === runner).map(([, suite]) => `TEST-interview.balance.${suite}.xml`));
  const extra = (await readdir(directory)).filter((file) => file.startsWith("TEST-") && file.endsWith(".xml") && !expected.has(file));
  if (extra.length) throw new Error(`Assign these suites to a dashboard section first: ${extra.join(", ")}`);
}

const suites = await Promise.all(reports.map(async ([runner, suite, section, sourceSuite = suite]) => {
  const report = new URL(`target/${runner}-reports/TEST-interview.balance.${suite}.xml`, root);
  const source = `src/test/java/interview/balance/${sourceSuite}.java`;
  const [xml, java, info] = await Promise.all([readFile(report, "utf8"), readFile(new URL(source, root), "utf8"), stat(report)]);
  const document = parser.parse(xml).testsuite;
  const javaLines = java.split(/\r?\n/);
  const cases = (document.testcase ?? []).map((test) => {
    const method = test.name.split(/[([]/, 1)[0];
    const invocation = test.name.match(/\[(\d+)\]$/);
    const status = "failure" in test || "error" in test ? "failed" : "skipped" in test ? "skipped" : "passed";
    const line = javaLines.findIndex((sourceLine) => sourceLine.includes(`void ${method}(`)) + 1;
    return {
      id: test.name,
      method,
      variant: invocation ? Number(invocation[1]) : null,
      status,
      milliseconds: Math.round(Number(test.time) * 1000),
      line: line || null,
    };
  });
  if (Number(document.tests) !== cases.length || cases.some(({ milliseconds }) => !Number.isFinite(milliseconds))) {
    throw new Error(`Invalid testcase data in ${suite}`);
  }
  const javaVersion = document.properties?.property?.find(({ name }) => name === "java.version")?.value;
  return { suite, section, source, runner, cases, reportedAt: info.mtime.toISOString(), javaVersion };
}));

// Keep only portable JUnit fields. Raw stdout, properties and stack traces can contain local paths or secrets.
const run = {
  sourceRef: process.env.DASHBOARD_SOURCE_REF || null,
  capturedAt: suites.map(({ reportedAt }) => reportedAt).sort().at(-1),
  javaVersions: [...new Set(suites.map(({ javaVersion }) => javaVersion).filter(Boolean))],
  suites: suites.map(({ suite, section, source, runner, cases }) => ({ suite, section, source, runner, cases })),
};
await writeFile(new URL("../data/report.json", import.meta.url), JSON.stringify(run, null, 2) + "\n");
console.log(`Imported ${suites.reduce((total, { cases }) => total + cases.length, 0)} JUnit results from ${suites.length} suites.`);
