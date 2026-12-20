// Sign-in throughput. Passwords are BCrypt cost 12 (~250 ms CPU each), so this measures auth-service CPU.
// Constant arrival rate: RATE logins per second for DURATION.
import http from 'k6/http';
import { check } from 'k6';
import { appUser, BASE } from './lib.js';

export const options = {
  scenarios: {
    login: {
      executor: 'constant-arrival-rate', rate: Number(__ENV.RATE || 20), timeUnit: '1s',
      duration: __ENV.DURATION || '2m', preAllocatedVUs: 50, maxVUs: Number(__ENV.MAX_VUS || 500),
    },
  },
  thresholds: { http_req_failed: ['rate<0.01'], http_req_duration: ['p(95)<2000'] },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

export default function () {
  // Shop owners (users 1..60) are never disabled by the seeder.
  const u = appUser(1 + Math.floor(Math.random() * Number(__ENV.LOGIN_USERS || 60)));
  const r = http.post(`${BASE}/api/auth/sessions`, JSON.stringify({ cid: u.cid, netId: u.netId, password: __ENV.APP_PASSWORD }),
    { headers: { 'Content-Type': 'application/json' }, tags: { name: 'login' } });
  if (__ENV.LOG_FAILS && r.status !== 200) console.warn(`FAIL login ${u.cid} ${r.status} ${String(r.body || '').slice(0, 200)}`);
  check(r, { 'signed in': (x) => x.status === 200 });
}
