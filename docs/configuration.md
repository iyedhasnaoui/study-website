# Configuration

All environment-specific values are read from environment variables. Every variable has a default that matches local development, so **running locally needs no setup**.

On a server, put them in a `.env` file in the repository root, starting from `.env.example`. Docker compose, the backend and the frontend build all read it. Use plain `KEY=value` lines without quotes, and no empty values. Real environment variables take precedence. The backend looks for `.env` in its working directory; set `APP_ENV_FILE` to use another path.

Server setup: [Cloud deployment](file-security/cloud-deployment-fix.md).

## Backend (Spring Boot)

| Variable | Purpose | Local default | Test deployment |
| --- | --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | Spring profile. `dev` registers `DevRoleOverrideFilter`, which the Dev Role Switcher needs | *(unset)* | `dev` |
| `PORT` | HTTP port | `8080` | platform-provided |
| `SPRING_DATASOURCE_URL` | JDBC URL | `jdbc:postgresql://localhost:5432/studydb` | your Postgres URL |
| `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | DB credentials | `postgres` / `password` | your credentials |
| `SPRING_DOCKER_COMPOSE_ENABLED` | Auto-start `docker-compose.yml` on boot (it also overrides the datasource URL) | `true` | `false` |
| `CORS_ALLOWED_ORIGINS` | Comma-separated browser origins allowed to call the API, no trailing slash | `http://localhost:5173,http://127.0.0.1:5173` | the frontend origin, e.g. `https://app.example.com` |
| `KEYCLOAK_ISSUER_URI` | Issuer of the JWTs the API accepts | `http://localhost:8081/realms/iac` | `https://<keycloak-host>/realms/iac` |
| `KEYCLOAK_BASE_URL` | Keycloak URL for the backend's admin client | `http://localhost:8081` | `https://<keycloak-host>` |
| `KEYCLOAK_REALM` | Realm for the admin client | `iac` | `iac` |
| `KEYCLOAK_ADMIN_CLIENT_ID` | Admin client id | `iac-backend` | `iac-backend` |
| `IAC_BACKEND_SECRET` | Admin client secret (also used by the Keycloak realm import) | `backend-dev-secret` | a real secret |
| `APP_UPLOAD_FORUM_DIRECTORY` / `APP_UPLOAD_MATERIAL_DIRECTORY` | Upload folders | `uploads/forum` / `uploads/materials` | a persistent path |
| `APP_UPLOAD_THUMBNAIL_DIRECTORY` | Thumbnail folder | `uploads/thumbnails` | a persistent path |

### File security

| Variable | Purpose | Local default | Test deployment |
| --- | --- | --- | --- |
| `APP_FILES_HOST` | Host name that serves files; must differ from the API host | `127.0.0.1` | e.g. `files.example.com` |
| `APP_FILES_BASE_URL` | Origin used in signed links | `http://127.0.0.1:8080` | e.g. `https://files.example.com` |
| `APP_FILES_SIGNING_KEY` | Signs file links; 32+ random bytes | *(random on each start)* | **required**, and kept stable |
| `APP_FILES_TTL` | Signed link lifetime | `10m` | `10m` |
| `APP_FILES_BACKFILL_ON_STARTUP` | Scan older, unscanned uploads at startup | `true` | `true` |
| `APP_CLAMAV_HOST` / `APP_CLAMAV_PORT` | ClamAV (`clamd`) address | `localhost` / `3310` | your scanner |
| `APP_CLAMAV_TIMEOUT` | Scanner read timeout | `60s` | `60s` |
| `SERVER_FORWARD_HEADERS_STRATEGY` | How `X-Forwarded-*` headers from a reverse proxy are applied | `native` | `native` |

The files host must reach the same backend, and the reverse proxy must forward the `Host` header unchanged. ClamAV needs about 1 to 2 GB of RAM.

## Frontend (Vite, build-time)

Vite inlines these when building, so rebuild after changing them. They are read from the env files in the repository root: see `.env.example`; `.env.development` holds the local values.

| Variable | Purpose | Local default | Test deployment |
| --- | --- | --- | --- |
| `VITE_API_BASE_URL` | Backend base URL, no trailing slash | `http://localhost:8080` | `https://<api-host>` |
| `VITE_KEYCLOAK_URL` | Keycloak server | `http://localhost:8081` | `https://<keycloak-host>` |
| `VITE_KEYCLOAK_REALM` | Keycloak realm | `iac` | `iac` |
| `VITE_KEYCLOAK_CLIENT_ID` | Keycloak public client | `iac-frontend` | `iac-frontend` |

## Keycloak container (docker-compose)

| Variable | Purpose | Local default |
| --- | --- | --- |
| `FRONTEND_URL` | Frontend origin added to the `iac-frontend` client's redirect URIs/web origins on first realm import (the localhost entries are always kept) | `http://localhost:5173` |

For an already-imported realm, add the deployed frontend origin to the `iac-frontend` client in the Keycloak admin console instead.

## Dev Role Switcher in a deployed test build

The switcher sends an `X-Dev-Role` header that the backend honours only under the `dev` profile, so the backend needs just `SPRING_PROFILES_ACTIVE=dev`. The frontend shows and uses the switcher only when `import.meta.env.DEV` is true, which a normal `vite build` makes false. To keep it in a test build without code changes, build with:

```
NODE_ENV=development npx vite build --mode development
```

Do not use the `dev` profile or this build mode for a public deployment: any signed-in user could then grant themselves ADMIN.
