# Library Loans API

Java 17, Spring Boot 4.2.0 and PostgreSQL. Model titles, physical copies, members and loan history; list each member's current books and prevent double lending in the database.

**Live API:** https://siddhesh-library-loans-2gad.onrender.com

**Example current loans:** [https://siddhesh-library-loans-2gad.onrender.com/api/v1/members/42/loans/current](https://siddhesh-library-loans-2gad.onrender.com/api/v1/members/42/loans/current)

## Quick start

Prerequisites: JDK 17, Maven 3.9 (local verification: 3.9.16), PostgreSQL 17 or Docker Compose v2, and curl. The integration suite uses an isolated PostgreSQL 14.19 binary and requires neither Docker nor a pre-existing database.

```sh
git clone https://github.com/siddhesh1405/library-loans-service.git
cd library-loans-service
export DATABASE_PASSWORD='choose-a-local-password'
docker compose up -d --wait
mvn spring-boot:run -Dspring-boot.run.profiles=demo
```

Compose publishes PostgreSQL only on localhost port **5433**. The API defaults to **8081**, so it can run alongside a service on 8080. The demo profile inserts 1,000 books, 15,000 physical copies, 1,000 members and **12,000 loans** (10,000 returned; 2,000 current). It preserves existing rows on restart. Without the demo profile, the schema starts empty.

If you have PostgreSQL instead of Docker, create a dedicated `library_loans` database and `library` user with permission to create tables there, then set the variables below to its connection details. Do not point this application at another application's database. Start/stop Java with Maven/Ctrl+C; `docker compose stop` retains the database volume.

On macOS, if Maven uses a different JDK:

```sh
export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
export PATH="$JAVA_HOME/bin:$PATH"
```

## Try the important query

```sh
curl -i http://localhost:8081/api/v1/members/42/loans/current
```

A fresh demo returns `200` with two active loans, newest first:

```json
{
  "memberId": 42,
  "items": [
    {"id":11042,"memberId":42,"copyId":11042,"title":"Book 42","borrowedAt":"2026-01-08T16:02:00Z","dueAt":"2026-01-22T16:02:00Z"},
    {"id":10042,"memberId":42,"copyId":10042,"title":"Book 42","borrowedAt":"2026-01-07T23:22:00Z","dueAt":"2026-01-21T23:22:00Z"}
  ],
  "limit": 100,
  "offset": 0,
  "nextOffset": null
}
```

The timestamps above describe the deterministic seed, not a promise that a loan isn't overdue. **Current means `returned_at IS NULL`**, regardless of its due date. Use `?limit=1` then `?limit=1&offset=1` to exercise pagination. The response includes `nextOffset` only when there are more results. Sorting uses borrowed timestamp descending and loan ID descending as a stable tie-breaker.

## Create, reject a duplicate, and return a copy

Copy 13000 is initially available:

```sh
curl -i -X POST http://localhost:8081/api/v1/loans \
  -H 'Content-Type: application/json' -d '{"memberId":42,"copyId":13000}'
```

Expected `201` with the new loan, title and due date (14 days after borrowing). Location points to the member's current-loans collection. Repeat while it is active: `409 copy_already_on_loan`. Use the actual returned loan ID below:

```sh
curl -i -X POST http://localhost:8081/api/v1/loans/YOUR_LOAN_ID/return
```

Returns `204`. The copy can now be lent again; historical rows are retained. Repeating the return keeps the original return timestamp and returns `204`. The create operation is not idempotent: a retry while the loan remains active gets a conflict rather than silently creating a second loan.

## API reference

| Method and path | Input | Success | Expected errors |
| --- | --- | --- | --- |
| GET /api/v1/members/{memberId}/loans/current | Positive member ID; limit 1..200 (default 100); offset 0..1000000 (default 0) | 200 with memberId/items/limit/offset/nextOffset; each item has title and dueAt | 400 invalid ID/query parameter; 404 unknown member; 503 database unavailable |
| POST /api/v1/loans | JSON object with only positive integer memberId and copyId | 201 with loan details; Location current-loans collection | 400 malformed/missing/unknown/wrong-type fields; 404 unknown copy/member; 409 copy already on loan or database conflict; 415 unsupported content type; 503 database unavailable |
| POST /api/v1/loans/{loanId}/return | Positive loan ID, no body required | 204, no response body | 400 invalid ID; 404 unknown loan; 409 stored-data conflict; 503 database unavailable |
| GET /health or GET / | None | 200 process status | Does not probe database |

An existing member with no active loans gets `200` and an empty array, not `404`. Invalid input is rejected before writes and names the field. Malformed JSON names `body`:

```json
{"error":"validation_failed","fields":{"memberId":"is required","copyId":"is required"}}
```

Framework errors (such as unsupported methods or paths) may use a different JSON format. Unexpected internal failures can return a generic 500. Stack traces and database exception messages are not returned to callers. Reads use Cache-Control: no-store.

## Data model

```mermaid
erDiagram
    BOOKS ||--o{ COPIES : has
    COPIES ||--o{ LOANS : loan_history
    MEMBERS ||--o{ LOANS : borrows
```

- `books(id, title, author)` describes a title, not a physical object.
- `copies(id, book_id, barcode)` identifies each physical copy. `book_id` is a foreign key; barcode is unique.
- `members(id, name)` describes a borrower.
- `loans(id, member_id, copy_id, borrowed_at, due_at, returned_at)` records a loan. Member and copy references are foreign keys. Due date must be after borrowing; a return cannot precede borrowing. All timestamps include time zone.

No cascading deletes are defined: referenced records cannot silently disappear with their history. Application values use JDBC bound parameters.

## Why double lending cannot bypass the API

```sql
CREATE UNIQUE INDEX ux_loans_active_copy
ON loans(copy_id) WHERE returned_at IS NULL;
```

The database permits only one unreturned loan for each physical copy. Two overlapping inserts cannot both succeed, even from different application instances or direct SQL. The winning request returns 201; the other receives PostgreSQL's uniqueness failure, mapped to 409. An application-only availability check would have a check-then-insert race. Returned loans leave the partial index, allowing the same copy to be lent again without deleting history. A single insert/update statement is atomic; a multi-statement transaction is not needed to enforce this particular rule.

## Query performance

The query joins loans → copies → books, filters the given member and unreturned loans, and orders newest first. It fetches one extra row to determine `nextOffset`, avoiding a separate count query.

```sql
CREATE INDEX ix_loans_member_current
ON loans(member_id, borrowed_at DESC, id DESC)
INCLUDE (copy_id, due_at) WHERE returned_at IS NULL;
```

The member prefix finds matching active loans; included columns make covering scans possible, but PostgreSQL chooses the actual plan. In the recorded run it chose a bitmap scan and a small final sort; **we do not force or claim an index-only scan**. The uniqueness index remains in place during the baseline, so the baseline need not be a sequential scan. Both versions already satisfy 200 ms locally; the measured difference is small at this dataset size.

The following are actual test-generated plans and HTTP measurements. Reproduce with `mvn verify`; fresh evidence is written to `target/performance.md` and uploaded by GitHub Actions. Only run index-removal experiments on disposable/local databases, not on a live shared database.

### Measurement environment and results

Generated by `mvn verify`, using real embedded PostgreSQL and the running HTTP API.
Each sample requests `/api/v1/members/42/loans/current?limit=100&offset=0`.
Each phase has 10 warmup requests, then 100 sequential timed requests (one client, loopback HTTP).
Times include HTTP, validation, member lookup, database joins and JSON serialisation.
Connection pool size: 5. No artificial planner settings; ANALYZE used before each plan.
Before phase drops only the performance index; primary/foreign-key structure and active-copy uniqueness remain.
No concurrent load during measurement. These are local warm measurements, not public internet/cold-start guarantees.

Environment: Mac OS X aarch64, Java 17.0.12, CPUs 10.

PostgreSQL: PostgreSQL 14.19 on x86_64-apple-darwin23.6.0, compiled by Apple clang version 16.0.0 (clang-1600.0.26.6), 64-bit

Loan rows: 12004 (12,000 deterministic seeded loans plus test-created records). Member 42 has 2 current loans.

| Phase | HTTP p50 ms | HTTP p95 ms | HTTP max ms |
| --- | ---: | ---: | ---: |
| Before | 1.320 | 2.049 | 6.146 |
| After | 1.042 | 2.115 | 3.238 |

### Before performance index

```text
Limit  (cost=106.54..106.54 rows=2 width=48) (actual time=0.105..0.105 rows=2 loops=1)
  Buffers: shared hit=37
  ->  Sort  (cost=106.54..106.54 rows=2 width=48) (actual time=0.105..0.105 rows=2 loops=1)
        Sort Key: l.borrowed_at DESC, l.id DESC
        Sort Method: quicksort  Memory: 25kB
        Buffers: shared hit=37
        ->  Nested Loop  (cost=0.84..106.53 rows=2 width=48) (actual time=0.012..0.103 rows=2 loops=1)
              Buffers: shared hit=37
              ->  Nested Loop  (cost=0.56..105.94 rows=2 width=48) (actual time=0.010..0.100 rows=2 loops=1)
                    Buffers: shared hit=31
                    ->  Index Scan using ux_loans_active_copy on loans l  (cost=0.28..89.33 rows=2 width=40) (actual time=0.005..0.092 rows=2 loops=1)
                          Filter: (member_id = '42'::bigint)
                          Rows Removed by Filter: 2001
                          Buffers: shared hit=25
                    ->  Index Scan using copies_pkey on copies c  (cost=0.29..8.30 rows=1 width=16) (actual time=0.003..0.003 rows=1 loops=2)
                          Index Cond: (id = l.copy_id)
                          Buffers: shared hit=6
              ->  Index Scan using books_pkey on books b  (cost=0.28..0.30 rows=1 width=16) (actual time=0.001..0.001 rows=1 loops=2)
                    Index Cond: (id = c.book_id)
                    Buffers: shared hit=6
Planning:
  Buffers: shared hit=52
Planning Time: 0.130 ms
Execution Time: 0.115 ms
```

### After performance index

```text
Limit  (cost=28.72..28.73 rows=2 width=48) (actual time=0.021..0.021 rows=2 loops=1)
  Buffers: shared hit=14 read=2
  ->  Sort  (cost=28.72..28.73 rows=2 width=48) (actual time=0.020..0.021 rows=2 loops=1)
        Sort Key: l.borrowed_at DESC, l.id DESC
        Sort Method: quicksort  Memory: 25kB
        Buffers: shared hit=14 read=2
        ->  Nested Loop  (cost=4.85..28.71 rows=2 width=48) (actual time=0.014..0.018 rows=2 loops=1)
              Buffers: shared hit=14 read=2
              ->  Nested Loop  (cost=4.58..28.12 rows=2 width=48) (actual time=0.013..0.016 rows=2 loops=1)
                    Buffers: shared hit=8 read=2
                    ->  Bitmap Heap Scan on loans l  (cost=4.29..11.51 rows=2 width=40) (actual time=0.009..0.010 rows=2 loops=1)
                          Recheck Cond: ((member_id = '42'::bigint) AND (returned_at IS NULL))
                          Heap Blocks: exact=2
                          Buffers: shared hit=2 read=2
                          ->  Bitmap Index Scan on ix_loans_member_current  (cost=0.00..4.29 rows=2 width=0) (actual time=0.007..0.007 rows=2 loops=1)
                                Index Cond: (member_id = '42'::bigint)
                                Buffers: shared read=2
                    ->  Index Scan using copies_pkey on copies c  (cost=0.29..8.30 rows=1 width=16) (actual time=0.002..0.002 rows=1 loops=2)
                          Index Cond: (id = l.copy_id)
                          Buffers: shared hit=6
              ->  Index Scan using books_pkey on books b  (cost=0.28..0.30 rows=1 width=16) (actual time=0.001..0.001 rows=1 loops=2)
                    Index Cond: (id = c.book_id)
                    Buffers: shared hit=6
Planning:
  Buffers: shared hit=48 read=1
Planning Time: 0.153 ms
Execution Time: 0.033 ms
```


## Tests

```sh
mvn verify
```

Seven tests run against an isolated real PostgreSQL process and a real HTTP server. They cover foreign keys, seeded counts, current-only filtering, newest-first order and tie-breaking, pagination, invalid input with no rows inserted, missing records, direct-SQL attempts to double-lend, eight concurrent borrowers for one copy (one 201, seven 409), returning/re-lending, preserved return timestamps, repeatable demo seeding, and before/after query plans plus warm HTTP timing.

The embedded PostgreSQL binary is downloaded on first use and cannot run as root. Linux/macOS supported; CI runs on Ubuntu. The performance test asserts warm p95 under 200 ms, not an absolute latency guarantee on arbitrary hardware or hosting. The recorded local maximum was also below 200 ms. Test-created loans explain why the recorded total exceeds 12,000 slightly. Test databases are separate from configured runtime databases.

## Configuration

| Variable | Default | Source / whether required |
| --- | --- | --- |
| PORT | 8081 | Optional hosting-assigned HTTP port |
| DATABASE_URL | JDBC URL composed from host/port/name | Optional complete `jdbc:postgresql://...` URL; do not use raw postgres:// |
| DATABASE_HOST | localhost | PostgreSQL provider hostname; optional locally |
| DATABASE_PORT | 5433 | PostgreSQL provider port; optional locally |
| DATABASE_NAME | library_loans | Dedicated database name |
| DATABASE_USERNAME | library | Provider/local database user; needs schema/table permissions |
| DATABASE_PASSWORD | empty | Provider/local password; required for password-authenticated servers |
| SPRING_PROFILES_ACTIVE | none | Set `demo` to initialise the deterministic seed, optional otherwise |

The service needs a reachable database to start. Supply secrets in your shell or hosting environment, never source control. For providers requiring TLS, put the required SSL options in DATABASE_URL. `schema.sql` uses IF NOT EXISTS for startup but is not a migration history; changing an existing schema needs versioned migrations. Demo seeding is for a dedicated single-instance demo, not a multi-replica production import process.

## Deployment and limits

The Dockerfile builds the JAR, then runs Java as a non-root user. `render.yaml` provisions only this application; connect a dedicated Neon Free database using secret environment variables. It never references the short-link service or its database. See [DEPLOYMENT.md](DEPLOYMENT.md). The live API was deployed and verified on 22 December 2026; see [live verification](docs/live-verification.md) for functional checks and public-network timing conditions.

This is a small demo with no authentication, user creation, book management, renewal, reservation or fines. Anyone able to reach it can inspect demo loans and borrow/return copies. Do not put real personal data in it. The seed includes fictional names and deliberately overdue active loans. Offset pagination can shift under concurrent inserts; deep offsets cost more work. For a larger workload use keyset pagination, measure distribution/skew and load, add authorisation and abuse controls, introduce versioned migrations, and configure database backups.

At ten times the traffic/data, profile the actual endpoint and connection-pool wait times before adding infrastructure. More indexes consume storage and write time; maintain only those supported by real query plans. Local loopback warm timings exclude TLS, internet latency and free-host cold starts.
