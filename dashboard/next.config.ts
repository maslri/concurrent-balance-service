import type { NextConfig } from "next";

const basePath = process.env.DASHBOARD_BASE_PATH ?? "";

const config: NextConfig = {
  output: "export",
  trailingSlash: true,
  basePath,
  env: { NEXT_PUBLIC_DASHBOARD_BASE_PATH: basePath },
  devIndicators: false,
};

export default config;
