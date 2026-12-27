import { group, sleep } from 'k6';
import { ensureAccessToken, getJson, readEndpoints } from './common.js';

export const options = {
  stages: [
    { duration: '1m', target: 50 },
    { duration: '30s', target: 300 },
    { duration: '1m', target: 300 },
    { duration: '30s', target: 50 },
    { duration: '1m', target: 50 },
    { duration: '30s', target: 0 },
  ],
  thresholds: {
    checks: ['rate==1'],
    http_req_failed: ['rate<0.05'],
    http_req_duration: ['p(95)<1500'],
  },
};

export function setup() {
  ensureAccessToken();
}

export default function () {
  group('spike-read-traffic', () => {
    for (const endpoint of readEndpoints()) {
      getJson(endpoint.path, endpoint.name);
    }
  });
  sleep(Number(__ENV.SLEEP_SECONDS || 1));
}
