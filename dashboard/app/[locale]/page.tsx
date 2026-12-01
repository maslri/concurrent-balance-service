import { Dashboard } from "./dashboard";
import type { Locale } from "../../data/copy";

export default async function Page({ params }: { params: Promise<{ locale: Locale }> }) {
  const { locale } = await params;
  return <Dashboard locale={locale} />;
}
