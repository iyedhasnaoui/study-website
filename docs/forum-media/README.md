# Forum multimedia contributions

Forum posts and replies can contain written text, uploaded media, or both. A contribution may contain up to five files, with a 50 MB limit per file and a 200 MB total request limit.

## Supported media

- PDF documents
- Audio: MP3, WAV, M4A, AAC, OGG, and WebM
- Video: MP4, WebM, MOV, and M4V
- Voice experiences recorded directly in the browser through `MediaRecorder`

## API shape

Text-only clients can continue sending JSON to `POST /api/forum/posts` and `POST /api/forum/posts/{postId}/replies`.

For media, send `multipart/form-data` to the same endpoint:

- `payload`: an `application/json` part containing the existing post or reply DTO
- `files`: one or more media parts

Responses contain an `attachments` array. Each item includes its type, MIME type, original filename, size, and a `contentUrl`. The media bytes are served by `GET /api/forum/attachments/{attachmentId}/content`.

Downloads follow the parent post's publication status, including attachments on replies. Approved posts and legacy posts with no moderation status allow public downloads. Pending, rejected, and needs-fixing posts return 404 for their attachments, as do missing or invalid parent relationships. Signing in does not bypass this public endpoint's visibility policy. Successful downloads use `Cache-Control: no-store` so newly served files are not retained in HTTP caches after later moderation changes; copies already downloaded or previously cached cannot be revoked.

## Responsibilities

- `ForumAttachmentStorageService` validates filenames, extensions, MIME categories, PDF signatures, and size before writing to an opaque UUID filename.
- `ForumAttachmentService` associates stored media with a post or reply and removes physical files when the parent contribution is deleted.
- `ForumAttachmentController` streams files inline so the frontend can use native audio and video players.
- `MediaComposer` owns file selection, client-side limits, microphone permission, recording, and the pending-file list.
- `AttachmentGallery` renders audio players, video players, and PDF download cards inside the forum feed.

Uploaded files are stored under `uploads/forum` by default. Set `app.upload.forum-directory` to use a different persistent directory in deployment.

## Administrator review

Pending files remain unavailable through public download routes. Administrators can use Review full content in the approval queue and download review files through `/api/admin/previews/**`. These routes require a valid current administrator account, send no-store responses, and deliver files as untrusted downloads rather than inline documents. Review text is escaped. Public readers and ordinary owners do not gain access to hidden files. See the [security deployment report](../SECURITY_DEPLOYMENT_REPORT.md) for release checks and remaining malware-scanning requirements.
