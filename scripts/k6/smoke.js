import { group, sleep } from 'k6';
import { ensureAccessToken, getJson, readEndpoints } from './common.js';

export const options = {
  vus: Number(__ENV.VUS || 1),
  duration: __ENV.DURATION || '15s',
  thresholds: {
    checks: ['rate==1'],
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<1000'],
  },
};

export function setup() {
  ensureAccessToken();
}

export default function () {
  group('smoke-read-endpoints', () => {
    for (const endpoint of readEndpoints()) {
      getJson(endpoint.path, endpoint.name);
    }
  });
  sleep(1);
}
