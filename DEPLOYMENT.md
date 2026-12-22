# Deployment

This standalone repository belongs to the library-loans API. It does not update the short-link application's Render blueprint.

## Docker

Use this repository root as the build context. Set the database variables in README, set PORT if required by the platform, and use SPRING_PROFILES_ACTIVE=demo only on a dedicated demo database. The application defaults to port 8081 and listens on all interfaces.

## Render

`render.yaml` describes a free Docker web service and a separate free PostgreSQL database in Frankfurt. Review the plan before creating resources. Render allows only one free PostgreSQL database per workspace; a workspace already using that allowance cannot create a second free database. Do not silently reuse the short-link database or upgrade to paid resources.

Free services sleep after inactivity, and free PostgreSQL expires after 30 days. Public internet/cold-start response times will not match the local benchmark. A live URL should only be supplied after health and current-loans checks pass. No deployment has been performed for this repository yet.
