# Ifriqiya Academic Circle

The application is organised around three user-facing areas:

- **Zitouna** — unified discovery for forum posts, roadmaps, learning materials, and FAQs.
- **About us** — the project mission and community principles.
- **Profile** — registration, sign-in, and account controls.

## Zitouna model

Content is organised by tags rather than folders. Tags belong to one of four fields: institution, program/position, topic, or subtopic. A subtopic can be nested at most two levels below a topic. Tag types carry validation rules such as the number of required institutions or programs; the seeded Exchange and Double degree types require two institutions.

Users can filter the unified feed by content area and tags, search by title or aliases, and start a post from the filtered view. Those filters are passed into the post form. Missing tags can be proposed and enter the administrator queue.

Forum posts, roadmaps, and learning materials are submitted as `PENDING` and only become public after administrator approval. Comments remain immediate. If tag-type rules change, published content that no longer satisfies them is marked `NEEDS_FIXING`.

Learning-material uploads accept PDF, audio, and video files and capture optional context about the contributor's grade, solution approach, method, and followed roadmap. Files are stored below `uploads/materials`, which is ignored by Git.

## Main API endpoints

| Method | Endpoint | Purpose |
| --- | --- | --- |
| `GET` | `/api/zitouna/feed` | Search and filter the unified feed |
| `GET` | `/api/tags` | List approved tags and suggestions |
| `POST` | `/api/tags/proposals` | Propose a missing tag |
| `GET` / `POST` | `/api/learning-materials` | Browse or submit PDF/audio/video material |
| `GET` | `/api/faq` | Read published FAQ entries |
| `GET` | `/api/admin/moderation` | Review pending and needs-fixing content |
| `POST` | `/api/admin/moderation/{area}/{id}/{decision}` | Approve, reject, or request fixes |
| `POST` / `PUT` | `/api/admin/tag-types`, `/api/admin/tag-types/{id}` | Create or update validation rules |
| `POST` / `PUT` / `DELETE` | `/api/admin/faq`, `/api/admin/faq/{id}` | Maintain one-question/one-answer FAQ entries |
| `POST` / `DELETE` | `/api/admin/users/{id}/ban` | Ban or unban a contributor |

Administrator endpoints require an authenticated account that already has the `ADMIN` role in `user_roles`. The application deliberately does not auto-promote a registered user.

## Run locally

New accounts require email verification before signing in. Configure SMTP or the optional local Mailpit inbox using [Email verification setup](docs/SECURITY_DEPLOYMENT_REPORT.md#4-configure-and-verify-email-delivery). Existing accounts retain their current login behavior.

Before starting, configure independent database administrator/application passwords and provision the `studyapp` database role as described in [Security configuration and rollout](docs/SECURITY_DEPLOYMENT_REPORT.md). Existing PostgreSQL volumes need the documented migration; changing Compose variables does not rotate their credentials.

1. Start the backend with `gradlew.bat bootRun` on Windows or `./gradlew bootRun` on macOS/Linux. Docker must be available for the configured PostgreSQL service.
2. In `frontend`, run `npm install` and then `npm run dev`.
3. Open `http://127.0.0.1:5173/#home`.

The backend uses Java 17. Frontend production verification is `npm run build`; linting is `npm run lint`.




Verification email delivery also requires the persistent `VERIFICATION_OUTBOX_KEY` backend secret and the [outbox schema migration](docs/authentication/verification-outbox-schema.sql). Follow the [security deployment report](docs/SECURITY_DEPLOYMENT_REPORT.md) before deploying.

## PDF upload and review

Build the isolated PDF renderer before accepting PDF submissions. From the repository root, run the Gradle worker build and build the local container image.

```powershell
.\gradlew.bat pdfWorkerJar
docker build -f docker/pdf-worker/Dockerfile -t study-pdf-worker build/pdf-worker
```

On Linux, use `./gradlew pdfWorkerJar`. The backend must be able to start the local image through Docker. Run the backend with access to a dedicated rootless Docker daemon with cgroup v2 CPU, memory, and PID controls delegated for this worker. Avoid giving an Internet-facing app access to the host root Docker socket. Each conversion runs without network access or application mounts, with a read-only filesystem, bounded scratch space, and CPU, memory, PID, and wall-clock limits. Uploads fail if the worker is unavailable or conversion fails. The application rebuilds the public PDF from bounded pixel data and discards the source after conversion.

Admins review JPEG pages in the moderation queue. Approved readers receive an image-only PDF. PDFs must be unencrypted and fit within 150 pages, 50 million rendered pixels, and 64 MiB of generated files. The rebuilt PDF has no selectable text or source accessibility structure. Reply files need their own approval.

Deployments that use schema validation need this change before starting the new backend. Development schema auto-update creates the column.

```sql
ALTER TABLE forum_attachments ADD COLUMN IF NOT EXISTS moderation_status VARCHAR(255);
```

PDFs stored before this feature are blocked from the review download and public content routes. Replace them through the normal upload flow and approve the replacement before sharing it. Existing reply media awaiting its first file review appears in the moderation queue.
