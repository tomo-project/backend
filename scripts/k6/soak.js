import { group, sleep } from 'k6';
import { ensureAccessToken, getJson, readEndpoints } from './common.js';

export const options = {
  stages: [
    { duration: '2m', target: Number(__ENV.TARGET_VUS || 100) },
    { duration: __ENV.HOLD || '45m', target: Number(__ENV.TARGET_VUS || 100) },
    { duration: '2m', target: 0 },
  ],
  thresholds: {
    checks: ['rate==1'],
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500', 'p(99)<1000'],
  },
};

export function setup() {
  ensureAccessToken();
}

export default function () {
  group('soak-read-traffic', () => {
    for (const endpoint of readEndpoints()) {
      getJson(endpoint.path, endpoint.name);
    }
  });
  sleep(Number(__ENV.SLEEP_SECONDS || 1));
}
