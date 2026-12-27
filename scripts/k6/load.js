import { group, sleep } from 'k6';
import { ensureAccessToken, getJson, readEndpoints } from './common.js';

const targetVus = Number(__ENV.TARGET_VUS || 50);

export const options = {
  stages: [
    { duration: __ENV.RAMP_UP || '1m', target: targetVus },
    { duration: __ENV.HOLD || '10m', target: targetVus },
    { duration: __ENV.RAMP_DOWN || '1m', target: 0 },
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
  group('load-read-traffic', () => {
    for (const endpoint of readEndpoints()) {
      getJson(endpoint.path, endpoint.name);
    }
  });
  sleep(Number(__ENV.SLEEP_SECONDS || 1));
}
