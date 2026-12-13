# Forum multimedia contributions

Forum posts and replies can contain written text, uploaded media, or both. A contribution may contain up to five files, with a 50 MB limit per file and a 200 MB total request limit.

## Supported media

- PDF documents (at most 150 pages, subject to [rendering limits](../../README.MD#pdf-upload-and-review))
- Audio: MP3, WAV, M4A, AAC, OGG, and WebM
- Video: MP4, WebM, MOV, and M4V
- Voice experiences recorded directly in the browser through `MediaRecorder`

## API shape

Text-only clients can continue sending JSON to `POST /api/forum/posts` and `POST /api/forum/posts/{postId}/replies`.

For media, send `multipart/form-data` to the same endpoint:

- `payload`: an `application/json` part containing the existing post or reply DTO
- `files`: one or more media parts

Responses contain an `attachments` array. Each item includes its id, type, MIME type, original filename, size and creation time. There is no public download URL: a signed-in client asks `GET /api/forum/attachments/{attachmentId}/file-access` for short-lived signed links (view and, for approved posts, download) and loads the file from the separate file host. See [attachment-viewer.md](attachment-viewer.md) and [../file-security/README.md](../file-security/README.md).

## Responsibilities

- `ForumAttachmentStorageService` validates filenames, extensions, MIME categories, PDF signatures, and size before writing to an opaque UUID filename. Uploads are then virus-scanned (`ClamAvScanner`) and rejected if infected or unscannable.
- `ForumAttachmentService` associates stored media with a post or reply and removes physical files when the parent contribution is deleted.
- `ForumAttachmentController` issues the signed access links. Files themselves are served by `FileOriginController` on the file host, inline, so the frontend can use native audio and video players.
- `MediaComposer` owns file selection, client-side limits, microphone permission, recording, and the pending-file list.
- `AttachmentGallery` renders audio players, video players (from signed links) and PDF cards that open the document viewer. The feed shows an attachment count in a post's metadata.

Uploaded files are stored under `uploads/forum` by default. Set `app.upload.forum-directory` to use a different persistent directory in deployment.
