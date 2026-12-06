# Learning materials card redesign

Applies to the Learning materials tab only. Forum, Roadmaps and Discover cards were not changed.

## Layout, top to bottom

1. **Thumbnail slot**, 4:3, thin `--line` border. It shows the generated first-page thumbnail when
   there is one (see [thumbnails.md](thumbnails.md)), otherwise a type-colored placeholder with an
   icon (PDF on navy-800, audio on gold-500, video on navy-700). The type badge sits over it, and
   admins get the "..." menu in the opposite corner.
2. **Status pill** with unchanged classes and text (Awaiting admin approval, Needs fixing, Rejected).
3. **Title**, clamped to two lines.
4. **Byline**: `author · short date` (`formatShortDate`).
5. **Tags** in one row of `.tag-row` pills: the first three, then `+N`.
6. **Chips** for optional fields: Grade as `★ 1.0`, and small icon chips for "Method used" and
   "Roadmap followed", each with a `title` and `aria-label`.

The description and the full labeled fields (Grade, Solution approach, Method used, Roadmap
followed) are shown in the viewer's side panel; see [../document-viewer/README.md](../document-viewer/README.md).

## Behavior

- **Equal heights per row**: the card is a flex column; tags and chips are pinned to the bottom with
  `margin-top: auto`.
- **The whole card opens the viewer**: the title is a real link (`#zitouna/materials/:id`) whose
  `::after` stretches over the card, so Tab and Enter work and the focus ring is drawn on the card.
  Tags and the menu sit above that overlay, so clicking them does not open the card.
- **Delete** lives in the "..." menu (admins only). It keeps the existing `window.confirm` and
  `handleDelete`. The menu closes on outside click and Escape and returns focus to its toggle,
  copying the pattern in `Navbar.tsx`.
- Every card is a link, including the author's own pending cards. Pending cards are only visible to
  their author (and the viewer decides what that author may see).

## Files

| File | Change |
| --- | --- |
| `frontend/src/features/zitouna/components/MaterialCard.tsx` | new, the card |
| `frontend/src/features/zitouna/components/CardMenu.tsx` | new, the "..." menu |
| `frontend/src/features/zitouna/ZitounaPage.tsx` | `MaterialsPanel` renders `<MaterialCard>`; unused imports removed |
| `frontend/src/features/zitouna/zitouna.css` | `.material-card*`, `.card-menu*`, `.material-chip`; old `.material-grid article` rules now exclude the new card because the upload form and the queue edit form still use them |
| `frontend/src/features/zitouna/ZitounaPage.test.tsx` | tests for chips, `+N`, the title link, thumbnail and fallback |

## Notes

- Tokens only: `--paper`, `--line`, `--navy-*`, `--gold-*`, `--muted`, plus the existing dark-mode
  pattern. No new hex values.
- Shared CSS: `.tag-row` is reused unchanged. The `.material-*` classes are used nowhere else.
