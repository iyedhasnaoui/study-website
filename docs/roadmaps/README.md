# Roadmap preview and UI changes

Date: 2026-12-07

Applies to the roadmap view and edit pages. The roadmap list page was not changed, and neither were
node rules, limits, validation, gates, saving or permissions.

## Routes

| Hash | Shows |
| --- | --- |
| `#roadmaps/{id}` | read-only preview, for everyone |
| `#roadmaps/{id}/nodes/{nodeId}` | preview with that node selected and centred |
| `#roadmaps/{id}/edit` | editor; preview for anyone who cannot edit |
| `#roadmaps/new` | create form, then opens the new roadmap's `/edit` |

Who can edit is unchanged: the author, unless the roadmap is rejected. The author gets an **Edit**
button on the preview and a **View** link on the edit page. View asks before dropping unsaved changes.

## Preview

- No dragging, connecting or deleting; no toolbar or minimap; zoom in/out controls only.
- The mouse wheel scrolls the page instead of zooming. Dragging the board still pans it.
- Clicking a node opens a panel with its type, title, subtitle, notes and linked roadmap. The panel
  sits below the board under 1024px.

## Nodes, lines and board (preview and editor)

- Compact nodes, 160px wide and at least 40px tall. The subtitle is not shown on the node.
- Main topic navy, core steps gold, sub steps cream, optional steps dashed, notes plain text.
- GATE and "has notes" are small navy pills. The dashed ring around gate nodes was removed.
- Lines are solid between main and core steps, dotted otherwise. Arrowheads are smaller.
- The board is `--paper` with a `--line` dot grid and follows the site's theme toggle, not the OS.
  The editor's minimap was removed.

## Header (both pages)

`.eyebrow` label, serif title, then one muted line (author, node count, connections, updated date)
with the tags on the same row. "← Roadmaps" and "Delete roadmap" are text links; delete is still
admin-only and still asks for confirmation.

## Also fixed

"Turn into its own roadmap" now passes the reloaded graph back to the page, so switching between
View and Edit afterwards does not show the graph from before the split.

## Files

Paths are under `frontend/src/`.

| File | Change |
| --- | --- |
| `features/roadmap/roadmap.css` | new, node, board, card and link styles |
| `features/roadmap/components/RoadmapPreview.tsx` | new, the read-only board |
| `features/roadmap/components/RoadmapNodePanel.tsx` | new, the node details panel |
| `features/roadmap/components/flowGraph.ts` | new, graph-to-React-Flow helpers moved out of the editor |
| `features/roadmap/components/RoadmapFlowNode.tsx` | new node look |
| `features/roadmap/components/RoadmapFloatingEdge.tsx` | line colors, solid or dotted |
| `features/roadmap/components/RoadmapGraphEditor.tsx` | uses `flowGraph.ts`; no minimap; split fix |
| `features/roadmap/RoadmapDetailPage.tsx` | preview or editor, new header |
| `features/roadmap/RoadmapPage.tsx`, `roadmapRoutes.ts` | `edit` route |
| `features/roadmap/utils.ts` | deleted, no longer used |
| `test/RoadmapDetailPage.test.tsx` | covers preview, Edit, View and the edit route |

## Known limits

- Browser Back from the edit page drops unsaved changes without asking.
- On touch screens, a swipe that starts on the preview board may pan it instead of scrolling.
- Still in the old style: editor toolbar, hint and side panel, status banners, tags, and the loading
  and error screens.

## Verification

108 tests and the production build pass. The visual result was not checked in a browser as part of
this work.
