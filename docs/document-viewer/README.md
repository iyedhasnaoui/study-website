# Document viewer

One reusable PDF viewer used by Learning materials, the admin review panel and Forum attachments.
It is built on `react-pdf` 11.1.0 (pdf.js, `pdfjs-dist` 6.5.438) and is always lazy-loaded, so pdf.js
only loads when someone opens a document.

## Components

| File | Role |
| --- | --- |
| `frontend/src/components/viewer/DocumentViewer.tsx` | the viewer itself (pages, zoom, pager, Download, optional side panel) |
| `frontend/src/features/zitouna/components/MaterialViewer.tsx` | material page: fetches the material and fills the side panel |
| `frontend/src/features/zitouna/ReviewFileViewer.tsx` | admin panel: shows a review file inline |
| `frontend/src/features/forum/AttachmentViewerPage.tsx` | forum attachment page, see [../forum-media/attachment-viewer.md](../forum-media/attachment-viewer.md) |
| `frontend/src/lib/useFileAccess.ts` | asks the API for signed links and renews them before they expire |
| `frontend/src/lib/useBlobUrl.ts` | fetches a file with the bearer token and exposes a temporary blob URL (admin review files) |

`DocumentViewer` props: `fileUrl` (http or blob URL, or `null`), `title`, `side` (optional side
panel), `onBack`, `backLabel`, `downloadName`, `downloadUrl`, `notice`.

## Routes

- Materials: `#zitouna/materials/:id`. `ZitounaPage.tsx` parses it (`getMaterialIdFromHash`) and the
  Materials tab renders `MaterialViewer` instead of the grid. Back returns to `#zitouna/materials`.
- Discover: learning material items now go to that route instead of downloading the file.
- The route is a hash route because the app has no router library.

## Features

- **Side panel** (`MaterialViewer`): description, author, date added, the labeled fields (Grade,
  Solution approach, Method used, Roadmap followed) and tags. The panel is aligned with the top of
  the PDF area, not with the Back button: the header (Back, Download, title) sits above the two-column
  body.
- **Continuous scrolling.** All pages sit in one scrollable area (height `min(80vh, 900px)`). The
  page counter follows the scroll position, and Previous/Next scroll to the neighboring page.
- **Lazy page rendering.** An `IntersectionObserver` (root: the scroll area, margin 800px) draws only
  the pages near the viewport; the others are empty boxes sized from the page's real aspect ratio
  (first page's ratio until a page reports its own). In a 40-page test only about three pages were
  drawn at a time.
- **Zoom.** 50% to 300% in 25% steps with a percentage readout. Zooming keeps roughly the same place
  in the document. Pages scroll horizontally when wider than the area.
- **Download.** A Download button in the header. With a signed `downloadUrl` it saves through the
  link (the file host answers with `Content-Disposition: attachment`). Without one (admin review
  files, shown from a blob URL) it fetches and saves the blob. `downloadUrl={null}` hides the button,
  which is used for unapproved materials.
- **Text selection** is intentionally not offered (text layer off).

## Who can see what

- Anonymous visitors: "Sign in to view this file." (signed links need an account).
- Approved materials: any signed-in user, with a download link.
- Unapproved materials (pending, needs fixing, rejected): the author and admins can view the file;
  nobody else sees the material at all (404). No download link until approval.
- The material metadata comes from `GET /api/learning-materials/{id}` (new): published materials for
  everyone, unpublished ones only for their author or an admin.

## Admin panel

`ReviewFileList` (used in the moderation queue for forum posts and learning materials) used to only
download review files. PDFs now have a **View** link next to **Download**. View fetches the file
through the existing admin-only preview routes with the bearer token, shows it in `DocumentViewer`
inline under the file list (no side panel), and **Close** hides it. Non-PDF files keep Download only.
The preview routes themselves are unchanged (admin only, `octet-stream` attachments with a sandbox CSP).

## pdf.js hardening

- Worker bundled locally: `new URL('pdfjs-dist/build/pdf.worker.min.mjs', import.meta.url)`, set once
  at module level. The production build emits it as a local asset; no CDN.
- `enableXfa: false`. The `isEvalSupported` option no longer exists in pdfjs-dist 6 (the eval code
  path was removed), so there is nothing to disable.
- Scripting stays off (no scripting manager is created). The annotation layer, text layer and forms
  are not rendered.
- The `file` and `options` props are stable (string URL, memoized options object).

## The reload loop (bug and fix)

Symptom: the viewer flashed, fell back to "Loading viewer...", and repeated, refetching the material
and the file each time.

Cause: react-pdf 11 loads through Suspense by default. `<Document>` and `<Page>` suspended inside the
page's own Suspense boundary (the one around the lazy viewer), so React discarded and remounted the
whole viewer on every load, which refetched everything.

Evidence (headless Firefox against a stub API, temporary counters, since removed), 30 seconds:

| Event | Before | After |
| --- | --- | --- |
| `GET /api/learning-materials/52` | 90 | 1 |
| `GET /content` of the file | 88 | 1 |
| `MaterialViewer` mounts | 90 | 1 |
| `onLoadSuccess` | 176 | 1 |

Fix: `suspense={false}` on `<Document>` and `<Page>`, plus `console.error` and an on-screen message
from `onLoadError` (no automatic retry). The remaining doubled counts in development are React
StrictMode.

To verify: open `#zitouna/materials/<id>`; the PDF renders once and stays, and the Network tab shows
the material request and the file request once each (twice in `npm run dev` because of StrictMode).

## Tests

`ZitounaPage.test.tsx` (route, signed link, hardened options, no download while unapproved,
anonymous message), `DocumentViewer.test.tsx` (download via signed link, via blob, error, no file),
`ReviewFileList.test.tsx` (View only for PDFs, Close). react-pdf is mocked in these tests.
