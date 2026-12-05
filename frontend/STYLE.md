# STYLE.md

Source of truth: the Home page (`src/pages/HomePage.tsx`, `src/App.css`, tokens in `src/index.css`).

## Colors
- Navy: `--navy-950` #061936, `--navy-900` #082651, `--navy-800` #0c356b, `--navy-700` #174a86
- Gold: `--gold-600` #a97920, `--gold-500` #c39538, `--gold-400` #ddb55b
- Surfaces: `--cream` #f7f4ec (page), `--paper` #fffdf8 (cards), `--line` navy 13% (borders)
- Text: `--ink` #0a244f, `--muted` #667085
- Dark: navy-950 page, #f7f1e2 headings, #aebbd0 secondary text, gold 16% borders
- Use the variables. No new hex values, and no Tailwind slate/zinc/gray/amber/sky accents.

## Typography
- Headings: `Georgia, "Times New Roman", serif`, weight 400. Body and UI: Inter, then system sans.
- Hero h1 (Home only): `clamp(4rem, 7.3vw, 7.2rem)`
- Section h2: `clamp(2.6rem, 5vw, 4.8rem)`, line-height 1.03, letter-spacing -0.045em
- Card h3: 2rem
- Eyebrow (`.eyebrow`): .72rem, 800, uppercase, letter-spacing .16em, gold-600

## Spacing and layout
- Use the 4px scale (Tailwind `mb-4`, `mb-8`, `mb-10`...) for new spacing. No one-off values.
- Content width: `.section-shell` (max 1180px). Section padding: 120px, 82px on mobile.
- Check light, dark and 640px-wide layouts.

## Page headers
- Section header: `.section-heading` = eyebrow, serif h2, muted lead (line-height 1.75).
- Zitouna tab header: `.materials-heading mb-10` wrapping a `div` (eyebrow, h2, muted `p`),
  with an optional `.button--gold` beside it. Its h2 is serif 1.65rem, not the section size.
- Tab headings live in `ZitounaPage.tsx`, not inside the feed components.

## Cards
- `--paper` background, 1px `--line` border, radius 28px, soft navy shadow.
- Clickable cards lift on hover (up to -8px).

## Tags
- Use `.tag-row` with `span` children, text `#name`: gold-tint pill, .65rem, 750.

## Buttons
- `.button` pill: min-height 49px, .82rem, 800, hover -2px.
- `.button--gold` primary, `.button--ghost` secondary, `.button--light` on navy surfaces.
- Text action inside a card: underlined bold link, as in `.feature-card__action`.

## Known debt (do not copy)
- Admin, create-post, forum and roadmap views use Tailwind sans headings, colors, buttons and tags.
- `.simple-panel header` (Admin queue) is a second header style.
- `.button--ghost` has no dark-mode style.
- Card radii (28-34px) and muted grays vary; Inter is declared but never loaded.
