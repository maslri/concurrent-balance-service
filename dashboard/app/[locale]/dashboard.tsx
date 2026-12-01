"use client";

import {
  Activity, ArrowUpRight, BookOpen, Braces, Check, ChevronDown, ChevronLeft, ChevronRight,
  CircleCheck, CircleX, Clipboard, Clock3, Database, FlaskConical, GitBranch,
  Languages, Layers, ListChecks, Minus, Search, Terminal, X,
} from "lucide-react";
import { useRef, useState, type CSSProperties } from "react";
import { assertions } from "../../data/assertions";
import { copy, sections, type Locale, type Section, type Status } from "../../data/copy";
import report from "../../data/report.json";

const repo = "https://github.com/maslri/concurrent-balance-service";
const basePath = process.env.NEXT_PUBLIC_DASHBOARD_BASE_PATH ?? "";
const sectionIcons = { core: Layers, database: Database, mcp: Braces };
const commands = {
  core: "mvn test",
  database: "mvn -Pdb-it verify",
  mcp: "mvn -Dtest=BalanceMcpTest test",
};
const statuses = ["passed", "failed", "skipped"] as const;
const pageSize = 8;
const cases = report.suites.flatMap(({ suite, section, source, runner, cases }) =>
  cases.map((test) => ({ ...test, status: test.status as Status, suite, section, source, runner })),
);
type TestCase = (typeof cases)[number];
const totals = Object.fromEntries(statuses.map((status) =>
  [status, cases.filter((test) => test.status === status).length])) as Record<Status, number>;
const sectionTotals = Object.fromEntries(sections.map((section) =>
  [section, cases.filter((test) => test.section === section).length])) as Record<Section, number>;
const passRate = cases.length ? totals.passed / cases.length : 0;
const isGreen = cases.length > 0 && totals.passed === cases.length;

function searchKey(value: string) {
  return value.toLowerCase().replace(/ي/g, "ی").replace(/ك/g, "ک").replace(/\u200c/g, "");
}

export function Dashboard({ locale }: { locale: Locale }) {
  const labels = copy[locale];
  const persian = locale === "fa";
  const format = new Intl.NumberFormat(locale);
  const number = (value: number) => format.format(value);
  const percentage = new Intl.NumberFormat(locale, { style: "percent", maximumFractionDigits: 1 }).format(passRate);
  const capturedAt = new Intl.DateTimeFormat(persian ? "fa-IR" : "en-GB", {
    dateStyle: "medium", timeStyle: "short", timeZone: "Asia/Tehran",
  }).format(new Date(report.capturedAt));
  const [section, setSection] = useState<Section>("core");
  const [query, setQuery] = useState("");
  const [status, setStatus] = useState<Status | "all">("all");
  const [suite, setSuite] = useState("all");
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<TestCase | null>(null);
  const [copied, setCopied] = useState(false);
  const dialog = useRef<HTMLDialogElement>(null);

  const assertion = (test: TestCase) => assertions[test.method]?.[persian ? 1 : 0] ?? labels.missingAssertion;
  const activeSection = labels.section[section];
  const availableSuites = report.suites.filter((item) => item.section === section);
  const search = searchKey(query.trim());
  const filtered = cases.filter((test) => test.section === section
    && (status === "all" || test.status === status)
    && (suite === "all" || test.suite === suite)
    && searchKey(`${assertion(test)} ${test.id} ${test.suite}`).includes(search));
  const shown = filtered.slice(page * pageSize, (page + 1) * pageSize);

  function resetFilters() {
    setQuery("");
    setStatus("all");
    setSuite("all");
    setPage(0);
  }

  function changeSection(next: Section) {
    if (section !== next) {
      setSection(next);
      resetFilters();
    }
  }

  function openTest(test: TestCase) {
    setSelected(test);
    setCopied(false);
    dialog.current?.showModal();
  }

  const output = selected ? JSON.stringify({
    suite: selected.suite,
    test: selected.id,
    result: selected.status,
    durationMs: selected.milliseconds,
    reporter: selected.runner,
  }, null, 2) : "";

  const statCards = [
    { title: labels.total, value: cases.length, icon: ListChecks, tone: "violet" },
    { title: labels.passed, value: totals.passed, icon: CircleCheck, tone: "green" },
    { title: labels.failed, value: totals.failed, icon: CircleX, tone: "red" },
    { title: labels.skipped, value: totals.skipped, icon: Minus, tone: "amber" },
  ];

  return (
    <div className="shell">
      <aside className="sidebar">
        <div className="brand">
          <span className="brand-mark"><Activity size={21} aria-hidden="true" /></span>
          <div><strong>{labels.control}</strong><small>{labels.dashboard}</small></div>
        </div>
        <nav className="navigation" aria-label={labels.suites}>
          <p>{labels.suites}</p>
          {sections.map((key) => {
            const Icon = sectionIcons[key];
            return (
              <button key={key} type="button" onClick={() => changeSection(key)}
                aria-pressed={section === key} className={section === key ? "active" : ""}>
                <Icon size={18} aria-hidden="true" />
                <span>{labels.section[key].title}</span>
                <small>{number(sectionTotals[key])}</small>
              </button>
            );
          })}
        </nav>
        <a className="repo-link" href={repo} target="_blank" rel="noreferrer">
          <GitBranch size={16} aria-hidden="true" /><span>{labels.repository}</span><ArrowUpRight size={14} aria-hidden="true" />
        </a>
      </aside>

      <div className="workspace">
        <header className="topbar">
          <div className="breadcrumbs">
            <FlaskConical size={17} aria-hidden="true" />
            <span>{labels.project}</span>
            <ChevronRight className="directional" size={14} aria-hidden="true" />
            <strong>{labels.dashboard}</strong>
          </div>
          <div className="topbar-actions">
            <a className="language" href={`${basePath}/${locale}/guide/`}>
              <BookOpen size={16} aria-hidden="true" />{labels.guide}
            </a>
            <a className="language" href={`${basePath}/${persian ? "en" : "fa"}/`} hrefLang={persian ? "en" : "fa"}>
              <Languages size={17} aria-hidden="true" /><span lang={persian ? "en" : "fa"}>{labels.switchLanguage}</span>
            </a>
          </div>
        </header>

        <main className="content">
          <section className="hero" aria-labelledby="dashboard-title">
            <div className="hero-copy">
              <span className="hero-label"><Terminal size={14} aria-hidden="true" />{labels.reportLabel}</span>
              <h1 id="dashboard-title">{labels.title}</h1>
              <p>{labels.introduction}</p>
              <div className="hero-meta">
                <span className={isGreen ? "run-state success" : "run-state"}>
                  {isGreen ? <Check size={14} aria-hidden="true" /> : <Activity size={14} aria-hidden="true" />}
                  {isGreen ? labels.buildPassed : labels.buildMixed}
                </span>
                <span className="run-date"><Clock3 size={14} aria-hidden="true" />
                  <span>{labels.lastRun} <time dateTime={report.capturedAt}>{capturedAt} <bdi>{labels.dateTimeZone}</bdi></time></span>
                </span>
              </div>
            </div>
            <div className="hero-graphic">
              <div className="orbit" aria-hidden="true" />
              <div className="gauge" style={{ "--pass-rate": `${passRate * 100}%` } as CSSProperties}>
                <div><strong>{percentage}</strong><span>{labels.rate}</span></div>
              </div>
            </div>
          </section>

          <section className="stats" aria-label={labels.reportLabel}>
            {statCards.map(({ title, value, icon: Icon, tone }) => (
              <article className="stat" key={tone}>
                <span className={`stat-icon ${tone}`}><Icon size={20} aria-hidden="true" /></span>
                <div><span>{title}</span><strong>{number(value)}</strong></div>
              </article>
            ))}
          </section>

          <section className="results" aria-labelledby="section-title">
            <div className="results-heading">
              <div>
                <h2 id="section-title">{activeSection.title} <span>{number(sectionTotals[section])}</span></h2>
                <p>{activeSection.description}</p>
              </div>
              <div className="command" aria-label={labels.command}>
                <Terminal size={15} aria-hidden="true" /><code dir="ltr">{commands[section]}</code>
              </div>
            </div>

            <div className="results-panel">
              <div className="filters">
                <label className="searchbox">
                  <Search size={16} aria-hidden="true" />
                  <input value={query} type="search" aria-label={labels.search} placeholder={labels.search}
                    onChange={(event) => { setQuery(event.target.value); setPage(0); }} />
                </label>
                {availableSuites.length > 1 && <label className="selectbox">
                  <select value={suite} aria-label={labels.suiteFilter} onChange={(event) => { setSuite(event.target.value); setPage(0); }}>
                    <option value="all">{labels.allSuites}</option>
                    {availableSuites.map(({ suite }) => <option key={suite} value={suite}>{suite}</option>)}
                  </select>
                  <ChevronDown size={15} aria-hidden="true" />
                </label>}
                <label className="selectbox">
                  <select value={status} aria-label={labels.filter} onChange={(event) => { setStatus(event.target.value as Status | "all"); setPage(0); }}>
                    <option value="all">{labels.all}</option>
                    {statuses.map((status) => <option key={status} value={status}>{labels[status]}</option>)}
                  </select>
                  <ChevronDown size={15} aria-hidden="true" />
                </label>
              </div>

              <div className="table-scroll">
                <table>
                  <thead><tr><th scope="col">{labels.case}</th><th scope="col">{labels.result}</th><th scope="col">{labels.duration}</th></tr></thead>
                  <tbody>
                    {shown.map((test) => (
                      <tr key={`${test.suite}:${test.id}`}>
                        <th scope="row">
                          <button type="button" className="test-link" onClick={() => openTest(test)} aria-haspopup="dialog">
                            <span>{assertion(test)}</span>
                            <small><bdi>{test.suite}</bdi>{test.variant != null && <> · {labels.variant} {number(test.variant)}</>}</small>
                          </button>
                        </th>
                        <td><span className={`test-state ${test.status}`}>{labels[test.status]}</span></td>
                        <td className="time-cell">{number(test.milliseconds)} {labels.ms}</td>
                      </tr>
                    ))}
                    {shown.length === 0 && <tr><td className="empty" colSpan={3}>
                      {labels.empty} <button type="button" onClick={resetFilters}>{labels.clear}</button>
                    </td></tr>}
                  </tbody>
                </table>
              </div>

              <div className="table-footer">
                <span role="status">{shown.length ? `${number(page * pageSize + 1)}–${number(page * pageSize + shown.length)} / ` : ""}{number(filtered.length)} {labels.cases}</span>
                <div className="pager">
                  <button type="button" aria-label={persian ? "صفحهٔ قبلی" : "Previous page"} disabled={page === 0} onClick={() => setPage(page - 1)}><ChevronLeft className="directional" size={17} /></button>
                  <button type="button" aria-label={persian ? "صفحهٔ بعدی" : "Next page"} disabled={(page + 1) * pageSize >= filtered.length} onClick={() => setPage(page + 1)}><ChevronRight className="directional" size={17} /></button>
                </div>
              </div>
            </div>
          </section>
          <footer className="footer">
            <span><GitBranch size={14} aria-hidden="true" />{labels.provenance}</span>
            <bdi>Java {report.javaVersions.join(", ")} · Maven · JUnit</bdi>
          </footer>
        </main>
      </div>

      <dialog ref={dialog} className="details" aria-labelledby="details-title">
        {selected && <>
          <header className="details-header">
            <h2 id="details-title">{labels.details}</h2>
            <button type="button" className="icon-button" aria-label={labels.close} onClick={() => dialog.current?.close()}><X size={20} /></button>
          </header>
          <div className="details-body">
            <div className="detail-meta">
              <span className={`test-state ${selected.status}`}>{labels[selected.status]}</span>
              <span><Clock3 size={15} aria-hidden="true" />{number(selected.milliseconds)} {labels.ms}</span>
            </div>
            <h3>{labels.assertion}</h3>
            <p>{assertion(selected)}</p>
            <bdi className="method-name">{selected.id}</bdi>
            <div className="output-heading">
              <h3>{labels.junit}</h3>
              <button type="button" className="copy-button" onClick={async () => {
                try { await navigator.clipboard.writeText(output); setCopied(true); }
                catch { setCopied(false); }
              }}><Clipboard size={15} aria-hidden="true" />{copied ? labels.copied : labels.copyOutput}</button>
            </div>
            <p className="output-note">{labels.outputNote}</p>
            <pre dir="ltr"><code>{output}</code></pre>
            <a className="source-link" href={`${repo}/blob/${report.sourceRef ?? "main"}/${selected.source}${selected.line ? `#L${selected.line}` : ""}`}
              target="_blank" rel="noreferrer">{labels.source}<ArrowUpRight size={15} aria-hidden="true" /></a>
          </div>
        </>}
      </dialog>
    </div>
  );
}
