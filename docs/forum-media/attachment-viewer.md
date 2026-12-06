# Forum attachments: viewer, signed links and the feed indicator

## Attachment types and how they are shown

Forum posts and replies support PDF, audio and video attachments (up to five per contribution; see
[README.md](README.md)). There are no image attachments.

| Type | Display |
| --- | --- |
| PDF | a card that opens the shared document viewer at `#forum/:postId/attachments/:attachmentId` |
| Audio | native `<audio controls>` playing from a signed link |
| Video | native `<video controls>` playing from a signed link |

Anonymous visitors see "Sign in to view this file." instead of the player (signed links need an
account).

## Viewer route

- `forumRoutes.ts`: new route kind `attachment`, `getForumAttachmentHash`, `getAttachmentIdFromHash`;
  `getPostIdFromHash` also understands the attachment hash. Plain post routes (`#forum/12`) are
  unaffected, and a malformed hash falls back to the feed.
- `App.tsx` renders the lazy `AttachmentViewerPage` for that route; its Back button
  ("Back to post") navigates to the post.
- `AttachmentViewerPage` loads the post and looks for the attachment in the post, then in the
  post's replies (reply attachments belong to the same post route). It gets signed links from
  `GET /api/forum/attachments/{id}/file-access` and shows the file in `DocumentViewer`, with a side
  panel of file name, size, upload date, post title and author. Download is available for approved
  posts. Non-PDF attachments show "Preview is available for PDF files only."
- `AttachmentGallery` takes a new `postId` prop, passed by `PostCard`, `ForumPostPage` and
  `ReplyItem` (which uses `reply.postId`).

See [../document-viewer/README.md](../document-viewer/README.md) for the viewer itself and
[../file-security/README.md](../file-security/README.md) for the signed links.

## Backend changes

- Removed `GET /api/forum/attachments/{id}/content` (it served files anonymously) and `contentUrl`
  from `ForumAttachmentResponseDto`.
- Added `GET /api/forum/attachments/{id}/file-access` (login required): published posts are open to every signed-in user; attachments of pending, needs-fixing or rejected posts are open only to their uploader and admins, and get no download link until approval. Banned authors stay hidden, the parent must be unambiguous, and the scan must be clean.
- Uploads are scanned before they are saved; see the security doc.
- Tests: `ForumAttachmentDownloadSecurityTest` now covers the access route (login required, unscanned
  files refused, download link only when approved), and the author-visibility tests were adjusted.

## Attachment indicator in the feed

Posts that have attachments show a paperclip and a count in the card's metadata line, after the
replies count: `date · edited · 💬 N replies · 📎 N`.

- `components/AttachmentCount.tsx` mirrors `NodeCount` (the roadmap feed's node count): same
  markup, gold icon token (`--gold-600`, `--gold-400` in dark mode), `role="img"` with an
  `aria-label` and tooltip such as "2 attachments".
- A paperclip is used because attachments can be PDF, audio or video; a PDF icon would be wrong for
  two of the three.
- It shows only in the feed (where the replies count is shown) and only when the post has at least one
  attachment. `ZitounaPage.tsx` needed no change: its Forum tab renders the same `PostCard`.
- Tests: `AttachmentCount.test.tsx`, and a `PostCard.test.tsx` case for the count appearing only with
  attachments.

## Other tests

`AttachmentGallery.test.tsx` (PDF route link without fetching, signed audio source, anonymous message,
route parsing) and `AttachmentViewerPage.test.tsx` (post attachment, reply attachment, unknown
attachment).

## Open point

The new route uses the existing "detail page" path in `App.tsx`'s history and scroll handling
unchanged (its hash starts with `#forum/<id>`). Back and scroll restoration across post, attachment
viewer and back were not checked in a browser.
