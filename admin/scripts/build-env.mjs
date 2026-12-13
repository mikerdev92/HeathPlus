// Usage: node scripts/build-env.mjs staging
// `next build` always loads .env.production; this loads .env.<env> first (values already set win).
import { readFileSync } from "node:fs";
import { spawnSync } from "node:child_process";

const env = process.argv[2];
if (!env) {
  console.error("usage: build-env.mjs <env>");
  process.exit(1);
}
for (const line of readFileSync(`.env.${env}`, "utf8").split(/\r?\n/)) {
  const m = line.match(/^\s*([A-Z0-9_]+)\s*=\s*(.*)\s*$/);
  if (m && process.env[m[1]] === undefined) process.env[m[1]] = m[2];
}
const result = spawnSync("npx", ["next", "build"], { stdio: "inherit", shell: true });
process.exit(result.status ?? 1);
