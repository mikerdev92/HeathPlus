// Usage: npm run start (after npm run build). Serves the standalone production build.
// `output: "standalone"` builds a self-contained server that `next start` cannot run; it also needs the static
// files (and public/, if any) copied next to it, which this does before starting it on PORT (default 3000).
import { cpSync, existsSync } from "node:fs";
import { spawn } from "node:child_process";

const server = ".next/standalone/server.js";
if (!existsSync(server)) {
  console.error("No production build found. Run `npm run build` first.");
  process.exit(1);
}
cpSync(".next/static", ".next/standalone/.next/static", { recursive: true });
if (existsSync("public")) cpSync("public", ".next/standalone/public", { recursive: true });

const env = { ...process.env, PORT: process.env.PORT ?? "3000", HOSTNAME: process.env.HOSTNAME_BIND ?? "0.0.0.0" };
console.log(`HealthPLUS admin on http://localhost:${env.PORT}`);
const child = spawn(process.execPath, [server], { stdio: "inherit", env });
child.on("exit", (code) => process.exit(code ?? 0));
for (const sig of ["SIGINT", "SIGTERM"]) process.on(sig, () => child.kill(sig));
