# Deployment security

How to configure and run the application safely, and which protections the code provides. It
covers the Keycloak-based architecture; nothing here applies to the removed session-token login.

## Architecture in brief

- **Keycloak** owns identity: registration, email verification, passwords, brute-force protection,
  sessions and realm roles (`VIEWER`, `CONTRIBUTOR`, `ADMIN`). Configure those in the realm, not in
  the application.
- The **backend** is a stateless OAuth2 resource server. It validates Keycloak JWTs, maps realm roles
  to Spring authorities and links each caller to a local `users` row (`LocalUserProvisioningFilter`).
  Authorization is enforced by `SecurityConfig` and `@PreAuthorize` on each write. The local
  `user_roles` table is **not** the source of admin rights; do not rely on it (or on `AdminGuard`).
- The **frontend** gets tokens from Keycloak and sends them as `Authorization: Bearer …`.
  Tokens never go into URLs, including file downloads.

## 1. Secrets and configuration

Every setting has a local-development default, so nothing is required to run locally. Copy
[`.env.example`](../.env.example) to `.env` (git-ignored): docker compose and the backend both read it
(the backend from its working directory, or from `APP_ENV_FILE`). Real environment variables override
it. Use plain `KEY=value` lines without quotes, and leave unused variables unset — for Spring, an empty
value overrides the default with an empty string.

Before any shared or production deployment, replace every default secret:

| Variable | Used by | Notes |
| --- | --- | --- |
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | backend | Defaults are `localhost`, `postgres`, `password`. |
| `POSTGRES_PASSWORD` | compose | Applied only when the volume is first created. Changing it later does not rotate the password. |
| `KEYCLOAK_DB_PASSWORD` | compose | Keycloak's own database. |
| `KEYCLOAK_ADMIN_USER` / `KEYCLOAK_ADMIN_PASSWORD` | compose | Keycloak console login. |
| `IAC_ADMIN_USERNAME` / `_EMAIL` / `_PASSWORD` | compose | Application admin seeded on the first realm import. Change the password after first login. |
| `IAC_BACKEND_SECRET` | compose + backend | Must match the `iac-backend` client secret in Keycloak. |
| `KEYCLOAK_ISSUER_URI`, `KEYCLOAK_BASE_URL`, `KEYCLOAK_REALM` | backend | Must be the issuer exactly as it appears in tokens (public HTTPS URL behind a proxy). |
| `CORS_ALLOWED_ORIGINS` | backend | Exact frontend origins, comma-separated, no trailing slash. |
| `SPRING_DOCKER_COMPOSE_ENABLED` | backend | Set `false` whenever infrastructure is managed outside this compose file. Otherwise Spring's compose support starts containers and overrides the datasource. |

Keep real values in a secret manager. Never commit `.env`.

## 2. Network exposure

- Compose publishes Postgres (`5432`) and Keycloak (`8081`) on `127.0.0.1` only. The Keycloak
  database is not published at all. Remote tools need an approved private connection (SSH tunnel,
  VPN). Do not re-open these ports on all interfaces.
- Recreate containers after pulling this change (`docker compose up -d`) for the new port bindings
  to take effect.
- In production, terminate HTTPS at a trusted ingress that routes to the frontend, the API and
  Keycloak. Set `KC_PROXY_HEADERS` to match the proxy, and run Keycloak in production mode
  (`start`, not `start-dev`).
- The Vite dev server and `start-dev` Keycloak are development tools; keep them off untrusted networks.

## 3. Logging

The default profile logs at `INFO` and does not print SQL. The `dev` profile
(`application-dev.properties`) turns on Spring Security, `DispatcherServlet` and Tomcat `http11` debug
logging. **Tomcat's http11 debug output contains raw request headers, i.e. bearer tokens**, so never
enable the `dev` profile, or those loggers, outside local development, and treat dev logs as sensitive.

## 4. Uploads

| Control | Default | Where |
| --- | --- | --- |
| File size | 50 MB per file, 200 MB per multipart request | `spring.servlet.multipart.*` |
| Forum attachments | 5 per contribution | `ForumAttachmentService` |
| PDF pages | 1 to 500 | `MediaFileInspector` |
| Concurrent multipart requests | 4 per instance (`UPLOAD_MAX_CONCURRENT_REQUESTS`, 1–32) | `MultipartAdmissionFilter` |
| Free-space headroom | 256 MiB must remain after each write, otherwise HTTP 507 | `FileRollback.requireHeadroom` |

- **Content checks.** `MediaFileInspector` verifies what a file really is instead of trusting its
  name or declared MIME type:
  - PDFs are fully parsed with PDFBox. Malformed or password-protected PDFs are rejected.
  - WAV chunks are walked and their format validated.
  - MP3 and AAC need two consecutive valid frames.
  - WebM, Ogg and MP4/MOV containers are checked, along with their audio or video tracks.
  
  The stored MIME type comes from the verified content. These are structural checks.
- **Virus scanning.** Every upload is streamed to ClamAV (`clamd`) before it is saved. Infected files
  are refused (HTTP 422); if the scanner cannot be reached the upload is refused (HTTP 503), so
  uploads fail closed. Only files with a clean scan can be fetched, and a startup backfill scans older
  uploads. Run clamd with signature updates and raise its `StreamMaxLength`/`MaxFileSize` above the
  50 MB upload limit (the compose service does). See [file-security/README.md](file-security/README.md).
- **Temporary storage.** Multipart bodies spool to the servlet temp directory. PDF inspection also
  stages a copy in `java.io.tmpdir`. With the defaults, 4 concurrent requests × 200 MB means up to
  about 800 MB of temp files, plus PDF staging. Put the temp directory on a bounded volume. Raising
  the concurrency limit raises this exposure.
- **Consistency.** A file written during a request is deleted again if the database transaction does
  not commit. Abrupt process termination can still leave orphans, so reconcile the upload
  directories periodically.
- **Storage.** `APP_UPLOAD_FORUM_DIRECTORY` and `APP_UPLOAD_MATERIAL_DIRECTORY` must be persistent,
  writable only by the backend, and shared consistently between replicas. Back them up together
  with the database.
- **Serving.** Files are served only from a separate host (`APP_FILES_HOST`, a second hostname that
  reaches the same backend) through signed links valid for 10 minutes. Signed-in users obtain them
  from `.../file-access` routes that apply the visibility rules (published content, or the author/an
  admin for unapproved materials) and require a clean scan. Responses carry the verified content type,
  `nosniff`, `Content-Security-Policy: default-src 'none'; object-src 'none'; sandbox` and `no-store`;
  the file host answers nothing but `/files/...`. Set `APP_FILES_SIGNING_KEY` (32+ random bytes) in
  production. Copies already downloaded or links already issued cannot be revoked before they expire.
  Details, configuration and the recommended page CSP: [file-security/README.md](file-security/README.md).
- **Admin review.** Administrators download pending files through `/api/admin/previews/forum-files/{id}`
  and `/api/admin/previews/material-files/{id}`. These routes require the `ADMIN` role and always
  respond as `application/octet-stream` attachments with `Content-Security-Policy: sandbox` and
  `no-store`. Uploaded content never renders inline in the application's origin.
- Configure matching body-size limits, timeouts and upload concurrency at the ingress; the
  application limits are a second line of defense.

## 5. Write rate limits

Per-user hourly budgets (`WriteRateLimiter`), answered with HTTP 429 and `Retry-After`:

| Action | Default | Variable |
| --- | --- | --- |
| Forum posts | 100 / hour | `RATE_LIMIT_POSTS_PER_HOUR` |
| Replies | 120 / hour | `RATE_LIMIT_REPLIES_PER_HOUR` |
| New tag proposals | 120 / hour | `RATE_LIMIT_TAG_PROPOSALS_PER_HOUR` |

Also enforced: at most 64 tags and 20 new tag proposals per contribution, and tag names of at most
120 characters.

Counters are kept **in memory, per instance**, and reset on restart. They stop runaway clients, not a
distributed attack. Login and registration throttling is Keycloak's job: enable brute-force detection
in the realm. Use ingress rate limiting for request floods.

## 6. Moderation and privacy guarantees

- Nothing a contributor submits is public until an administrator approves it. Edits to published
  roadmaps send them back to `PENDING`.
- **Approval is version-checked.** Forum posts and roadmaps carry an optimistic-lock version, and an
  approval must name the version the administrator reviewed, otherwise it returns 409. Roadmap
  node and graph edits bump the version too, so an edit made after review cannot be approved
  unseen.
- **Tag privacy.** For anyone except administrators, `GET /api/tags` returns approved tags plus only
  the caller's own pending proposals. It never returns rejected tags or moderation reasons. Content
  responses never include tag moderation reasons.

## 7. Database

- `ddl-auto=update` and `spring.sql.init.mode=always` are development settings. Hibernate adds
  new columns automatically. This release adds `roadmaps.version` (`bigint default 0`), which is
  safe for existing rows.
- **Planned, not yet done: least-privilege database role.** The application currently connects as the
  database owner because `ddl-auto=update` needs DDL rights. Before production:
  1. Introduce reviewed migrations (Flyway or Liquibase) and switch to `ddl-auto=validate` and
     `spring.sql.init.mode=never`.
  2. Run migrations as a schema-owner role.
  3. Run the application as a separate `LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE` role that has
     only `CONNECT`, schema `USAGE`, table DML and sequence privileges.
  4. With compose support enabled, Spring derives the connection from the container's
     `POSTGRES_USER`, i.e. the superuser. Disable compose support (or label the service
     `org.springframework.boot.ignore`) so the configured runtime role is used.

## 8. Release checklist

- [ ] All default secrets in section 1 replaced. `.env` and secret stores are not in git.
- [ ] `SPRING_DOCKER_COMPOSE_ENABLED=false` and the datasource points at the managed database.
- [ ] HTTPS ingress in place. Postgres, the Keycloak admin console and dev servers are not publicly
      reachable.
- [ ] Keycloak in production mode with brute-force detection and the intended password policy.
- [ ] `dev` profile **not** active. Logs contain no bearer tokens.
- [ ] Upload directories (including `uploads/thumbnails`) persistent and backed up. Temp storage
      bounded. Ingress body/concurrency limits set.
- [ ] File host: DNS and TLS for `APP_FILES_HOST`, `APP_FILES_BASE_URL` and `APP_FILES_SIGNING_KEY`
      set, the proxy forwards `Host` unchanged, and the API is not reachable on that host.
- [ ] ClamAV running with updates enabled; `APP_CLAMAV_HOST`/`APP_CLAMAV_PORT` set. An upload of the
      EICAR test file is rejected.
- [ ] Application page CSP set (no `unsafe-eval`; `worker-src 'self' blob:`; file and API origins in
      `img-src`, `media-src` and `connect-src`).
- [ ] Smoke test:
  - [ ] Sign in through Keycloak, then create a post with attachments.
  - [ ] An admin reviews and downloads the pending files, then approves the post.
  - [ ] Public routes hide unpublished content.
  - [ ] A forged file is rejected with a clear message.
  - [ ] The 429 and 507 messages are understandable in the browser.
- [ ] Dependency scans re-run for the release: `npm audit` in `frontend/`, plus OSV or an
      equivalent for Gradle runtime dependencies.

## Known limitations

- Rate limits and upload concurrency are per instance and in memory.
- Malware scanning does not catch zero-day parser exploits in PDFBox or pdf.js; there is no
  transcoding or sandboxed rendering. Thumbnail rendering has a timeout, but a hostile PDF may keep a
  render thread busy afterwards.
- Signed file links can be shared until they expire (10 minutes), and uploads are unavailable while
  the scanner is down.
- No per-user or global storage quota yet. Disk is protected only by the headroom check.
- The least-privilege database role and versioned migrations are still to do (section 7).
