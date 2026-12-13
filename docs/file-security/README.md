# File security pipeline

How uploaded files are validated, scanned, stored and served. This extends section 4 of
[../DEPLOYMENT_SECURITY.md](../DEPLOYMENT_SECURITY.md) and applies to learning materials and forum
attachments.

## Upload path

1. **Validation and rendering.** The backend checks allowed types, file signatures and the 50 MB
   limit. It checks audio and video structure directly. For PDFs, the [isolated worker](../../README.MD#pdf-upload-and-review)
   parses the source and renders up to 150 pages. The application stores a UUID directory ending in
   `.rendered.pdf` containing `document.pdf` and numbered JPEG previews. Signed links serve the rebuilt
   PDF. Administrators fetch individual JPEGs through the authenticated review routes. Older uploads
   remain single files. Rollback removes the entire generated directory.
2. **Virus scan.** After validation and storage, the upload is streamed to **clamd**
   (`ClamAvScanner`, the INSTREAM protocol over a socket, no client library).
   - Infected: HTTP 422. Scanner unreachable, timed out or no clear verdict: HTTP 503. Uploads fail
     closed.
   - A rejected upload aborts the transaction, which deletes the stored file (`FileRollback`).
   - Clean files are saved with `scanStatus = CLEAN` on `Resource` and `ForumAttachment`.
3. **Thumbnail** for PDF materials, see [../learning-materials/thumbnails.md](../learning-materials/thumbnails.md).

`scanStatus` values: `CLEAN`, `INFECTED`, `FAILED`; `null` means "not scanned yet". Only `CLEAN`
files can be fetched.

## Backfill of existing uploads

`FileBackfillRunner` runs in a background thread at startup (`app.files.backfill-on-startup`, default
true): it scans rows with no status, marks missing files `FAILED`, then generates missing thumbnails.
It is idempotent and retries (30 attempts, 30 seconds apart) while clamd starts up. Until a file has a
`CLEAN` verdict it is not viewable.

## Serving: separate origin and signed links

- **Access routes** (login required):
  - `GET /api/learning-materials/{id}/file-access`
  - `GET /api/forum/attachments/{id}/file-access`

  They apply the existing visibility rules (published content, or the author/admin for unapproved
  materials, banned authors hidden) plus a `CLEAN` scan, and answer
  `{ url, downloadUrl, expiresAt }`. `downloadUrl` is only present for approved content.
- **Signed links** (`FileUrlSigner`): HMAC-SHA256 over `kind|id|disposition|expiry`, valid for
  `app.files.ttl` (10 minutes). Kinds: `material`, `forum`, `thumb`; dispositions: `inline`,
  `attachment`.
- **File origin** (`FileOriginController`): `GET /files/{kind}/{id}?d=&exp=&sig=`.
  - Answers only when the request's host equals `app.files.host`; on the application host it is 404.
  - A bad or expired signature is 403. Records that are missing, not `CLEAN`, or (for thumbnails)
    without a thumbnail are 404.
  - `FileHostFilter` makes every path other than `/files/...` a 404 on the file host, so the API is
    not reachable from it.
  - Response headers: the stored, verified `Content-Type`, `X-Content-Type-Options: nosniff`,
    `Content-Security-Policy: default-src 'none'; object-src 'none'; sandbox`,
    `Cache-Control: no-store, private`, `Referrer-Policy: no-referrer`,
    `Cross-Origin-Resource-Policy: cross-site`, `Content-Disposition` inline or attachment, and
    range requests for pdf.js. CORS comes from the existing `app.cors.allowed-origins`.
- **Removed:** the old anonymous routes `GET /api/learning-materials/{id}/content` and
  `GET /api/forum/attachments/{id}/content`, and `contentUrl` from the material, feed and forum
  attachment responses.
- **Unchanged:** the admin preview routes (`/api/admin/previews/...`): admin only, `octet-stream`
  attachments, `sandbox` CSP, `no-store`.

## Development setup

The file host defaults to `127.0.0.1` while the API is used on `localhost`, so they are two origins
even on one machine. Consequence: opening `http://127.0.0.1:8080/api/...` returns 404 by design.
`docker-compose.yml` has a `clamav` service (loopback port 3310, stream limit raised to 60 MB because
clamd's default of 25 MB would reject larger uploads). Its first start downloads the signature
database, which takes a few minutes; uploads are refused until it is ready.

## Configuration

| Property | Environment variable | Default | Notes |
| --- | --- | --- | --- |
| `app.files.host` | `APP_FILES_HOST` | `127.0.0.1` | host name that serves files; must differ from the API host |
| `app.files.base-url` | `APP_FILES_BASE_URL` | `http://127.0.0.1:8080` | origin used in signed links |
| `app.files.signing-key` | `APP_FILES_SIGNING_KEY` | empty | 32+ random bytes; **required in production**. Empty means a random key per start, so links break on restart and across instances |
| `app.files.ttl` | `APP_FILES_TTL` | `10m` | signed link lifetime |
| `app.files.backfill-on-startup` | `APP_FILES_BACKFILL_ON_STARTUP` | `true` | disabled in the test profile |
| `app.clamav.host` / `.port` / `.timeout` | `APP_CLAMAV_HOST` / `_PORT` / `_TIMEOUT` | `localhost` / `3310` / `60s` | clamd endpoint and read timeout |
| `app.upload.thumbnail-directory` | `APP_UPLOAD_THUMBNAIL_DIRECTORY` | `uploads/thumbnails` | persistent, backed up with the other upload folders |

## Behind a reverse proxy

- `server.forward-headers-strategy` is `native` (override with `SERVER_FORWARD_HEADERS_STRATEGY`): scheme and
  host come from `X-Forwarded-Proto`/`-Host`, trusted only from loopback or private addresses. The file-host
  check therefore sees the public host name.
- A loopback `app.files.base-url` logs a startup warning; on a server it means `APP_FILES_BASE_URL` is unset.
- The browser requests a signed link only after sign-in has been restored (`useFileAccess`); anonymous
  visitors get the sign-in message without a request.

Server setup, including the environment files, is described in
[cloud-deployment-fix.md](cloud-deployment-fix.md).

## Outside the code

- DNS and TLS for the files host (for example `files.<domain>`), routed to the same backend.
- The reverse proxy must forward the `Host` header unchanged and allow request bodies up to 200 MB.
- clamd with signature updates (`freshclam`) enabled; about 1 to 2 GB of RAM.
- Content-Security-Policy for the application page, for example:
  `default-src 'self'; script-src 'self'; object-src 'none'; worker-src 'self' blob:; img-src 'self' data: <files-origin>; media-src <files-origin>; frame-src https://www.youtube-nocookie.com; connect-src 'self' <api-origin> <files-origin> <keycloak-origin>; frame-ancestors 'none'; base-uri 'self'`
  (no `unsafe-eval`; `frame-src` is for the YouTube players). Start in report-only mode and check the Keycloak login flow. This repository
  does not set it.
- Dependency updates for `react-pdf`/`pdfjs-dist` and PDFBox (Dependabot or Renovate).

## Tests

Backend: `FileUrlSignerTest` (tampering, expiry, other keys), `ClamAvScannerTest` (protocol against a
fake clamd, error replies, unreachable scanner), `FileOriginControllerTest` (headers, ranges, wrong
host, tampered and expired links, non-clean files, API not exposed on the file host, thumbnails),
`MaterialModerationIntegrationTest` (infected upload rejected, author/admin access),
`ForumAttachmentDownloadSecurityTest`, `MediaFileInspectorTest` (500 and 501 pages),
`FileBackfillRunnerTest`. A test-only `TestScannerConfig` replaces clamd and treats the EICAR string
as infected.

## Known limits

- PDFBox and pdf.js parse untrusted PDFs; ClamAV does not catch zero-day parser exploits.
- A signed link can be shared until it expires.
- The file host is the same JVM: origin isolation protects browsers, not the server.
- `Resource.path` stores absolute paths, so moving the upload directory breaks existing rows.
- Uploads are unavailable while clamd is down.
