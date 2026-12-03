import type { NextConfig } from "next";
import createNextIntlPlugin from "next-intl/plugin";

const withNextIntl = createNextIntlPlugin("./src/i18n/request.ts");

const backendUrl = process.env.BACKEND_URL ?? "http://localhost:8080";

const nextConfig: NextConfig = {
  output: "standalone",
  poweredByHeader: false,
  // The development proxy would gzip and thereby buffer the Server-Sent Events stream
  // (/api/v1/notifications/stream). In production Caddy compresses and serves /api itself.
  compress: false,
  // In production Caddy routes /api to the backend on the same domain. In development the
  // Next.js server proxies it, so the session cookie stays first-party in both cases.
  async rewrites() {
    return process.env.NODE_ENV === "production"
      ? []
      : [{ source: "/api/:path*", destination: `${backendUrl}/api/:path*` }];
  },
};

export default withNextIntl(nextConfig);
