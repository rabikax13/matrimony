\set ON_ERROR_STOP on
\set viewer '00000000-0000-0000-0000-000000000000'

BEGIN;
CREATE SCHEMA matrimony_search_benchmark;
SET LOCAL search_path TO matrimony_search_benchmark;

\ir ../matrimony-backend/src/main/resources/db/migration/V1__create_account_tables.sql
\ir ../matrimony-backend/src/main/resources/db/migration/V6__create_profiles.sql

INSERT INTO accounts (id, role, status)
SELECT md5('account-' || n)::uuid, 'MEMBER', CASE WHEN n % 19 = 0 THEN 'PENDING' ELSE 'ACTIVE' END
FROM generate_series(1, 10000) AS n;

INSERT INTO profiles (id, account_id, full_name, gender, date_of_birth, marital_status, height_cm,
                      city, education, occupation, approval_status, created_at)
SELECT md5('profile-' || n)::uuid, md5('account-' || n)::uuid, 'Fake profile ' || n,
       CASE WHEN (n / 3) % 2 = 0 THEN 'FEMALE' ELSE 'MALE' END,
       DATE '2006-01-01' - ((n * 103) % 12200),
       CASE WHEN (n / 7) % 8 = 0 THEN 'Divorced' ELSE 'Never married' END,
       145 + ((n * 37) % 55),
       CASE WHEN n % 25 = 1 THEN 'Chennai' ELSE 'Benchmark city ' || (n % 25) END,
       CASE WHEN (n / 11) % 2 = 0 THEN 'Bachelor''s' ELSE 'Master''s' END,
       'Engineer', CASE WHEN (n / 4) % 5 = 0 THEN 'DRAFT' ELSE 'APPROVED' END,
       TIMESTAMPTZ '2026-01-01 00:00:00+00' + n * INTERVAL '1 minute'
FROM generate_series(1, 10000) AS n;

ANALYZE accounts;
ANALYZE profiles;

SELECT count(*) AS fake_profiles FROM profiles;

PREPARE first_page (uuid) AS
SELECT p.id, p.full_name, p.gender, p.date_of_birth, p.marital_status,
       p.height_cm, p.city, p.education, p.occupation, p.created_at
FROM profiles p JOIN accounts a ON a.id = p.account_id
WHERE p.approval_status = 'APPROVED' AND a.status = 'ACTIVE' AND a.role = 'MEMBER'
  AND p.account_id <> $1
ORDER BY p.created_at DESC, p.id DESC LIMIT 21;

PREPARE city_page (uuid, text) AS
SELECT p.id, p.full_name, p.gender, p.date_of_birth, p.marital_status,
       p.height_cm, p.city, p.education, p.occupation, p.created_at
FROM profiles p JOIN accounts a ON a.id = p.account_id
WHERE p.approval_status = 'APPROVED' AND a.status = 'ACTIVE' AND a.role = 'MEMBER'
  AND p.account_id <> $1 AND lower(p.city) = lower($2)
ORDER BY p.created_at DESC, p.id DESC LIMIT 21;

PREPARE age_page (uuid, date, date) AS
SELECT p.id, p.full_name, p.gender, p.date_of_birth, p.marital_status,
       p.height_cm, p.city, p.education, p.occupation, p.created_at
FROM profiles p JOIN accounts a ON a.id = p.account_id
WHERE p.approval_status = 'APPROVED' AND a.status = 'ACTIVE' AND a.role = 'MEMBER'
  AND p.account_id <> $1 AND p.date_of_birth <= $2 AND p.date_of_birth > $3
ORDER BY p.created_at DESC, p.id DESC LIMIT 21;

PREPARE later_page (uuid, timestamptz, uuid) AS
SELECT p.id, p.full_name, p.gender, p.date_of_birth, p.marital_status,
       p.height_cm, p.city, p.education, p.occupation, p.created_at
FROM profiles p JOIN accounts a ON a.id = p.account_id
WHERE p.approval_status = 'APPROVED' AND a.status = 'ACTIVE' AND a.role = 'MEMBER'
  AND p.account_id <> $1 AND (p.created_at, p.id) < ($2, $3)
ORDER BY p.created_at DESC, p.id DESC LIMIT 21;

\echo Before indexes: first page
EXPLAIN (ANALYZE, BUFFERS) EXECUTE first_page(:'viewer');
\echo Before indexes: city filter
EXPLAIN (ANALYZE, BUFFERS) EXECUTE city_page(:'viewer', 'Chennai');
\echo Before indexes: selective age filter
EXPLAIN (ANALYZE, BUFFERS) EXECUTE age_page(:'viewer', '1972-09-01', '1971-09-01');
\echo Before indexes: later page
EXPLAIN (ANALYZE, BUFFERS) EXECUTE later_page(:'viewer', '2026-01-02 00:00:00+00', 'ffffffff-ffff-ffff-ffff-ffffffffffff');

\ir ../matrimony-backend/src/main/resources/db/migration/V10__index_approved_profile_search.sql
ANALYZE profiles;

\echo After indexes: first page
EXPLAIN (ANALYZE, BUFFERS) EXECUTE first_page(:'viewer');
\echo After indexes: city filter
EXPLAIN (ANALYZE, BUFFERS) EXECUTE city_page(:'viewer', 'Chennai');
\echo After indexes: selective age filter
EXPLAIN (ANALYZE, BUFFERS) EXECUTE age_page(:'viewer', '1972-09-01', '1971-09-01');
\echo After indexes: later page
EXPLAIN (ANALYZE, BUFFERS) EXECUTE later_page(:'viewer', '2026-01-02 00:00:00+00', 'ffffffff-ffff-ffff-ffff-ffffffffffff');

ROLLBACK;
