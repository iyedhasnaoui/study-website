# Learning material thumbnails

Each PDF learning material gets a first-page thumbnail, generated once at upload and stored. Audio
and video materials (and PDFs without a thumbnail) show a type-colored placeholder with an icon.

## Generation (`ThumbnailService`)

- PDFBox renders page 1 at 480 px width, anchored to the top of the page, and crops it to a 4:3
  frame (480 x 360); anything below the frame is cut off. Short pages are padded with white.
- The server then writes a brand-new JPEG (quality 0.82). The stored file contains only the picture;
  nothing else from the uploaded document survives, so no client-side generation is involved.
- Limits: the render height is capped at 2,000 px (very tall pages cannot exhaust memory), and the
  render runs on a bounded pool of two daemon threads with a 20-second timeout.
- Failure never fails the upload: the material is saved without a thumbnail and the card shows the
  placeholder. A failed render leaves no file behind.
- Files are named with a random UUID under `app.upload.thumbnail-directory`
  (`uploads/thumbnails` by default; add it to backups). The file name is stored in the new nullable
  column `resources.thumbnail_filename`.

## When it runs

- **At upload**, in `ZitounaService.submitMaterial`, after the virus scan came back clean. If the
  transaction rolls back, the thumbnail file is deleted (`FileRollback`).
- **On delete**, `deleteLearningMaterial` removes the thumbnail file with the material.
- **Backfill**, at startup (`FileBackfillRunner`), for clean PDF materials that have none. A PDF that
  cannot be rendered is retried at the next start.

## Serving

- The material response has a new `thumbnailUrl`. It is a signed link (`/files/thumb/{id}`) on the
  file host, and it is set only for signed-in callers and only for clean materials. Anonymous visitors
  get `null` and see the placeholder, consistent with "files need a login".
- The file origin serves it as `image/jpeg` with the same hardened headers as other files; see
  [../file-security/README.md](../file-security/README.md).
- Links last 10 minutes. A materials list left open longer shows placeholders for images that load
  late; reloading restores them.

## Card

`MaterialCard` renders `<img src={thumbnailUrl} loading="lazy" alt="">` inside the 4:3 slot with
`object-fit: cover; object-position: top`. If the image fails to load (for example an expired link) it
falls back to the placeholder. The type badge and the admin menu stay above the image.

## Files

- Backend: `ThumbnailService`, `FileBackfillRunner`, `FileOriginController` (kind `thumb`),
  `ZitounaService` (generation, delete, `thumbnailUrl`), `Resource.thumbnailFilename`,
  `ResourceRepository.findByTypeAndScanStatusAndThumbnailFilenameIsNull`,
  `ZitounaDtos.LearningMaterialResponse.thumbnailUrl`.
- Frontend: `MaterialCard.tsx`, `types.ts`, `zitouna.css` (`.material-card__image`).
- Tests: `ThumbnailServiceTest` (4:3 JPEG, top crop, very tall page, broken PDF, path traversal),
  `FileBackfillRunnerTest`, `FileOriginControllerTest`, `MaterialModerationIntegrationTest`, and the
  card test for the image and its fallback.

## Not done

Forum PDF attachments do not get thumbnails (decided with the project owner).
