import type { NextConfig } from "next";

const nextConfig: NextConfig = {
  output: "standalone", // self-contained server ("node server.js") deployed to Azure App Service
  // NEXT_DIST_DIR builds into another folder, e.g. to test a build while .next/standalone is being served.
  // `next dev` uses .next-dev: sharing .next would wipe a production build that `npm run start` is serving.
  distDir: process.env.NEXT_DIST_DIR || (process.env.NODE_ENV === "development" ? ".next-dev" : ".next"),
  reactStrictMode: true,
  poweredByHeader: false,
  async headers() {
    return [
      {
        source: "/:path*",
        headers: [
          { key: "X-Frame-Options", value: "DENY" },
          { key: "X-Content-Type-Options", value: "nosniff" },
          { key: "Referrer-Policy", value: "strict-origin-when-cross-origin" },
        ],
      },
    ];
  },
};

export default nextConfig;
