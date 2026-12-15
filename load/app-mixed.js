// Android app traffic: signed-in shop owners moving between Home, Products, Orders, Feedback, Employees,
// Suggestion Box and notices, with think time between screens. Reads dominate, as in real use.
//   k6 run -e VUS=2000 -e HOLD=5m load/app-mixed.js      (via scripts/load-test.ps1)
import http from 'k6/http';
import { sleep } from 'k6';
import { BASE, get, loginAppUsers, pick, stages, think, thresholds } from './lib.js';

export const options = {
  scenarios: { app: { executor: 'ramping-vus', startVUs: 0, stages: stages(), gracefulRampDown: '30s' } },
  thresholds: thresholds('app'),
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  setupTimeout: '10m',
};

export function setup() {
  // First visit provisions a shop for users that have none (a write); do it here, outside the measurement.
  // Owners of shops an admin closed get 403 SHOP_CLOSED by design, so they are left out of the run.
  const tokens = loginAppUsers(Number(__ENV.USERS || 1000)).filter((t) =>
    http.get(`${BASE}/api/shop/me?tz=Asia%2FShanghai`, { headers: { Authorization: `Bearer ${t}` }, tags: { name: 'setup-me' } }).status === 200);
  console.log(`${tokens.length} signed-in users with an open shop`);
  return { tokens };
}

const RANGES = ['TODAY', 'LAST_7_DAYS', 'THIS_WEEK', 'THIS_MONTH', 'LAST_30_DAYS'];
const TZ = 'tz=Asia%2FShanghai';

// Screens with their share of traffic (sums to 100).
const SCREENS = [
  [22, (t) => { get(t, `/api/shop/me?${TZ}`, 'home-me'); get(t, `/api/shop/dashboard/orders?range=${pick(RANGES)}&${TZ}`, 'home-orders'); get(t, `/api/shop/dashboard/sales?range=${pick(RANGES)}&${TZ}`, 'home-sales'); get(t, '/api/shop/questions?page=1&size=20', 'home-questions'); }],
  [18, (t) => get(t, `/api/shop/listings?status=SELLING&page=${1 + Math.floor(Math.random() * 3)}&size=10`, 'listings')],
  [6, (t) => get(t, `/api/shop/listings?q=${encodeURIComponent(pick(['vitamin', 'mask', 'test', 'cream', '维生素']))}&page=1&size=10`, 'listings-search')],
  [8, (t) => get(t, '/api/shop/submissions?page=1&size=10', 'submissions')],
  [16, (t) => {
    const r = get(t, `/api/shop/orders?page=${1 + Math.floor(Math.random() * 3)}&size=10`, 'orders');
    const items = r.status === 200 ? r.json('data.items') || [] : [];
    if (items.length) get(t, `/api/shop/orders/${pick(items).id}`, 'order-detail');
  }],
  [8, (t) => get(t, '/api/shop/feedback?page=1&size=10', 'feedback')],
  [5, (t) => { get(t, '/api/shop/employees?page=1&size=20', 'employees'); get(t, '/api/shop/roles', 'roles'); }],
  [9, (t) => {
    const r = get(t, `/api/shop/threads?channel=${pick(['USERS', 'ADMIN', 'PETITION'])}&page=1&size=20`, 'threads');
    const items = r.status === 200 ? r.json('data.items') || [] : [];
    if (items.length) get(t, `/api/shop/threads/${pick(items).id}/messages?size=30`, 'thread-messages');
  }],
  [8, (t) => get(t, '/api/notices', 'notices')],
];

export default function (data) {
  const token = data.tokens[(__VU - 1) % data.tokens.length];
  let roll = Math.random() * 100;
  for (const [weight, screen] of SCREENS) {
    roll -= weight;
    if (roll <= 0) { screen(token); break; }
  }
  sleep(think());
}
