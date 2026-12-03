// Load test: p95 latency of POST /api/v1/bookings and GET /api/v1/providers/{slug}/slots.
//
// Run with Docker (no k6 install needed), against a local instance:
//   docker run --rm -i -e BASE_URL=http://host.docker.internal:8080 grafana/k6 run - < load-test/booking.js
// Options (environment variables): BASE_URL, VUS (default 10), DURATION per scenario (default 30s).
//
// It creates its own data through the public API (one provider per virtual user, plus customers),
// so it needs no database access. Every run uses new e-mails and slugs. Against a shared or
// production environment that data stays there: run it only where that is acceptable.
//
// What is measured:
//   bookings: every request books a different 15-minute slot, spread over VUS providers, so
//             requests almost never queue on the per-provider lock. This is the latency of a normal
//             booking; every request should get 201.
//             (Contention for one slot is measured by the concurrency test: 50 requests, 1 succeeds.)
//   slots:    free slots of a random provider on a random day of the next 30 days (public endpoint).
// The two scenarios run one after the other, so neither distorts the other's numbers.

import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';
import { randomIntBetween } from 'https://jslib.k6.io/k6-utils/1.4.0/index.js';

const BASE_URL = (__ENV.BASE_URL || 'http://localhost:8080').replace(/\/$/, '');
const API = `${BASE_URL}/api/v1`;
const VUS = parseInt(__ENV.VUS || '10', 10);
const DURATION = __ENV.DURATION || '30s';
const SLOT_MINUTES = 15;
const SLOTS_PER_DAY = 95; // availability 00:00-23:45 UTC, 15-minute offering

export const options = {
    scenarios: {
        bookings: { executor: 'constant-vus', exec: 'book', vus: VUS, duration: DURATION },
        slots: { executor: 'constant-vus', exec: 'freeSlots', vus: VUS, duration: DURATION, startTime: DURATION },
    },
    // Thresholds make k6 print p95 per scenario; generous limits, they only flag a broken run.
    thresholds: {
        'http_req_duration{scenario:bookings}': ['p(95)<2000'],
        'http_req_duration{scenario:slots}': ['p(95)<2000'],
        'checks{scenario:bookings}': ['rate>0.99'],
        'checks{scenario:slots}': ['rate>0.99'],
    },
    setupTimeout: '120s',
};

const JSON_HEADERS = { 'Content-Type': 'application/json' };

function post(path, body, token) {
    const headers = token ? { ...JSON_HEADERS, Authorization: `Bearer ${token}` } : JSON_HEADERS;
    return http.post(`${API}${path}`, JSON.stringify(body), { headers, tags: { name: path } });
}

function registerAndLogin(role, email, password, extra) {
    const registered = post('/auth/register', { email, password, role, name: `Load ${role}`, ...extra });
    if (registered.status !== 201) {
        throw new Error(`register ${role} failed: ${registered.status} ${registered.body}`);
    }
    return post('/auth/login', { email, password }).json('accessToken');
}

// Runs once, before the scenarios; its requests are not part of the measured scenarios.
export function setup() {
    const run = `${Date.now().toString(36)}${randomIntBetween(0, 1e6).toString(36)}`;
    const password = `load-${run}-password`; // throwaway accounts, not a secret
    const days = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'];
    const providers = [];
    const customers = [];
    for (let i = 0; i < VUS; i++) {
        const slug = `load-${run}-${i}`;
        const token = registerAndLogin('PROVIDER', `${slug}@example.com`, password, { timeZone: 'UTC', slug });
        http.put(`${API}/providers/me/availability`,
            JSON.stringify({ windows: days.map((dayOfWeek) => ({ dayOfWeek, start: '00:00', end: '23:45' })) }),
            { headers: { ...JSON_HEADERS, Authorization: `Bearer ${token}` } });
        const offering = post('/providers/me/offerings',
            { name: 'Load test session', durationMinutes: SLOT_MINUTES, price: '10.00' }, token).json();
        providers.push({ slug, offeringId: offering.id });
        customers.push(registerAndLogin('CUSTOMER', `customer-${run}-${i}@example.com`, password, {}));
    }
    const tomorrow = new Date();
    tomorrow.setUTCHours(0, 0, 0, 0);
    tomorrow.setUTCDate(tomorrow.getUTCDate() + 1);
    return { providers, customers, firstDay: tomorrow.getTime() };
}

// Iteration i (numbered across all virtual users of the scenario, so each number is used once) books
// slot floor(i / VUS) of provider i % VUS: every request a different provider/slot pair, never a
// conflict. (__VU cannot be used for this: k6 numbers VUs across all scenarios, not per scenario.)
export function book(data) {
    const i = exec.scenario.iterationInTest;
    const provider = data.providers[i % VUS];
    const customer = data.customers[i % VUS];
    const slot = Math.floor(i / VUS);
    const startAt = new Date(data.firstDay
        + Math.floor(slot / SLOTS_PER_DAY) * 24 * 60 * 60 * 1000
        + (slot % SLOTS_PER_DAY) * SLOT_MINUTES * 60 * 1000);
    const res = post('/bookings',
        { offeringId: provider.offeringId, startAt: startAt.toISOString().replace('.000Z', 'Z') },
        customer);
    check(res, { 'booking created (201)': (r) => r.status === 201 });
}

export function freeSlots(data) {
    const provider = data.providers[randomIntBetween(0, data.providers.length - 1)];
    const day = new Date(data.firstDay + randomIntBetween(0, 29) * 24 * 60 * 60 * 1000).toISOString().slice(0, 10);
    const res = http.get(`${API}/providers/${provider.slug}/slots?offeringId=${provider.offeringId}&date=${day}`,
        { tags: { name: '/providers/{slug}/slots' } });
    check(res, { 'slots listed (200)': (r) => r.status === 200 });
}
