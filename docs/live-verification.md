# Live verification — 22 December 2026

API: https://siddhesh-library-loans-2gad.onrender.com

Example: https://siddhesh-library-loans-2gad.onrender.com/api/v1/members/42/loans/current

Separate free Render web service and dedicated Neon Free PostgreSQL 17 project, both Frankfurt. No short-link resources reused or changed. JDBC connections use TLS with full certificate and hostname verification. Secrets are runtime environment values, not committed files.

## Checks performed

The public API returned the seeded member42 loans in expected order (11042, then 10042), with titles and due dates; pagination returned distinct pages. A successful loan prevented another borrower from taking the same copy (409); returning it allowed another loan. Eight concurrent borrowers produced exactly one 201 and seven 409s. Test loans were subsequently returned. Missing members produced 404; invalid parameters and payloads produced 400. SQL checks confirmed 1,000 books, 15,000 copies, 1,000 members and 12,000 original seed loans, plus the active-copy unique index and member-current-loans index. Smoke tests added a few returned historical rows.

```text
health: 200
current loans: correct titles, due dates and order
pagination: correct
borrow/conflict/return/re-lend: passed
8 concurrent borrowers: one 201, seven 409
missing member and validation errors: passed
Warm public HTTPS latency (30 sequential calls): p50=170.6ms p95=215.2ms max=254.8ms
LIVE VERIFICATION PASSED

Warm reused HTTPS connection (30 sequential calls): p50=99.5ms p95=195.2ms max=195.8ms

```

## Timing interpretation

These public samples were measured from the developer's machine in Dublin, with five warmup calls before each 30-request timing phase and no concurrent benchmark load. The first uses Python urllib, creating a fresh HTTPS connection per request. The second uses one persistent http.client.HTTPSConnection. Measurements include network latency; they are samples rather than guarantees. The fresh-connection p95 exceeded 200 ms; the reused-connection sample stayed below 200 ms. Free hosting cold starts or higher load can exceed either result. Do not equate these with the local loopback benchmark documented in the README, which measures a different environment.

The first cold request can be delayed by Render and/or Neon waking from idle. No paid plan was selected. Stay within provider free quotas for continued availability.
