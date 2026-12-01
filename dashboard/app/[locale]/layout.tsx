import type { Metadata } from "next";
import { notFound } from "next/navigation";
import type { ReactNode } from "react";
import "@fontsource-variable/inter";
import "@fontsource-variable/vazirmatn";
import "../globals.css";
import { copy } from "../../data/copy";

type Props = { params: Promise<{ locale: string }> };

export function generateStaticParams() {
  return [{ locale: "en" }, { locale: "fa" }];
}

export const dynamicParams = false;

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { locale } = await params;
  const labels = copy[locale === "fa" ? "fa" : "en"];
  return {
    title: `${labels.title} · ${labels.project}`,
    description: labels.introduction,
    icons: { icon: `${process.env.NEXT_PUBLIC_DASHBOARD_BASE_PATH ?? ""}/balance-mark.svg` },
  };
}

export default async function Layout({ children, params }: Props & { children: ReactNode }) {
  const { locale } = await params;
  if (locale !== "en" && locale !== "fa") notFound();
  return (
    <html lang={locale} dir={locale === "fa" ? "rtl" : "ltr"}>
      <body>{children}</body>
    </html>
  );
}
