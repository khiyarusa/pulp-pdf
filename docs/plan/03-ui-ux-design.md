# 03 — UI/UX & Motion Design (anti-dry)

Amin's complaint about 0.6: *"the menu and UI are extremely dry; it must become very alive and
make people enjoy using it."* This document is the acceptance criterion, not decoration.

## 1. Feeling principles

1. **Nothing is static.** Every screen has an entrance/exit transition, spring-based touch
   response (not a plain fade), and at least one meaningful living element: animated reading
   progress, a cover with depth and shadow, an audio waveform, soft drifting background shapes in
   reading mode, an animated streak ring.
2. **Physics, not linearity.** Springs with mass/stiffness/damping for press, selection, sheets
   and shared elements; inertial scrolling with elastic edges; page turns with a gentle bend.
3. **Quiet sound & haptics.** Subtle, optional tick on selection and haptic feedback on long-press
   / page snap; off by default for anything annoying. Respect system settings.
4. **Human language.** Persian first, natural phrasing, no machine-like or developer text in
   player-facing UI. A discreet "made by Pumpkin Labs" credit.
5. **Three primary choices per screen.** Advanced options are tucked away but reachable; a
   first-time user never faces a wall of controls.
6. **Alive but light.** Motion runs on the frame budget; on weak devices quality steps down
   automatically (shorter travel, fewer blobs, no blur) while the liveliness never dies.

## 2. Visual language

### 2.1 Brand & palette

Pulp is warm paper and ink with a pumpkin accent. Light is the default; dark is a rich warm
charcoal, and AMOLED is true black for reading.

| Token | Light | Dark | Use |
|---|---|---|---|
| `paper` | `#FAF3E7` | `#14110E` | App background |
| `paperRaised` | `#FFFBF4` | `#1E1915` | Cards, sheets |
| `ink` | `#241A10` | `#F3E9DA` | Primary text |
| `inkMuted` | `#7A6A58` | `#B3A390` | Secondary text |
| `pumpkin` | `#E0661B` | `#FF8A3D` | Primary accent, FAB, active states |
| `amber` | `#F2A541` | `#FFC46B` | Secondary accent, highlights |
| `berry` | `#C2456A` | `#F27A9A` | Favorites, destructive hints |
| `teal` | `#1F7A6D` | `#4FC3B0` | Success, finished |
| `violet` | `#6C4BD9` | `#A28BFF` | Study, secondary actions |
| `hairline` | `#E7DAC6` | `#2E2721` | Borders, dividers |

Reading themes (reader background / page tint): **Paper** (`#F6EEDF`), **Sepia** (`#F1E2C8`),
**Night** (`#15120F`), **AMOLED** (`#000000`). Transitions between themes animate colour over
320 ms (not a hard cut).

Page comfort filters (applied to rendered page pixels): **Normal**, **Night soft** (warm dim),
**Invert**, **Grayscale**, **Sepia**. Filters are colour matrices interpolated over 260 ms so
switching feels like a dimmer, not a flash.

### 2.2 Typography

- Family: bundled **Noto Sans** + **Noto Sans Arabic** fallback (OFL). Persian and Latin share
  one family stack so mixed text stays consistent.
- Scale (sp): display 34 / title 24 / headline 19 / body 15 / label 13 / caption 11.5.
- Weights: 700 display/title, 600 headline/labels, 400 body. Line height 1.35× Latin, 1.55×
  Persian.
- Persian digits (`۰۱۲۳۴۵۶۷۸۹`) in the Persian UI for counts, percentages, page numbers and
  dates; Latin digits in the English UI.
- No vertical letter-by-letter breaking: text uses `TextOverflow.Ellipsis` with `maxLines`, never
  `softWrap=false` in narrow columns; mixed bidi strings are wrapped in proper direction spans.

### 2.3 Shape & depth

- Radii: cards 24 dp, covers 14 dp, chips/pills 999 dp, sheets 28 dp top corners, buttons 18 dp.
- Layered soft shadows (ambient + key) under covers and floating bars; covers get a subtle paper
  stack (two offset rounded layers behind the real cover).
- Glass bars: raised surface at 88–92% opacity with a 1 dp hairline and soft shadow; no blur on
  low-end profiles.

### 2.4 Background life

- Library: two or three very soft radial gradient "blobs" (pumpkin, amber, berry at 10–16% alpha)
  drift slowly (18–26 s loops, 30–60 dp travel). They pause when the screen is not resumed and
  are disabled by reduce-motion.
- Reader: quiet; only a slow breathing halo behind the page on the empty margins in light themes,
  and page shadows that respond to zoom.

## 3. Motion system

| Motion | Spec |
|---|---|
| Press feedback | scale 0.96 + slight elevation change, spring `dampingRatio=0.55, stiffness=520`; release overshoots to 1.0 |
| Card entrance (stagger) | slide up 24 dp + fade + scale 0.96→1, 360 ms spring, 40 ms stagger per item, capped at 8 items |
| Chip selection | selected pill width/colour animates with spring; layout reorder via `animateItem` / `animateContentSize` |
| Search filtering | grid items animate to new positions (`animateItem`), removed items fade/shrink 180 ms; result count rolls |
| Continue-reading progress | gradient fill with travelling shimmer; percentage counts up with spring; cover floats ±3 dp over 4.5 s |
| Shared element | book cover expands into the reader page surface (`SharedTransitionLayout`, bounds transform spring `dampingRatio=0.82, stiffness=380`) |
| Reader chrome | top/bottom floating bars slide+fade with spring (420 ms), driven by tap or scroll direction |
| Page turn | pager with `rotationY` tilt ±14°, scale 0.94→1 and edge shadow following `currentPageOffsetFraction`; snapping spring |
| Zoom | pinch anchored at finger centroid; double-tap 2.4× at tap point with spring; bounce back at bounds; reset animates to 1× |
| Theme/filter change | colours 320 ms `FastOutSlowIn`; colour matrix 260 ms; background crossfade |
| Palette open | colour dots fan out from the palette button with staggered spring scale/translation |
| Pen stroke | live path drawn on the frame of input; taper/pressure width; smooth Catmull-Rom→cubic; ink colour swatch ring springs on selection |
| Bookmark toggle | ribbon scales 0.6→1.25→1 with spring + small burst ring |
| Undo snackbar | slides up with spring, progress hairline shrinks over 4 s |
| Reduce motion | when system animator scale is 0 or battery saver motion-off: durations collapse to ≤ 80 ms, loops stop, shared elements become quick fades; all function remains |

Implementation: `core/ui/motion` holds the spring specs and a `LocalReduceMotion` flag derived
from `Settings.Global.ANIMATOR_DURATION_SCALE`.

## 4. Screens

### 4.1 Library (slice 1)

Layout (RTL mirrors automatically):

1. **Header** — greeting/title ("کتابخانهٔ من" / "My Library") with an animated accent dot;
   right side: language pill (`فا ⇄ EN`, springs on tap), appearance toggle (sun/moon morph).
   Subtitle: "۳ کتاب · ۱ در حال خواندن" (counts animate on change).
2. **Search field** — glass pill with search icon, animated focus ring, live filtering, clear
   button that scales in; highlights matched text in results. Placeholder: "جستجو در کتابها…".
3. **Continue-reading hero** — large rounded gradient card (pumpkin→amber) with the real cover
   (paper stack, float animation, tap → shared element), title/author, animated progress bar
   with shimmer + percentage, and a "Continue" pill with an arrow that nudges on idle. If no
   book has been opened, the hero offers the most recently added book with "Start reading".
4. **Filter chips** — All / Reading / Favorites / Finished with counts; selected chip springs
   and the grid animates to the new layout. A sort pill opens an animated menu (Recently read,
   Recently added, Title, Progress) and a grid/list toggle.
5. **Shelf grid** — 2 columns on phones (adaptive ≥ 3 on tablets): real cover with stack/shadow,
   favourite heart badge (spring bounce + burst), format badge (e.g. PDF, from the Rust sniffer),
   reading progress hairline, title/author, press scale. Long-press lifts the card (scale 1.03,
   dim backdrop) and opens an action sheet: Open, Favourite, Delete. List mode rows support
   drag-to-reveal Favourite/Delete with spring snap and **Undo** snackbar.
6. **Add button** — pumpkin FAB with a rotating `+`; opens the system picker for documents
   (multi-select). Import shows an inline animated progress pill; unsupported formats show a
   clear sheet with the Rust sniffer's reason and suggestion.
7. **Empty state** — an illustrated stack of books with a floating bookmark, inviting copy
   ("کتابخانهات خالی است — اولین PDFات را اضافه کن") and a big primary button. Never a blank page.
8. **Entrance** — header, search, hero, chips and grid stagger in over 500 ms; hero cover floats
   continuously.

### 4.2 Reader (slice 1)

1. **Canvas** — full-screen reading surface in the active reading theme. Paged mode: a horizontal
   pager of paper sheets (rounded corners + soft shadow on light themes; edge-to-edge on night),
   with a gentle 3D turn. Continuous mode: a smooth vertical list of sheets. Page 1 renders
   immediately, neighbours prefetch; a soft skeleton shimmer covers the frame while the bitmap
   arrives (no white flash).
2. **Zoom** — pinch with finger-anchored zoom (1×–5×), pan when zoomed, double-tap to 2.4× at
   the tap point, spring bounce at bounds, animated reset. At high zoom the page re-renders at
   higher resolution (tile/refinement budget in `core/pdf`), never upscaling blur.
3. **Floating chrome** — tap the centre toggles glass top/bottom bars with spring:
   - top: back, title + author, bookmark (spring + burst), pen toggle, palette (theme/filter),
     more (paged/continuous mode, reading theme cycle).
   - bottom: page slider with animated thumb, "۱۲ از ۴۸" counter, prev/next buttons.
   - bars auto-hide after 3 s of inactivity; swiping pages keeps them hidden if hidden.
4. **Palette** — the palette button opens an expanding "pencil box": reading-theme swatches
   (Paper/Sepia/Night/AMOLED) and comfort-filter swatches (Normal/Night soft/Invert/Grayscale/
   Sepia) fan out with staggered spring; selecting one transitions colours/matrix smoothly and
   shows a tiny live preview dot.
5. **Pen (one smooth pen in slice 1)** — toggling pen mode shows a bottom dock: 6 ink colours as
   spring-selected dots, 3 widths, undo, redo, done. Drawing captures pressure, smooths the
   path, draws live at input rate, and on lift saves a PLPA v2 payload through the Rust codec +
   checksummed atomic store. Existing 0.6 PLPA v1 ink/highlight annotations on the page are
   decoded by Rust and rendered (so migrated data is visible). Undo removes the last stroke
   (row + payload). Pen and page gestures never fight: in pen mode single-finger drags draw;
   two-finger pinch still zooms.
6. **Resume & bookmarks** — opening starts at `lastPage`; every page change persists progress
   (debounced 300 ms, and immediately on pause/leave). Bookmark toggle writes the existing
   `bookmarks` table; bookmarked pages show a small ribbon. Returning to the library shows the
   updated animated progress and Continue-reading card.
7. **Errors** — missing file, password-protected PDF, corrupt PDF: a friendly full-screen state
   with icon, human message (fa/en), "Try again" and "Back to library". Password prompt for
   encrypted PDFs.

### 4.3 Later screens (design settled here, built in their stages)

- **Study** (S9): 3D flip flashcards (rotationY 0→180 spring, front/back faces, swipe rating),
  animated daily-goal ring, streak flame that breathes, session timer, notes with highlight
  swatches.
- **Studio** (S10): tool cards with a live thumbnail of the user's own document, progress ring
  during operations, before/after preview for page transforms, explicit irreversible-redaction
  confirmation with a red hatch animation.
- **Settings** (S12): live preview pane for theme/font/size changes instantly reflected on a
  real sample page; language switch animates the whole UI direction.
- **Onboarding / first-run**: one-page welcome with an animated stack of formats and a single
  "Add your first document" action; no carousel of feature bullets.

## 5. Persian & RTL

- `LocalLayoutDirection = Rtl` for Persian across the whole app; `start/end` everywhere (never
  left/right). Pager direction, horizontal scroll and list mode swipe directions flip in RTL.
- Persian strings are authored natively (not machine-translated), with Persian digits and the
  Persian decimal separator. English is a first-class parallel catalogue, not a fallback.
- Mixed Persian/Latin strings use bidi-safe formatting (e.g. `"صفحهٔ ۱۲ از ۴۸"`; filenames and
  numbers wrapped where needed).
- Fonts: Noto Sans Arabic covers Persian glyphs with correct joining; no clipped descenders;
  line height increased for Persian.
- Language switch is instant (no restart): `CompositionLocal` strings + layout direction update
  and the UI animates its direction change. The choice persists across restarts.

## 6. Accessibility

- Touch targets ≥ 48 dp; icon buttons carry `contentDescription` from the string catalogue.
- Semantic headings and roles; custom canvas pages expose `contentDescription` ("صفحهٔ ۳ از ۱۲").
- Live regions for progress and snackbars; TalkBack reads page changes, bookmark state, and
  filter/theme selection.
- Contrast ≥ 4.5:1 for text in all themes; high-contrast dark and AMOLED supported.
- Large font support: layouts use `sp` text and wrap; controls remain reachable (scrollable
  sheets).
- Reduce motion respected (see motion table); haptics/sound optional.
- The emulator evidence run checks TalkBack labels via `uiautomator dump` (content-desc
  present for every icon button) and reports it.

## 7. Lightness in the UI

- Compose-only; no image-loading library, no DI framework, no navigation framework beyond a
  tiny state-based host with shared-element animation.
- Covers decoded off the main thread at display resolution with an in-memory LRU (≈ 8 MB) and a
  disk cache already generated at import (360 px PNG).
- Page bitmaps: bounded LRU (≤ 48 MB), rendered at display resolution (≤ 1.5× width), cancelled
  when a page leaves the viewport; neighbour prefetch only one page ahead/behind.
- Background loops use `rememberInfiniteTransition` on `graphicsLayer` (no recomposition per
  frame); lists use stable keys and `animateItem`.
- Cold start path: no PDFium load, no Rust-heavy work until a document is opened; Room query on
  IO; first frame draws header/hero skeleton immediately.
