import { group, sleep } from 'k6';
import { ensureAccessToken, getJson, readEndpoints } from './common.js';

export const options = {
  stages: [
    { duration: __ENV.STEP_DURATION || '5m', target: 100 },
    { duration: __ENV.STEP_DURATION || '5m', target: 200 },
    { duration: __ENV.STEP_DURATION || '5m', target: 300 },
    { duration: __ENV.STEP_DURATION || '5m', target: 500 },
    { duration: '2m', target: 0 },
  ],
  thresholds: {
    http_req_failed: ['rate<0.05'],
    http_req_duration: ['p(95)<1500'],
  },
};

export function setup() {
  ensureAccessToken();
}

export default function () {
  group('stress-read-traffic', () => {
    for (const endpoint of readEndpoints()) {
      getJson(endpoint.path, endpoint.name);
    }
  });
  sleep(Number(__ENV.SLEEP_SECONDS || 0.5));
}
