// Admin website traffic: operators on the dashboard, moderation queues, orders, users and audit pages.
import { sleep } from 'k6';
import { get, loginAdmin, pick, stages, think, thresholds } from './lib.js';

export const options = {
  scenarios: { admin: { executor: 'ramping-vus', startVUs: 0, stages: stages(), gracefulRampDown: '30s' } },
  thresholds: thresholds('admin'),
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

export function setup() {
  return { token: loginAdmin() };
}

const PAGES = [
  (t) => get(t, `/api/admin/dashboard?range=${pick(['TODAY', 'LAST_7_DAYS', 'LAST_30_DAYS'])}&tz=Asia%2FShanghai`, 'admin-dashboard'),
  (t) => get(t, '/api/admin/submissions?status=REVIEWING&page=1&size=20', 'admin-review'),
  (t) => get(t, '/api/admin/listings?page=1&size=20', 'admin-listings'),
  (t) => get(t, `/api/admin/orders?page=${1 + Math.floor(Math.random() * 20)}&size=20`, 'admin-orders'),
  (t) => get(t, '/api/admin/reviews?status=UNDER_REVIEW&page=1&size=20', 'admin-reviews'),
  (t) => get(t, '/api/admin/messages?status=PENDING&page=1&size=20', 'admin-messages'),
  (t) => get(t, `/api/admin/shops?page=1&size=20&q=${encodeURIComponent(pick(['', 'pharmacy', '药']))}`, 'admin-shops'),
  (t) => get(t, `/api/admin/users?page=${1 + Math.floor(Math.random() * 50)}&size=20`, 'admin-users'),
  (t) => get(t, '/api/admin/audit?page=1&size=50', 'admin-audit'),
];

export default function (data) {
  pick(PAGES)(data.token);
  sleep(think(2, 8));
}
