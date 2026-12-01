import { Activity, BookOpen, Languages } from "lucide-react";
import { copy, type Locale } from "../../../data/copy";
import { guide, sections } from "../../../data/guide";

type Props = { params: Promise<{ locale: Locale }> };
const basePath = process.env.NEXT_PUBLIC_DASHBOARD_BASE_PATH ?? "";

export async function generateMetadata({ params }: Props) {
  const { locale } = await params;
  return { title: `${copy[locale].guide} · ${copy[locale].project}` };
}

export default async function ProjectGuide({ params }: Props) {
  const { locale } = await params;
  const labels = copy[locale];
  const alternate = locale === "fa" ? "en" : "fa";
  const language = guide[locale];

  return (
    <>
      <header className="topbar">
        <div className="breadcrumbs">
          <Activity size={18} aria-hidden="true" />
          <span>{labels.project}</span>
        </div>
        <div className="topbar-actions">
          <a className="language" href={`${basePath}/${locale}/`}>{labels.dashboard}</a>
          <a className="language" href={`${basePath}/${alternate}/guide/`} hrefLang={alternate}>
            <Languages size={17} aria-hidden="true" /><span lang={alternate}>{labels.switchLanguage}</span>
          </a>
        </div>
      </header>
      <main className="content guide-content">
        <div className="guide-intro">
          <BookOpen size={28} aria-hidden="true" />
          <h1>{labels.guide}</h1>
          <p>{language.introduction}</p>
        </div>
        <div className="guide-layout">
          <nav className="guide-index" aria-label={language.contents}>
            <strong>{language.contents}</strong>
            {sections.map(({ id }) => <a key={id} href={`#${id}`}>{language.topics[id].title}</a>)}
          </nav>
          <div className="guide-sections">
            {sections.map(({ id, blocks }) => {
              const { title, notes } = language.topics[id];
              return (
                <section key={id} id={id} className="guide-card" aria-labelledby={`${id}-heading`}>
                  <h2 id={`${id}-heading`}>{title}</h2>
                  {notes.map((note, index) => (
                    <div className="guide-step" key={note}>
                      <p>{note}</p>
                      {blocks[index] && <pre dir="ltr" tabIndex={0}><code>{blocks[index]}</code></pre>}
                    </div>
                  ))}
                </section>
              );
            })}
          </div>
        </div>
      </main>
    </>
  );
}
