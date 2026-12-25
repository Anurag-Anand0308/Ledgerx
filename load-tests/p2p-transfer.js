/**
 * LedgerX k6 Load & Contention Script (Phase 6)
 *
 * No credentials are hardcoded. Pass values via k6 environment variables:
 *   k6 run `
 *     -e BASE_URL=http://localhost:8080 `
 *     -e SENDER_EMAIL=aarav@ledgerx.local `
 *     -e SENDER_PASSWORD=<password> `
 *     -e RECIPIENT_WALLET_CODE=LDX-W-XXXXXXXXXX `
 *     -e MODE=smoke `
 *     load-tests/p2p-transfer.js
 *
 * Post-test gate: run POST /api/v1/admin/reconciliation/run and verify status == MATCHED (0 discrepancies).
 */
import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/$/, '');
const MODE = __ENV.MODE || 'smoke';
const AMOUNT = __ENV.TRANSFER_AMOUNT || '1.00';

const SCENARIOS = {
  smoke: { vus: 5, duration: '30s' },
  steady: { vus: 20, duration: '1m' },
};

export const options = {
  vus: (SCENARIOS[MODE] || SCENARIOS.smoke).vus,
  duration: (SCENARIOS[MODE] || SCENARIOS.smoke).duration,
  thresholds: {
    http_req_failed: ['rate<0.01'],
    http_req_duration: ['p(95)<500'],
  },
};

export function setup() {
  if (!__ENV.SENDER_EMAIL || !__ENV.SENDER_PASSWORD || !__ENV.RECIPIENT_WALLET_CODE) {
    throw new Error('Missing SENDER_EMAIL, SENDER_PASSWORD, or RECIPIENT_WALLET_CODE env vars.');
  }
  const loginRes = http.post(
    `${BASE_URL}/api/v1/auth/login`,
    JSON.stringify({ email: __ENV.SENDER_EMAIL, password: __ENV.SENDER_PASSWORD }),
    { headers: { 'Content-Type': 'application/json' } }
  );
  check(loginRes, { 'login returned 200': (r) => r.status === 200 });
  const body = loginRes.json();
  return { accessToken: body.accessToken };
}

export default function (data) {
  const idemKey = `k6-vu${__VU}-iter${__ITER}-${Date.now()}`;
  const res = http.post(
    `${BASE_URL}/api/v1/transfers`,
    JSON.stringify({
      recipientWalletCode: __ENV.RECIPIENT_WALLET_CODE,
      amount: AMOUNT,
      description: 'k6 load test transfer',
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${data.accessToken}`,
        'Idempotency-Key': idemKey,
      },
    }
  );

  check(res, {
    'transfer accepted or succeeded': (r) => r.status === 201 || r.status === 202,
  });

  sleep(0.2);
}
