# Deployment

This standalone repository belongs to the library-loans API. It does not update the short-link application's Render blueprint.

## Render + Neon (free demo)

The blueprint provisions only a free Docker web service in Frankfurt. PostgreSQL is supplied by a separate Neon Free project, avoiding Render's one-free-database limit. No paid plan is selected.

The initial blueprint asks for DATABASE_URL, DATABASE_USERNAME and DATABASE_PASSWORD as secret values. DATABASE_URL must be a JDBC URL without embedded credentials, e.g. `jdbc:postgresql://YOUR_NEON_HOST/library_loans?sslmode=verify-full&sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory`. Copy the actual hostname/database from your Neon project. Store the role name and password separately in Render's environment, never Git. The Java SSL factory uses the JDK trust store and verify-full checks the certificate and hostname.

SPRING_PROFILES_ACTIVE=demo is set in the blueprint, so startup creates the schema and loads 12,000 deterministic fictional loans. The small fixed JDBC pool uses five connections. The dedicated deployment uses a direct Neon connection because startup executes schema/seed SQL. For future migration tools, keep a direct connection rather than relying on session state through a transaction pooler.

Review and approve the Render plan before creating the service. Then wait for deployment to become live, check /health and /api/v1/members/42/loans/current, and exercise borrow/conflict/return on an available demo copy. Never publish database credentials as submission evidence.

Free Render services sleep after inactivity; Neon free compute may also suspend when idle. Cold-start/internet response times are not the same as the local warm benchmark. Stay within both providers' free usage allowances. The app and database remain independent of the short-link service.

## Local Docker

Use this repository root as the build context. Set the database variables in README, set PORT if required by the platform, and use SPRING_PROFILES_ACTIVE=demo only on a dedicated demo database. The application defaults to port 8081 and listens on all interfaces.

## Verification status

Live API: https://siddhesh-library-loans-2gad.onrender.com

Verified on 22 December 2026. Render deployment `dep-dclced7q4vms738vtkf0` is live, running source commit `bc35a8c`. Neon contains all 12,000 seeded loans and both required indexes. Public tests covered ordering, pagination, borrow/conflict/return/re-lend, eight concurrent borrowers and input errors. See [full verification](docs/live-verification.md). Local and GitHub integration tests also verify the implementation separately.
