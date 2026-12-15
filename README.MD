> [!TIP]
> **Testing instance is LIVE** — Try it now: **[152-67-66-214.sslip.io](http://152-67-66-214.sslip.io)**

# Ifriqiya Academic Circle

The application is organised around three user-facing areas:

- **Zitouna** — unified discovery for forum posts, roadmaps, learning materials, and FAQs.
- **About us** — the project mission and community principles.
- **Profile** — registration, sign-in (through Keycloak), and account controls.

## Zitouna model

Content is organised by tags rather than folders. Tags belong to one of four fields: institution, program/position, topic, or subtopic. A subtopic can be nested at most two levels below a topic. Tag types carry validation rules such as the number of required institutions or programs; the seeded Exchange and Double degree types require two institutions.

Users can filter the unified feed by content area and tags, search by title or aliases, and start a post from the filtered view. Those filters are passed into the post form. Missing tags can be proposed and enter the administrator queue.

Forum posts, roadmaps, and learning materials are submitted as `PENDING` and only become public after administrator approval. Comments remain immediate. If tag-type rules change, published content that no longer satisfies them is marked `NEEDS_FIXING`.

Learning-material uploads accept PDF, audio, and video files and capture optional context about the contributor's grade, solution approach, method, and followed roadmap. Files are stored below `uploads/materials`, which is ignored by Git.

## Independent review

Administrators can view and edit their own queued content. A different administrator must accept it, reject it or request fixes. For a pending edit, both the original author and the person who submitted the revision are excluded from the decision. Older edits without a recorded submitter default to the original author.

The submitting administrator can withdraw a queued submission. A new submission stays unpublished as `WITHDRAWN` until edited and submitted again. Withdrawing a revision discards the proposed changes and keeps the published version.

For existing PostgreSQL databases, apply [the independent review migration](docs/security/independent-review.sql) before upgrading the API. Fresh development databases use the generated schema.

## Pages and links

The frontend uses hash routes. All Zitouna pages live under `#zitouna/`.

| Route | Page |
| --- | --- |
| `#zitouna/discover`, `/materials`, `/roadmaps`, `/forum`, `/faq`, `/admin` | Zitouna tabs (`admin` is for administrators) |
| `#zitouna/admin/{area}/{id}` | Full submission and file review for administrators |
| `#zitouna/admin/tags` | Tag manager: rename tags or change their type (administrators) |
| `#zitouna/materials/{id}` | Learning material in the document viewer |
| `#zitouna/roadmaps/new` | Create a roadmap |
| `#zitouna/roadmaps/{id}` | Roadmap preview |
| `#zitouna/roadmaps/{id}/nodes/{nodeId}` | Preview with that step selected and centred |
| `#zitouna/roadmaps/{id}/edit` | Roadmap editor |
| `#zitouna/forum/new` | Create a post |
| `#zitouna/forum/{id}` | Forum post and replies |
| `#zitouna/forum/{id}/attachments/{attachmentId}` | Forum attachment viewer |

Old `#roadmaps...` and `#forum...` links redirect to the matching `#zitouna/...` URL.

## Roadmaps

- **Preview** is read-only and open to everyone who can see the roadmap. Selecting a step centres it and opens its notes beside the board (below it on narrow screens).
- **Edit** is for the author, unless the roadmap is rejected. The editor warns before you leave through its links, the Zitouna tabs, **Back to Home** or the logo with unsaved changes. The browser's Back button does not warn.

## Document viewer

PDFs open in a viewer built on `react-pdf` (pdf.js), used for learning materials, forum attachments and the administrator's review files. It scrolls continuously and has page navigation, zoom and, where allowed, download. It is loaded only when a document is opened, and the pdf.js worker is bundled with the app rather than fetched from a CDN. Unapproved materials can be viewed by their author and administrators but not downloaded from the viewer.

## YouTube links

YouTube links in forum posts, replies, roadmap step notes and roadmap descriptions (once expanded) get a **Play YouTube video** button. Nothing is requested from YouTube until it is clicked; the player then loads from `youtube-nocookie.com`. Links must start with `http://` or `https://`.

If the web server sends a Content-Security-Policy, it needs `frame-src https://www.youtube-nocookie.com`.

## File security

Uploaded learning materials and forum attachments are checked before anyone can open them:

1. The upload is validated (allowed types, file signature, structure, 50 MB per file, 150 pages per PDF).
2. It is scanned by ClamAV. Infected files are rejected, and uploads are refused while the scanner is unavailable.
3. Files are served from a separate host name through signed links that expire after 10 minutes by default. Getting a link requires sign-in. PDF thumbnails use signed links too.

Details, response headers and known limits: [File security pipeline](docs/file-security/README.md).

## PDF upload and review

Before accepting PDF uploads, build the isolated renderer from the repository root. Use `gradlew.bat` on Windows.

```sh
./gradlew pdfWorkerJar
docker build -f docker/pdf-worker/Dockerfile -t study-pdf-worker build/pdf-worker
```

The backend starts the local image through the Docker CLI. Use a dedicated rootless Docker daemon with cgroup v2 CPU, memory and PID controls delegated to the worker. Keep the host root Docker socket away from the web application. Each conversion runs offline with a read-only filesystem, bounded scratch space and a timeout. Uploads fail if rendering or scanning fails.

New material and forum PDFs must be unencrypted and fit within 150 pages, 100 million rendered pixels and 64 MiB of generated files. The isolated worker renders at up to 4× scale with a maximum side of 3,200 pixels. Longer documents share the pixel budget across pages. Rebuild the worker image when upgrading the backend because the output format now includes text positions.

The backend builds JPEG previews and a new PDF from the rendered pages. A selection layer uses extracted text and a local font. The original PDF, its fonts, links and interactive elements are discarded. Scans without embedded text and previously converted image-only files have no selectable text. Re-upload the original to benefit from the new renderer. Text extraction is limited to 250,000 glyphs per document and characters supported by the bundled font.

In **Admin queue**, click a submission title to open the full review, including editing and moderation controls. The first PDF opens automatically. **View** opens the shared viewer inline and **Page images** shows the JPEG previews. Older files keep their existing permissions. The viewer itself requires no schema changes. See the [file security pipeline](docs/file-security/README.md).

## Main API endpoints

| Method | Endpoint | Purpose |
| --- | --- | --- |
| `GET` | `/api/zitouna/feed` | Search and filter the unified feed |
| `GET` | `/api/tags` | List approved tags and suggestions |
| `POST` | `/api/tags/proposals` | Propose a missing tag |
| `GET` / `POST` | `/api/learning-materials` | Browse or submit PDF/audio/video material |
| `GET` | `/api/learning-materials/{id}/file-access` | Get signed links to a material's file (sign-in required) |
| `GET` | `/api/forum/attachments/{id}/file-access` | Get signed links to a forum attachment (sign-in required) |
| `GET` | `/api/faq` | Read published FAQ entries |
| `GET` | `/api/admin/moderation` | Review pending and needs-fixing content |
| `POST` | `/api/admin/moderation/{area}/{id}/{decision}` | Approve, reject, request fixes, or withdraw your own submission |
| `POST` / `PUT` | `/api/admin/tag-types`, `/api/admin/tag-types/{id}` | Create or update validation rules |
| `GET` / `PUT` | `/api/admin/tags/{id}/edit-impact`, `/api/admin/tags/{id}` | Preview the effect of a tag edit, then rename or retype the tag |
| `POST` / `PUT` / `DELETE` | `/api/admin/faq`, `/api/admin/faq/{id}` | Maintain one-question/one-answer FAQ entries |
| `POST` / `DELETE` | `/api/admin/users/{id}/ban` | Ban or unban a contributor |

Administrator endpoints require an account that has the `ADMIN` realm role in Keycloak. The application deliberately does not auto-promote a registered user.

## Run locally

Before deploying anywhere other than your own machine, follow [Deployment security](docs/DEPLOYMENT_SECURITY.md): secrets, network exposure, logging, upload limits and the release checklist.

You need Java 17, Docker and Node.js. The account that runs the backend must be able to run `docker` without `sudo`. Run the commands from the repository root, and use `gradlew.bat` on Windows. [new_commands.md](new_commands.md) has the same steps with more detail.

1. Build the [PDF worker](#pdf-upload-and-review) image. Repeat this after backend upgrades. Without the image, PDF uploads fail.

   ```sh
   ./gradlew pdfWorkerJar
   docker build -f docker/pdf-worker/Dockerfile -t study-pdf-worker build/pdf-worker
   ```

2. If your database already has data from an earlier version, apply the [independent review migration](docs/security/independent-review.sql) once. Skip this for a fresh database.

   ```sh
   docker compose up -d postgres
   docker compose exec -T postgres psql -U postgres -d studydb -v ON_ERROR_STOP=1 < docs/security/independent-review.sql
   ```

3. Start the backend with `./gradlew bootRun`. Add `SPRING_PROFILES_ACTIVE=dev` for the [Dev Role Switcher](#dev-role-switcher-in-a-deployed-test-build). `docker-compose.yml` starts automatically and provides PostgreSQL, Keycloak and ClamAV. On the first start ClamAV downloads its signatures for a few minutes, and uploads are refused until it is ready.
4. In `frontend`, run `npm install` and then `npm run dev`.
5. Open `http://127.0.0.1:5173/#home`.

Backend tests are `./gradlew test`. They build the worker jar and run it without Docker. Frontend production verification is `npm run build`; linting is `npm run lint`.

## Configuration

All environment-specific values are read from environment variables. Every variable has a default that matches local development, so **running locally needs no setup**.

On a server, put them in a `.env` file in the repository root, starting from `.env.example`. Docker compose, the backend and the frontend build all read it. Use plain `KEY=value` lines without quotes, and no empty values. Real environment variables take precedence. The backend looks for `.env` in its working directory; set `APP_ENV_FILE` to use another path.

Server setup: [Cloud deployment](docs/file-security/cloud-deployment-fix.md).

### Backend (Spring Boot)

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

#### File security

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

### Frontend (Vite, build-time)

Vite inlines these when building, so rebuild after changing them. They are read from the env files in the repository root: see `.env.example`; `.env.development` holds the local values.

| Variable | Purpose | Local default | Test deployment |
| --- | --- | --- | --- |
| `VITE_API_BASE_URL` | Backend base URL, no trailing slash | `http://localhost:8080` | `https://<api-host>` |
| `VITE_KEYCLOAK_URL` | Keycloak server | `http://localhost:8081` | `https://<keycloak-host>` |
| `VITE_KEYCLOAK_REALM` | Keycloak realm | `iac` | `iac` |
| `VITE_KEYCLOAK_CLIENT_ID` | Keycloak public client | `iac-frontend` | `iac-frontend` |

### Keycloak container (docker-compose)

| Variable | Purpose | Local default |
| --- | --- | --- |
| `FRONTEND_URL` | Frontend origin added to the `iac-frontend` client's redirect URIs/web origins on first realm import (the localhost entries are always kept) | `http://localhost:5173` |

For an already-imported realm, add the deployed frontend origin to the `iac-frontend` client in the Keycloak admin console instead.

### Dev Role Switcher in a deployed test build

The switcher sends an `X-Dev-Role` header that the backend honours only under the `dev` profile, so the backend needs just `SPRING_PROFILES_ACTIVE=dev`. The frontend shows and uses the switcher only when `import.meta.env.DEV` is true, which a normal `vite build` makes false. To keep it in a test build without code changes, build with:

```
NODE_ENV=development npx vite build --mode development
```

Do not use the `dev` profile or this build mode for a public deployment: any signed-in user could then grant themselves ADMIN.
