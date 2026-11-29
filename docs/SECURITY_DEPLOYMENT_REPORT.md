# Security changes and deployment report

Covers the original SEC-01-SEC-12 fixes, email verification, and the independent IND-01-IND-07 remediation. This report replaces the separate security review, operations, independent-review, remediation, and email-verification Markdown reports. Module READMEs, migration SQL, tests, and raw audit evidence remain separate supporting artifacts.

## Deployment status

**Implemented and locally tested; production rollout checks are still required.** No live PostgreSQL database, existing role passwords, deployed services, or production user files were changed during remediation. Do not assume that updating the source has migrated an existing installation.

The 2026-11-28 update adds a **verification-mail outbox table and a required encryption key**. Deploying the complete change set from the original application also requires the pending-registration schema, appropriate database permissions, and functioning SMTP. Deploy the matching frontend and backend together.

## Deployment checklist - perform in order

### 1. Back up and assess the current installation

- [ ] Back up PostgreSQL and both persistent upload directories; verify a restore procedure.
- [ ] Record the current application version, configuration, schema ownership, database roles, and upload locations without copying credentials into this report.
- [ ] Determine whether the database volume is fresh or existing. Existing volumes do not rerun PostgreSQL initialization scripts.
- [ ] Inventory existing media usage and orphaned files. Database-backed storage quotas do not account for previously orphaned files; do not delete them without reviewing ownership and references.
- [ ] Identify roadmaps exceeding 1,000 steps, 32 levels, or two million content characters. These trees may fail to load under the new safety checks and need review before rollout.
- [ ] Review the behavior changes below with the administrator responsible for moderation, especially protected review-file downloads and roadmap reapproval.

### 2. Configure secrets, database connectivity, and networking

The Compose database requires independent, strong `POSTGRES_ADMIN_PASSWORD` and `APP_DB_PASSWORD` values. Use a secret manager or an ignored local environment file; never commit real values. The backend defaults to the non-superuser `studyapp` role. Export `APP_DB_PASSWORD` into the **backend process environment**: Spring does not automatically read Compose's `.env` file.

| Setting | Deployment action |
| --- | --- |
| `POSTGRES_ADMIN_PASSWORD` | Set the Compose administrator secret; rotate the actual PostgreSQL role password separately on existing volumes. |
| `APP_DB_PASSWORD` | Set the application role's actual password and the matching backend/Compose secret. |
| `VERIFICATION_OUTBOX_KEY` | Required persistent Base64-encoded random 32-byte secret, shared across all backend replicas and retained across restarts. Generate through a secret manager; keep it separate from database backups and never use the test key. Missing/invalid keys prevent startup. |
| `APP_DB_USER` | Defaults to `studyapp`; provision that role or set the intended runtime role. |
| `SPRING_DATASOURCE_URL` | Set the actual deployed database address when it is not localhost. |
| `SPRING_JPA_HIBERNATE_DDL_AUTO` | Use `validate` with reviewed production migrations. |
| `SPRING_SQL_INIT_MODE` | Use `never` in production. |
| `SPRING_DOCKER_COMPOSE_ENABLED` | Use `false` when infrastructure is managed outside the application. |
| `APP_PUBLIC_BASE_URL` | Set the public HTTPS **frontend** URL used in verification emails. No credentials, query, or fragment are allowed; HTTP is accepted only on loopback. |
| `CORS_ALLOWED_ORIGINS` | Set the exact trusted frontend origins; defaults allow only localhost development origins. |

- [ ] Restrict PostgreSQL to a private network. Repository Compose publishes only `127.0.0.1:5432`; remote clients that previously used the exposed host port will need an approved private connection method.
- [ ] Terminate HTTPS at the trusted ingress and verify frontend/API routing.
- [ ] Configure trusted ingress rate and connection limits. Application counters are in memory, reset on restart, and are not shared between replicas.
- [ ] Check source-IP handling behind proxies. The application ignores caller-supplied forwarding headers; a proxy or shared NAT can make many users share one source budget. Do not enable arbitrary forwarded-header trust to work around this.
- [ ] Keep the Vite development server and Mailpit off untrusted networks. The patched Vite configuration retains its all-interface development binding; it is not the production server.

### 3. Provision or migrate database roles and schema

**Fresh volume:** [the initialization script](../docker/postgres/init-app.sh) creates the non-superuser `studyapp` login and grants access/schema privileges for the existing development workflow. Verify its execution and privileges. Production runtime/migration ownership should follow the deployment's reviewed privilege model.

**Existing volume:** changing Compose environment variables does not rotate passwords, create the new runtime role, or transfer object ownership. A trusted operator must:

1. Create the intended runtime role, if absent, with `LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE`.
2. Set application and administrator passwords through a trusted interactive session or secret-management procedure, avoiding shell history and process arguments.
3. Grant database connection and schema usage, plus runtime table DML and sequence privileges. Use a separate schema owner for production migrations. If retaining development auto-update, carefully transfer only reviewed application objects and grant the required schema privileges; do not broadly reassign administrator-owned objects.
4. Apply [email-verification-schema.sql](authentication/email-verification-schema.sql) as the schema owner before starting with schema validation. It creates `pending_registrations` and its expiry index in `public`; adapt the schema name if needed. The runtime role needs SELECT/INSERT/UPDATE/DELETE and usage on the identity sequence.
5. Apply [verification-outbox-schema.sql](authentication/verification-outbox-schema.sql) as schema owner. Grant the runtime role SELECT/INSERT/UPDATE/DELETE on `verification_mail_outbox`. This is required even when email verification was already deployed. Previously queued in-memory mail cannot be recovered; users whose old mail never arrived must re-register. Existing delivered links remain valid.
6. Review the rest of the deployed schema against the entities. The supplied email SQL is not a general baseline migration. In particular, verify session expiry/user indexes `auth_session_expiry_idx` and `auth_session_user_idx`; schema validation alone does not ensure every intended index exists.
7. Test connectivity and the schema with the actual runtime role. Confirm it has no superuser, database-creation, or role-creation privileges.

Existing user accounts and passwords are retained. They are not retroactively email-verified. Existing sessions are not deliberately bulk-revoked by this rollout, but the ten-session cap can remove older sessions on subsequent logins.

### 4. Configure and verify email delivery

| Environment variable | Required configuration |
| --- | --- |
| `SMTP_HOST`, `SMTP_PORT` | The actual SMTP relay. Local defaults are not production delivery settings. |
| `SMTP_USERNAME`, `SMTP_PASSWORD` | Relay credentials when required. |
| `SMTP_AUTH` | Set `true` when relay authentication is required. |
| `SMTP_STARTTLS` | Keep `true` for a compatible production relay; STARTTLS is required when enabled. Use `false` only for a trusted local development inbox. |
| `EMAIL_FROM` | A sender authorized by the relay; replace the placeholder. |
| `APP_PUBLIC_BASE_URL` | The externally reachable HTTPS frontend URL, not the backend or a developer's localhost. |

SMTP connection/read/write timeouts are five seconds and certificate hostname checking is enabled. The supplied configuration is for STARTTLS; verify that the chosen relay supports that configuration.

- [ ] Send a registration email to a mailbox you control and verify receipt, sender, and destination URL.
- [ ] Confirm that clicking the link alone does not activate the account; the user must submit the registration password.
- [ ] Confirm the user can sign in after activation and cannot sign in while registration is pending.
- [ ] Monitor delivery/queue warnings. A successful registration response **does not prove delivery**.

Registration writes pending enrollment and an encrypted outbox record in the same transaction. Sending starts only after commit. The bounded in-memory executor is now an accelerator, not the source of delivery durability: queue saturation, SMTP failure, or restart leaves database work available for retry. The scheduler checks up to 20 due rows every 30 seconds (`app.auth.mail-retry-ms`), and failures back off from 30 seconds to one hour until the original proof expires. Expired rows are cleaned periodically. Each delivery row is locked while SMTP is attempted, preventing simultaneous workers from deliberately sending the same row; SMTP timeouts bound that database lock.

Delivery is **at least once**, not exactly once. If SMTP accepts a message and the process crashes before the database deletion commits, a duplicate may be delivered. There is no guarantee that a relay places accepted mail in the inbox. Users can still retry by registering again after recovery; independent unexpired links remain valid for 24 hours and are single use. Duplicate signup never replaces an existing account's password, roles, username, or ban status.

Tokens in the outbox are encrypted with AES-256-GCM; the pending-registration table continues to store only token hashes. Persist and protect `VERIFICATION_OUTBOX_KEY` outside source control and the database. All replicas must share the same key. Do not change it casually: queued ciphertext cannot be decrypted with another key. After an intentional key rotation, drain old work first or explicitly handle the unsent backlog and ask affected users to re-register. Back up the secret separately and test recovery with the correct key. Outbox rows are removed after successful sending or expiry; mail contents, recipients, tokens, and key values are not logged. Monitor retry warnings and the due/overdue database backlog, not just signup HTTP responses.

The frontend removes the token from visible URL/history and keeps it in memory. Refreshing that page requires reopening the full email link. Expired pending/consumed registrations and expired sessions are cleaned periodically; `app.auth.cleanup-ms` defaults to one hour.

### 5. Prepare upload storage and capacity

- [ ] Configure persistent, writable storage for `app.upload.forum-directory` and `app.upload.material-directory`, with consistent paths/accounting across replicas.
- [ ] Give the runtime process only the storage permissions it needs and retain sufficient disk headroom.
- [ ] Isolate and bound multipart temporary storage using the servlet/container configuration and an OS/container volume quota. Account for temporary parsing, PDF inspection/staging, other processes, and persistent files.
- [ ] Review `UPLOAD_MAX_CONCURRENT_REQUESTS` (default 4, allowed 1-32). Four multipart requests at the existing 200 MB request cap represent approximately 800 MB of request-body capacity, before overhead. Raising this limit increases temporary-storage exposure.
- [ ] Configure ingress upload/body/concurrency limits and timeouts consistent with the application caps.
- [ ] Schedule reviewed storage reconciliation for orphaned files and monitor cleanup failures. Abrupt termination can still leave files behind.
- [ ] Decide and provision production malware scanning or isolated transcoding if required by the deployment's media policy. Current validation is not malware scanning, complete media decoding, or content disarm.

### 6. Build and deploy the matching release

- [ ] Install frontend packages from the updated lockfile, build the frontend, and build the backend using the deployed Java toolchain.
- [ ] Deploy the frontend and backend together. Signup now returns `202 {"message":"..."}` rather than a created-user response, and the client must not attempt immediate login.
- [ ] Check external API clients: public collections and replies now require successive `page`/`size` requests until an empty array. Response bodies remain arrays.
- [ ] Use the existing trusted operator process for the first administrator. Public registration assigns only USER. The dev-only promotion endpoint requires an existing admin and must not be enabled as a production bootstrap mechanism.

If an initial administrator is needed, verify the intended activated user's ID and execute this in a trusted database session, replacing `123`:

~~~sql
INSERT INTO user_roles (user_id, role)
SELECT id, 'ADMIN' FROM users WHERE id = 123
ON CONFLICT (user_id, role) DO NOTHING;
~~~

### 7. Run release smoke tests before opening traffic

- [ ] Existing-account login, logout, and normal authorized operations work with the real PostgreSQL database.
- [ ] New signup, real mail delivery, password-confirmed verification, and subsequent sign-in work end to end.
- [ ] Ordinary users cannot access admin actions; the intended administrator can moderate, manage tags, and perform existing admin operations.
- [ ] Published posts, attachments, comments, roadmaps, nodes, materials, and complete multi-page conversations load correctly.
- [ ] Unpublished forum attachments/replies and roadmap nodes return 404 through public routes even when signed in.
- [ ] Editing a published roadmap step returns the parent to PENDING and hides it until reapproved.
- [ ] In the admin queue, use **Review full content** for pending posts, roadmaps, and learning materials. Confirm full step text/parent relationships and authenticated review-file downloads work. Ordinary users, revoked administrators, and anonymous callers must be denied on every `/api/admin/previews/**` route. Public routes must continue to hide unpublished content. Review files download as untrusted attachments rather than executing inline in the application origin.
- [ ] Upload valid PDF/audio/video fixtures, reject malformed/oversized files, and verify quota/busy errors are understandable in the actual browser.
- [ ] Verify genuine remote-client behavior through the deployed proxy: expected limits, cross-origin access, HTTPS, and source-address sharing.
- [ ] Confirm PostgreSQL, development tooling, and local inbox ports are not publicly reachable.

### 8. Monitor and prepare rollback

Monitor verification outbox age/backlog and retry/decryption failures, 429 responses, upload quota/free-space failures, storage cleanup errors, pending moderation volume, database permissions, and temporary/persistent disk use. A spike in shared-source 429s may indicate proxy/NAT configuration or an attack.

Keep a matching frontend/backend rollback artifact and the pre-deployment backup. Review schema compatibility before rolling back; do not automatically drop `pending_registrations` or `verification_mail_outbox`, wipe database volumes, or remove user media. A restart resets in-memory rate limits, but committed outbox work survives and is retried with the persistent encryption key. Do not roll back to publicly exposed administrator-promotion/database defaults; preserve deployment access restrictions during recovery.

## User and administrator behavior changes

| Area | Current behavior and impact |
| --- | --- |
| Enrollment | New users verify email with their original signup password, then sign in manually. No automatic login after signup or verification. Existing users are unchanged. |
| Roadmap moderation | Node creation/update/deletion returns the roadmap to PENDING and clears its old moderation note. Administrators must review again; public access is blocked meanwhile. |
| Hidden content | Unpublished parent posts/roadmaps block child reads. Replies cannot be created/changed through hidden parents. Signing in as owner/admin does not override the public routes. Published comments remain immediate. |
| Admin previews | The approval queue can load full pending text and roadmap steps, then download pending files through dedicated authenticated admin-only routes. Content is no-store; uploaded files are served as octet-stream attachments with a restrictive sandbox policy. Public visibility is unchanged. |
| Tags | Public lists expose approved tags only, without internal decision reasons. New subtopics require approved parents; private proposals belonging to another user cannot be returned through reuse paths. Admin details remain on guarded workflow endpoints. |
| Sessions/passwords | Maximum ten active sessions; another login removes the oldest. Password validation enforces BCrypt's 72 UTF-8-byte limit, which may be fewer than 72 non-ASCII characters. |
| Heavy usage | Rate, batch, storage, file, concurrency, and tree limits below can reject legitimate unusually heavy usage. Shared NAT/proxy source limits can affect multiple people. |
| Collections | The supplied frontend fetches all pages automatically; large lists take more requests. Replies use ascending ID order. External API clients need pagination. |
| Attachments | Invalid containers may now fail validation. Forum attachment responses use no-store, potentially increasing repeated downloads/bandwidth. Already downloaded copies cannot be revoked. |
| Dependencies | Patched versions are recorded below. No intended UI change; browser and deployed-runtime smoke tests still matter. |

## Current default limits

| Control | Default |
| --- | --- |
| Registration | 20 requests/source/hour and 5/normalized email/hour |
| Login | 60/source/minute; 10/account-plus-source/15 minutes |
| Email verification | 60/source/minute; 10/known proof/15 minutes |
| New posts/replies/tag proposals | 100 posts, 120 replies, 120 newly created tag proposals per user/hour; attempt counters can also consume budget |
| Sessions | 10 active/account; token lifetime defaults to 24 hours |
| Tag batches | 20 proposals; 64 combined entries including legacy names and named home/partner institutions; 120 characters per legacy tag name |
| Files | 50 MB/file; five forum attachments/contribution; 200 MB/multipart request |
| Storage | 1 GiB/account, 10 GiB globally; configurable with `app.upload.user-quota-bytes` and `app.upload.global-quota-bytes` |
| Upload activity | 30 nonempty reservations/account/hour; four simultaneous multipart requests/instance; minimum 256 MiB disk headroom after a file write |
| Roadmap structure | 1,000 nodes, 32 levels, two million content characters; cycles and cross-roadmap parents rejected |
| Public pagination | page 0-100000, size 1-50; roadmap list pages capped at five full trees; unified feed may return up to size entries per requested area, at most four areas |

In-memory counters are bounded and single-instance; they do not provide distributed protection. A failed or repeated request can consume a rate budget. Multipart saturation returns 429 with a five-second retry hint; automatic upload retry is not implemented.

## Remediation coverage

| Findings | Implemented change |
| --- | --- |
| SEC-01 | Dev administrator promotion requires authenticated, current administrator privileges; dev profile only. |
| SEC-02-SEC-04 | Parent publication checks on attachments, replies, and roadmap nodes; inaccessible content returns 404. |
| SEC-05 | Roadmap node writes, parent locking, and return to moderation are transactional. |
| SEC-06 | External database secrets, loopback Compose binding, fresh-volume least-privilege role; existing-volume migration remains an operator action. |
| SEC-07 | Authentication limits, session cap/locking, expiry cleanup/indexes, and password-byte validation. |
| SEC-08-SEC-09 | Shared file-content inspection, strict PDF parsing, bounded storage/rates, free-space checks, stream/partial-file/rollback cleanup. Full malware/media processing remains outside the implementation. |
| SEC-10 | Database pagination/filtering and bounded roadmap structures; frontend follows pages. |
| SEC-11-SEC-12 | Private moderation details removed from public tag responses; generic pending signup plus single-use email/password proof. |
| IND-01 | Authentication limits attach to routed handlers so accepted encoded URLs share the source budget. |
| IND-02 | Spring Boot 4.1.3; managed Tomcat 11.0.27 and Jackson core/databind 3.1.8; Vite 8.2.6; follow-redirects 1.16.3; source-map-js 1.2.4. |
| IND-03 | Login budgets separated by account and transport source, avoiding another source's account-wide lockout. |
| IND-04 | Parent approval and duplicate/legacy tag visibility enforced. |
| IND-05-IND-06 | Bounded reply queries and tag batches, plus per-user text/proposal write limits. |
| IND-07 and multipart risk | Streaming structural WAV checks and admission before multipart temporary-file parsing. |

## Verification evidence and remaining checks

The latest recorded local run passed **155 backend tests, zero failures/errors/skips**, using JDK 25 with Java 17 bytecode targeting and isolated H2 databases. Coverage includes the independent regressions, a real embedded-Tomcat encoded-path/context-path test, multipart admission/release tests, five protected-admin-preview cases, and five durable-outbox cases (retry, encrypted storage, rollback, worker recreation, concurrent workers, expiry, and wrong-key handling). Frontend build/lint passed with existing bundle-size and React warnings. The saved 2026-11-27 online npm audit reported zero known vulnerabilities; OSV reported zero matches across 94 resolved Java runtime packages. Those dependency scans were not rerun for the 2026-11-28 code-only changes. These are bounded, dated checks, not a guarantee of security.

**Still required during rollout:** live PostgreSQL/permissions/migration checks including the outbox, persistent key provisioning, real SMTP delivery/retry/restart checks, native deployed-Java execution, browser workflows including admin preview, trusted proxy/network configuration, and capacity checks. Destructive load testing and production malware scanning were not performed.

Supporting evidence:

- [Latest backend summary](security-audit/remediation-2026-11-28/backend-test-results.json), [npm audit](security-audit/remediation-2026-11-27/npm-audit.json), [current Java inventory](security-audit/remediation-2026-11-28/java-runtime-dependencies.json), [OSV summary](security-audit/remediation-2026-11-27/java-osv-summary.json), [OSV response](security-audit/remediation-2026-11-27/java-osv-batch.json).
- Historical independent review: [diagnostic results](security-audit/diagnostic-results.json), [reproduction source](security-audit/IndependentSecurityAuditTest.java), [baseline dependency scans](security-audit/baseline-2026-11-16/), and [full Java advisory records](security-audit/java-osv-details.json). Historical passing diagnostic assertions confirmed unsafe behavior; they do not describe the fixed application's expected behavior.
- [Current security regression tests](../src/test/java/com/studywebsite/security/), [Gradle verification helper](security-audit/audit.gradle), [OSV query helper](security-audit/query-osv.ps1), [migration SQL](authentication/email-verification-schema.sql), [environment example](../.env.example).

With an installed Java 17 toolchain, run `./gradlew.bat test`. For the review environment's Java 25 installation:

~~~powershell
.\gradlew.bat test --init-script docs/security-audit/audit.gradle -PauditJdk=25 --console=plain
~~~

For current evidence add `-PauditEvidenceDirectory=docs/security-audit/remediation-2026-11-28`.

The helper exports runtime inventory into the dated remediation evidence directory. Historical unsafe-behavior tests are excluded unless `-PauditHistorical` is explicitly requested; they are expected to fail after remediation. Run frontend installation/build/lint from `frontend` using the committed lockfile. Rerun online dependency scans when preparing an actual release; the saved results are dated evidence.

## Optional local email inbox - development only

With local database secrets configured, `docker compose --profile mail up -d mailpit` starts the loopback-only SMTP service at port 1025 and inbox at `http://127.0.0.1:8025`. In the backend process environment use SMTP_HOST=127.0.0.1, SMTP_PORT=1025, SMTP_AUTH=false, SMTP_STARTTLS=false, EMAIL_FROM=no-reply@example.test, and APP_PUBLIC_BASE_URL=http://127.0.0.1:5173. Mailpit captures messages instead of delivering to real recipients; its inbox contains live verification tokens. Do not use it for production verification mail. The Compose image uses latest; review and pin an image/digest for controlled environments.

## Additional application hardening (2026-11-28)

Protected admin previews and durable encrypted email delivery are implemented. New runtime components are `AdminPreviewController`, `VerificationOutbox`, and `VerificationMailOutboxRepository`; current regressions are in `AdminPreviewSecurityTest` and `VerificationOutboxTest`. The frontend sends the bearer token on preview loads and review-file downloads; it never puts the token in a URL. Preview text is rendered as escaped text, not injected HTML. Existing public publication checks remain in place. Broader endpoint authorization review, comprehensive browser XSS assessment, malware integration, and destructive capacity testing are not claimed complete.
