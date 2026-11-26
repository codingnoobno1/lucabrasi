/**
 * Luca Brasi International — k6 Storefront & API Load Test Suite
 *
 * Scenarios (select via SCENARIO env var):
 *   smoke  :   5 VUs for 1m   (baseline functional sanity)
 *   small  :  20 VUs for 3m   (early launch traffic)
 *   normal :  50 VUs for 5m   (steady storefront browsing + API reads)
 *   promo  : 100 VUs for 5m   (WhatsApp/Instagram campaign burst)
 *   stress : 200 VUs ramp 5m  (break-point discovery — NEVER run against live payment keys)
 *
 * Example:
 *   k6 run -e BASE_URL=https://lucabrasiinternational.com -e SCENARIO=normal load-tests/k6-storefront.js
 */
import http from 'k6/http';
import { check, group, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');
const SCENARIO = (__ENV.SCENARIO || 'smoke').toLowerCase();

const apiErrors = new Rate('api_errors');
const catalogLatency = new Trend('catalog_latency_ms');
const productLatency = new Trend('product_detail_latency_ms');

const scenarioConfigs = {
  smoke: {
    executor: 'constant-vus',
    vus: 5,
    duration: '1m',
  },
  small: {
    executor: 'ramping-vus',
    startVUs: 2,
    stages: [
      { duration: '30s', target: 20 },
      { duration: '2m', target: 20 },
      { duration: '30s', target: 0 },
    ],
  },
  normal: {
    executor: 'ramping-vus',
    startVUs: 5,
    stages: [
      { duration: '1m', target: 50 },
      { duration: '3m', target: 50 },
      { duration: '1m', target: 0 },
    ],
  },
  promo: {
    executor: 'ramping-vus',
    startVUs: 10,
    stages: [
      { duration: '1m', target: 100 },
      { duration: '3m', target: 100 },
      { duration: '1m', target: 0 },
    ],
  },
  stress: {
    executor: 'ramping-vus',
    startVUs: 20,
    stages: [
      { duration: '1m', target: 100 },
      { duration: '2m', target: 200 },
      { duration: '1m', target: 200 },
      { duration: '1m', target: 0 },
    ],
  },
};

export const options = {
  scenarios: {
    selected: scenarioConfigs[SCENARIO] || scenarioConfigs.smoke,
  },
  thresholds: {
    http_req_failed: ['rate<0.02'],
    http_req_duration: ['p(95)<1200', 'p(99)<2500'],
    api_errors: ['rate<0.02'],
  },
};

const PRODUCT_SLUGS = [
  'bravura-oxford-oxblood',
  'imperial-navy-blazer',
  'regent-ivory-shirt',
  'milano-monk-strap',
  'signature-royal-vest',
];

export default function () {
  group('Storefront & Health', () => {
    const health = http.get(`${BASE_URL}/api/v1/health`);
    const ok = check(health, { 'health 200': (r) => r.status === 200 });
    apiErrors.add(!ok);
  });

  group('Catalog & Categories', () => {
    const res = http.get(`${BASE_URL}/api/v1/products`);
    catalogLatency.add(res.timings.duration);
    const ok = check(res, {
      'products 200': (r) => r.status === 200,
      'products non-empty': (r) => r.body && r.body.includes('bravura-oxford-oxblood'),
    });
    apiErrors.add(!ok);

    const cats = http.get(`${BASE_URL}/api/v1/categories`);
    apiErrors.add(!check(cats, { 'categories 200': (r) => r.status === 200 }));
  });

  group('Product Detail Read', () => {
    const slug = PRODUCT_SLUGS[Math.floor(Math.random() * PRODUCT_SLUGS.length)];
    const res = http.get(`${BASE_URL}/api/v1/products/${slug}`);
    productLatency.add(res.timings.duration);
    apiErrors.add(!check(res, { 'product detail 200': (r) => r.status === 200 }));
  });

  group('Dealer Coupon Validation (Read-Only)', () => {
    const res = http.post(
      `${BASE_URL}/api/v1/coupons/validate`,
      JSON.stringify({ code: 'LBI-DEALER-01', subtotalRupees: 5799 }),
      { headers: { 'Content-Type': 'application/json' } },
    );
    apiErrors.add(!check(res, { 'coupon validate 200': (r) => r.status === 200 }));
  });

  sleep(1);
}
