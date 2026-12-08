# Cloud deployment: file links and sign-in (fix of 2026-12-07)

On the test instance (`https://152-67-66-214.sslip.io`, behind Caddy) thumbnails and the document viewer did
not work, although they did locally.

## Problems and root causes

| Symptom | Root cause |
| --- | --- |
| Thumbnails requested `http://127.0.0.1:8080/files/...` (connection refused) | `APP_FILES_HOST`, `APP_FILES_BASE_URL` and `APP_FILES_SIGNING_KEY` were not listed in `.env.example` and evidently not set on the server, so the development defaults applied without any error. |
| `file-access` returned 401 and the viewer said "Sign in to view this file." | `useFileAccess` called the API before Keycloak had finished starting, so the request had no token, and it was never repeated. |
| The 401 challenge advertised `http://` | The backend ignored the proxy's `X-Forwarded-Proto`. |

In the captured session, Keycloak's silent check also answered `login_required`: there was no Keycloak session on
that load. In that situation the sign-in message is correct. If it appears for a signed-in user, check that the
browser sends Keycloak's cookies (relevant when Keycloak is on a different hostname than the app).

## What changed in the repository

| File | Change |
| --- | --- |
| `frontend/src/lib/useFileAccess.ts` | waits until sign-in has been restored, runs again when it changes, and shows the sign-in message to anonymous visitors without calling the API |
| `frontend/src/features/zitouna/components/MaterialViewer.tsx` | loads the material only after sign-in has been restored (authors can reload a pending material) |
| `frontend/src/features/forum/AttachmentViewerPage.tsx` | the same for the post of a forum attachment |
| `src/main/resources/application.properties` | `server.forward-headers-strategy=native` (override: `SERVER_FORWARD_HEADERS_STRATEGY`) |
| `FileUrlSigner.java` | startup warning when `app.files.base-url` points at a loopback address |
| `.env.example` | lists the file-serving, ClamAV, thumbnail and `KC_HOSTNAME` variables |
| `application.properties` | imports the root `.env`, so the backend and docker compose share one file; `APP_UPLOAD_THUMBNAIL_DIRECTORY` is now referenced |
| `frontend/vite.config.ts` | `envDir: '..'`; `.env.development` moved to the root and the frontend template merged into `.env.example` |
| `docker-compose.yml` | passes `KC_HOSTNAME` to Keycloak only when it is set |

No change was needed for the `/files/**` security rules or CORS: `CORS_ALLOWED_ORIGINS` also covers the file
host. Signed links, scan checks, the separate file origin and the response headers are unchanged. There is no
production profile, and the application does not fail on startup when the file settings are missing.

Forwarded headers are only trusted when the request comes from a loopback or private address (Tomcat's default),
so the reverse proxy must reach the backend that way.

Tests: `useFileAccess.test.tsx` (delayed sign-in, anonymous visitor), `ViewersAuthWait.test.tsx` (both viewers),
`DeployedFileOriginTest.java` (the shipped properties with non-default file settings on a real Tomcat: link
origin, forwarded scheme and host, file-host isolation, CORS). Not tested against a real Caddy or the cloud
instance.

## Setting up the environment on a server

| Used by | Where the values go | Read when |
| --- | --- | --- |
| docker compose, the Spring Boot backend and the frontend build | one `.env` in the repository root | `docker compose up`, backend start, `npm run build` |

Vite reads the root through `envDir` in `frontend/vite.config.ts`; only `VITE_*` variables reach the browser.

The backend imports the file through `spring.config.import` in `application.properties`. It looks for `.env` in
its **working directory**. If it is started elsewhere, set `APP_ENV_FILE=/absolute/path/.env` as a real
environment variable (it cannot be set inside the file itself). A missing file is silently ignored, so check the
startup log (step 1 under Verifying).

Docker compose and Spring parse the file differently, so use plain `KEY=value` lines only: no quotes (Spring
would keep them), no `export`, no comments after a value, no `$` or backslash in values. Real environment
variables override the file. Do not write empty entries: an empty value replaces the default with an empty
string. Keep the file out of git (it is ignored) and run `chmod 600 .env`.

The examples assume the app and API are both on `https://152-67-66-214.sslip.io` and the files on
`https://files.152-67-66-214.sslip.io` (sslip.io resolves it to the same server). Replace every `<...>`;
`<keycloak-url>` is the public URL under which browsers already reach Keycloak.

### `.env`

```dotenv
# docker compose: databases and Keycloak
POSTGRES_PASSWORD=<secret>
KEYCLOAK_DB_PASSWORD=<secret>
KEYCLOAK_ADMIN_USER=<admin name>
KEYCLOAK_ADMIN_PASSWORD=<secret>
IAC_ADMIN_USERNAME=<app admin name>
IAC_ADMIN_EMAIL=<app admin email>
IAC_ADMIN_PASSWORD=<secret>
FRONTEND_URL=https://152-67-66-214.sslip.io
KC_PROXY_HEADERS=xforwarded
KC_HOSTNAME=<keycloak-url>

# used by both Keycloak and the backend
IAC_BACKEND_SECRET=<secret>

# backend
SPRING_DOCKER_COMPOSE_ENABLED=false
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/studydb
SPRING_DATASOURCE_USERNAME=postgres
SPRING_DATASOURCE_PASSWORD=<same as POSTGRES_PASSWORD>
KEYCLOAK_ISSUER_URI=<keycloak-url>/realms/iac
KEYCLOAK_BASE_URL=<keycloak-url>
CORS_ALLOWED_ORIGINS=https://152-67-66-214.sslip.io
APP_FILES_HOST=files.152-67-66-214.sslip.io
APP_FILES_BASE_URL=https://files.152-67-66-214.sslip.io
APP_FILES_SIGNING_KEY=<output of: openssl rand -base64 48>
APP_CLAMAV_HOST=localhost
APP_CLAMAV_PORT=3310
```

On an instance that already runs: database passwords, the app admin and `FRONTEND_URL` only take effect when the
volume or realm is first created, so changing them here does not change them. Setting `KC_HOSTNAME` changes the
token issuer if it differs from the current one; check the issuer (below) before and after.

`APP_FILES_HOST` is a bare host name; `APP_FILES_BASE_URL` is the full URL. Keep the signing key stable across
restarts and identical on all instances. `postgres` is the superuser of the compose database; see section 7 of
[../DEPLOYMENT_SECURITY.md](../DEPLOYMENT_SECURITY.md) for a restricted role.

`APP_UPLOAD_MATERIAL_DIRECTORY`, `APP_UPLOAD_FORUM_DIRECTORY` and `APP_UPLOAD_THUMBNAIL_DIRECTORY` default to
`uploads/...` relative to the backend's working directory. On an existing instance do not move them: material
rows store absolute paths.

If the backend runs in a container, mount the file and set `APP_ENV_FILE`, or pass it with `env_file:`, and
replace `localhost` with the service names.

### Frontend build

Add to the same `.env` (values are baked into the bundle, so rebuild after changing them):

```dotenv
VITE_API_BASE_URL=https://152-67-66-214.sslip.io
VITE_KEYCLOAK_URL=<keycloak-url>
```

Then `npm run build` in `frontend/` and deploy `frontend/dist`.
   
## Reverse proxy

```caddy
files.152-67-66-214.sslip.io {
    # Same upstream as the main site's API. Caddy keeps Host unchanged and sets
    # X-Forwarded-Proto and X-Forwarded-Host by default.
    reverse_proxy 127.0.0.1:8080
}
```

Also check: ports 80 and 443 are open and the certificate was issued; the app site does not send
`X-Frame-Options: DENY` (it would block `silent-check-sso.html`); if it sends a Content-Security-Policy,
`img-src` and `connect-src` include the files origin; the Keycloak client `iac-frontend` allows the redirect URI
`https://152-67-66-214.sslip.io/*` and that web origin.

## Verifying after deployment

1. The backend log shows neither `app.files.base-url is ...` nor `signing-key is not set`.
2. `curl -i https://files.152-67-66-214.sslip.io/api/tags` returns 404.
3. `curl -i "https://files.152-67-66-214.sslip.io/files/thumb/4?d=inline&exp=1&sig=x"` returns 403.
4. `curl -si https://152-67-66-214.sslip.io/api/learning-materials/5/file-access` shows
   `resource_metadata=https://...`.
5. `<keycloak-url>/realms/iac/.well-known/openid-configuration` shows an `https` issuer equal to
   `KEYCLOAK_ISSUER_URI`.
6. Signed in: thumbnails load from the files host; after reloading `#zitouna/materials/<id>`, `file-access` is
   requested after the silent check, carries `Authorization`, returns 200, and the PDF renders. Try a pending
   material or forum attachment as its author too.
7. In a private window the same page shows "Sign in to view this file." and sends no `file-access` request.
