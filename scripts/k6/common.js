import { check } from 'k6';
import http from 'k6/http';

export const BASE_URL = (__ENV.BASE_URL || 'https://tomo.p-e.kr').replace(/\/+$/, '');
export const ACCESS_TOKEN = __ENV.ACCESS_TOKEN || '';
export const DEFAULT_PERIOD = __ENV.PERIOD || 'WEEK';
export const DEFAULT_DATE = __ENV.DATE || '';

export function ensureAccessToken() {
  if (!ACCESS_TOKEN) {
    throw new Error(
      'ACCESS_TOKEN 환경변수가 필요합니다. 예: k6 run -e BASE_URL=https://tomo.p-e.kr -e ACCESS_TOKEN=<token> scripts/k6/smoke.js'
    );
  }
}

export function authHeaders() {
  return {
    Authorization: `Bearer ${ACCESS_TOKEN}`,
    Accept: 'application/json',
  };
}

export function buildQuery(params) {
  const entries = Object.entries(params).filter(
    ([, value]) => value !== undefined && value !== null && value !== ''
  );
  if (entries.length === 0) {
    return '';
  }
  return (
    '?' +
    entries
      .map(([key, value]) => `${encodeURIComponent(key)}=${encodeURIComponent(String(value))}`)
      .join('&')
  );
}

export function getJson(path, name) {
  const res = http.get(`${BASE_URL}${path}`, {
    headers: authHeaders(),
    tags: { name: name || path },
  });

  check(res, {
    [`${name || path} status is 200`]: (r) => r.status === 200,
    [`${name || path} success is true`]: (r) => {
      try {
        const body = r.json();
        return body && body.success === true;
      } catch {
        return false;
      }
    },
  });

  return res;
}

export function readEndpoints() {
  const periodQuery = buildQuery({
    period: DEFAULT_PERIOD,
    date: DEFAULT_DATE,
  });
  const sessionListQuery = buildQuery({
    period: DEFAULT_PERIOD,
    date: DEFAULT_DATE,
    page: 0,
    size: 20,
  });

  return [
    { path: '/api/v1/users/me', name: 'GET /api/v1/users/me' },
    { path: '/api/v1/category', name: 'GET /api/v1/category' },
    { path: '/api/v1/todos?page=0&size=20', name: 'GET /api/v1/todos' },
    { path: '/api/v1/focus-sessions/active', name: 'GET /api/v1/focus-sessions/active' },
    { path: `/api/v1/focus-sessions/sessionList${sessionListQuery}`, name: 'GET /api/v1/focus-sessions/sessionList' },
    { path: `/api/v1/statistics/focus${periodQuery}`, name: 'GET /api/v1/statistics/focus' },
    { path: '/api/v1/notifications?page=0&size=20', name: 'GET /api/v1/notifications' },
  ];
}
