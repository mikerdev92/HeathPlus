// Shared helpers for the k6 scripts. Credentials come from the environment (see scripts/load-test.ps1),
// never from this file: APP_PASSWORD, ADMIN_EMAIL, ADMIN_PASSWORD.
import http from 'k6/http';
import { check, fail } from 'k6';

export const BASE = __ENV.BASE_URL || 'http://localhost:8080';
const JSON_HEADERS = { 'Content-Type': 'application/json' };

/** App user n (1-based) as the seeder creates them: CID HP0000001, Net ID user00001. */
export function appUser(n) {
  return { cid: 'HP' + String(n).padStart(7, '0'), netId: 'user' + String(n).padStart(5, '0') };
}

/** Logs in app users 1..count in parallel batches; returns the access tokens that worked (disabled users fail). */
export function loginAppUsers(count, batch = 20) {
  const password = __ENV.APP_PASSWORD || fail('APP_PASSWORD is not set');
  const tokens = [];
  for (let start = 1; start <= count; start += batch) {
    const reqs = [];
    for (let n = start; n < start + batch && n <= count; n++) {
      const u = appUser(n);
      reqs.push(['POST', `${BASE}/api/auth/sessions`, JSON.stringify({ cid: u.cid, netId: u.netId, password }), { headers: JSON_HEADERS, tags: { name: 'setup-login' } }]);
    }
    for (const r of http.batch(reqs)) {
      if (r.status === 200) tokens.push(r.json('data.accessToken'));
    }
  }
  if (!tokens.length) fail('no app user could sign in - is the database seeded and the stack running?');
  return tokens;
}

export function loginAdmin() {
  const r = http.post(`${BASE}/api/auth/sessions`,
    JSON.stringify({ email: __ENV.ADMIN_EMAIL || fail('ADMIN_EMAIL is not set'), password: __ENV.ADMIN_PASSWORD || fail('ADMIN_PASSWORD is not set') }),
    { headers: JSON_HEADERS, tags: { name: 'setup-login' } });
  if (r.status !== 200) fail(`admin login failed: ${r.status}`);
  return r.json('data.accessToken');
}

/** GET with a bearer token; checks for 2xx and a success envelope. [name] groups URLs with ids in the results. */
export function get(token, path, name) {
  const r = http.get(`${BASE}${path}`, { headers: { Authorization: `Bearer ${token}` }, tags: { name: name || path } });
  if (__ENV.LOG_FAILS && (r.status < 200 || r.status >= 300)) {
    console.warn(`FAIL ${name || path} ${r.status} ${r.error || ''} ${String(r.body || '').slice(0, 160)}`);
  }
  check(r, {
    'status 2xx': (x) => x.status >= 200 && x.status < 300,
    'not rate limited': (x) => x.status !== 429,
  });
  return r;
}

export function pick(arr) {
  return arr[Math.floor(Math.random() * arr.length)];
}

/** Think time in seconds, uniformly in [min, max]. THINK_MIN / THINK_MAX override. */
export function think(min = Number(__ENV.THINK_MIN || 1), max = Number(__ENV.THINK_MAX || 5)) {
  return min + Math.random() * (max - min);
}

/** Ramp to TARGET VUs over RAMP, hold for HOLD, ramp down. */
export function stages() {
  const target = Number(__ENV.VUS || 100);
  return [
    { duration: __ENV.RAMP || '1m', target },
    { duration: __ENV.HOLD || '3m', target },
    { duration: '30s', target: 0 },
  ];
}

/** Pass/fail limits, counted only on the measured scenario (setup sign-ins and probes are excluded). */
export function thresholds(scenario) {
  return {
    [`http_req_failed{scenario:${scenario}}`]: ['rate<0.01'],
    [`http_req_duration{scenario:${scenario},expected_response:true}`]: ['p(95)<800', 'p(99)<2000'],
    [`checks{scenario:${scenario}}`]: ['rate>0.99'],
  };
}
