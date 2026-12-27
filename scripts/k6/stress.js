import { group, sleep } from 'k6';
import { ensureAccessToken, getJson, readEndpoints } from './common.js';

const rampDuration = __ENV.RAMP_DURATION || '1m';
const stepDuration = __ENV.STEP_DURATION || '5m';

export const options = {
  stages: [
    { duration: rampDuration, target: 100 },
    { duration: stepDuration, target: 100 },
    { duration: rampDuration, target: 200 },
    { duration: stepDuration, target: 200 },
    { duration: rampDuration, target: 300 },
    { duration: stepDuration, target: 300 },
    { duration: rampDuration, target: 500 },
    { duration: stepDuration, target: 500 },
    { duration: '2m', target: 0 },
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
  group('stress-read-traffic', () => {
    for (const endpoint of readEndpoints()) {
      getJson(endpoint.path, endpoint.name);
    }
  });
  sleep(Number(__ENV.SLEEP_SECONDS || 0.5));
}
