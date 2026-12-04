import http from 'k6/http';
import { check, sleep } from 'k6';
import { uuidv4 } from 'https://jslib.k6.io/k6-utils/1.6.0/index.js';

export const options = {
    stages: [
        { duration: '10s', target: 20 }, // Ramp up to 20 virtual users
        { duration: '30s', target: 50 }, // Sustain 50 concurrent virtual users
        { duration: '10s', target: 0 },  // Ramp down
    ],
    thresholds: {
        http_req_duration: ['p(95)<150'], // 95% of requests complete under 150ms
        http_req_failed: ['rate<0.01'],   // Less than 1% error rate
    },
};

const BASE_URL = 'http://localhost:8080/api/v1';

export function setup() {
    const chfAccounts = [];
    const eurAccounts = [];

    for (let i = 0; i < 50; i++) {
        const resChf = http.post(`${BASE_URL}/accounts`, JSON.stringify({
            ownerName: `LoadUser-CHF-${i}`,
            currency: 'CHF',
            initialBalance: 100000.0000,
        }), { headers: { 'Content-Type': 'application/json' } });
        chfAccounts.push(resChf.json('id'));

        const resEur = http.post(`${BASE_URL}/accounts`, JSON.stringify({
            ownerName: `LoadUser-EUR-${i}`,
            currency: 'EUR',
            initialBalance: 100000.0000,
        }), { headers: { 'Content-Type': 'application/json' } });
        eurAccounts.push(resEur.json('id'));
    }

    return { chfAccounts, eurAccounts };
}

export default function (data) {
    const idx = Math.floor(Math.random() * data.chfAccounts.length);
    const payload = JSON.stringify({
        fromAccountId: data.chfAccounts[idx],
        toAccountId: data.eurAccounts[idx],
        amount: 1.5000,
        description: 'k6 multi-account FX payment',
    });

    const params = {
        headers: {
            'Content-Type': 'application/json',
            'Idempotency-Key': uuidv4(),
        },
    };

    const res = http.post(`${BASE_URL}/payments`, payload, params);
    check(res, {
        'status is 201': (r) => r.status === 201,
    });
}