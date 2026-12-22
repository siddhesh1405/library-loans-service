-- Deterministic demo data. Re-running never truncates or overwrites existing loans.
INSERT INTO books(id, title, author)
SELECT n, 'Book ' || n, 'Author ' || ((n - 1) % 100 + 1) FROM generate_series(1,1000) n
ON CONFLICT (id) DO NOTHING;
INSERT INTO copies(id, book_id, barcode)
SELECT n, ((n - 1) % 1000) + 1, 'COPY-' || n FROM generate_series(1,15000) n
ON CONFLICT (id) DO NOTHING;
INSERT INTO members(id, name)
SELECT n, 'Member ' || n FROM generate_series(1,1000) n
ON CONFLICT (id) DO NOTHING;
INSERT INTO loans(id, member_id, copy_id, borrowed_at, due_at, returned_at)
SELECT n, ((n - 1) % 1000) + 1, n,
    TIMESTAMPTZ '2026-01-01 00:00:00+00' + n * INTERVAL '1 minute',
    TIMESTAMPTZ '2026-01-15 00:00:00+00' + n * INTERVAL '1 minute',
    CASE WHEN n <= 10000 THEN TIMESTAMPTZ '2026-01-10 00:00:00+00' + n * INTERVAL '1 minute' ELSE NULL END
FROM generate_series(1,12000) n
ON CONFLICT (id) DO NOTHING;
SELECT setval(pg_get_serial_sequence('books','id'), (SELECT MAX(id) FROM books));
SELECT setval(pg_get_serial_sequence('copies','id'), (SELECT MAX(id) FROM copies));
SELECT setval(pg_get_serial_sequence('members','id'), (SELECT MAX(id) FROM members));
SELECT setval(pg_get_serial_sequence('loans','id'), (SELECT MAX(id) FROM loans));
ANALYZE;
