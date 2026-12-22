/**
 * Kasi Hub Load Test — Public Discovery, Category Caching & Health Endpoints
 *
 * Usage:
 *   brew install k6
 *   BASE_URL=http://localhost:8080 k6 run load-tests/k6-nearby-and-auth.js
 */
import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

export const options = {
  stages: [
    { duration: '20s', target: 10 }, // ramp up
    { duration: '40s', target: 25 }, // steady state
    { duration: '15s', target: 0 },  // ramp down
  ],
  thresholds: {
    http_req_duration: ['p(95)<500', 'p(99)<1000'],
    http_req_failed: ['rate<0.01'],
  },
};

export default function () {
  // 1. Actuator health probe
  const healthRes = http.get(`${BASE_URL}/actuator/health`);
  check(healthRes, {
    'health status is 200': (r) => r.status === 200,
    'request id echoed': (r) => Boolean(r.headers['X-Request-Id']),
  });

  // 2. Cached category summary counts
  const catRes = http.get(`${BASE_URL}/api/v1/categories`);
  check(catRes, {
    'categories status is 200': (r) => r.status === 200,
    'categories cache-control set': (r) => (r.headers['Cache-Control'] || '').includes('max-age=60'),
  });

  // 3. Paginated nearby listings around Soweto (-26.2361, 27.9345)
  const nearbyRes = http.get(
    `${BASE_URL}/api/v1/listings/nearby?lat=-26.2361&lng=27.9345&radiusMeters=5000&page=0&size=20`
  );
  check(nearbyRes, {
    'nearby status is 200': (r) => r.status === 200,
    'nearby cache-control set': (r) => (r.headers['Cache-Control'] || '').includes('max-age=15'),
  });

  // 4. Category-filtered nearby listings
  const filteredRes = http.get(
    `${BASE_URL}/api/v1/listings/nearby?lat=-26.2361&lng=27.9345&radiusMeters=5000&category=SCHOOL_TRANSPORT&page=0&size=20`
  );
  check(filteredRes, {
    'filtered nearby status is 200': (r) => r.status === 200,
  });

  sleep(0.5);
}
