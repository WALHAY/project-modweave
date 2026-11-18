import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const app = new Counter('reads_app');
const reader1 = new Counter('reads_reader1');
const reader2 = new Counter('reads_reader2');
const mirror = new Counter('reads_mirror');
const unexpected = new Counter('reads_unexpected');
const base = __ENV.BASE_URL || 'http://web';

// Expectations and limits are documented before execution in docs/lab05.md.
export const options = {
  scenarios: {
    reads: { executor: 'constant-vus', vus: 12, duration: '60s', exec: 'read' },
    mirror: { executor: 'constant-vus', vus: 2, duration: '60s', exec: 'mirrorRead' },
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500'],
    checks: ['rate>0.99'],
    reads_unexpected: ['count==0'],
  },
};

export function setup() {
  unexpected.add(0);
  for (let i = 0; i < 40; i++) http.get(`${base}/api/v2/categories`);
  http.get(`${base}/mirror/api/v2/categories`);
}

export function read() {
  const response = http.get(`${base}/api/v2/categories`);
  const instance = response.headers['X-Modweave-Instance'];
  check(response, { 'read is 200': r => r.status === 200 });
  ({ app, reader1, reader2 }[instance] || unexpected).add(1);
}

export function mirrorRead() {
  const response = http.get(`${base}/mirror/api/v2/categories`);
  check(response, {
    'mirror is 200': r => r.status === 200,
    'mirror uses separate backend': r => r.headers['X-Modweave-Instance'] === 'mirror-app',
  });
  mirror.add(1);
}
