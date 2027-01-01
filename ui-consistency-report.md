# UI/UX Consistency & Component-Reuse Audit

**Date:** 2026-12-31 · **Repo:** downtify-android @ `main` (`4b7367e`, v0.5.3) · **Status:** findings only — no code changed yet.

Three parallel audits: (A) component reuse vs the shared `:core:designsystem` inventory, (B) animation/motion consistency against `MaterialTheme.motionScheme`, (C) visual tokens (color, type, shape, spacing, icons, insets). Every headline finding was spot-verified against the working tree.

---

## Executive summary

The codebase is **unusually conformant** — most screens are model citizens (Downloads, Trash, Discover, Search, Similar, Settings, About, Podcasts, Now Playing). The problems are **concentrated, not systemic**:

| Dimension | Health | Headline |
|---|---|---|
| Components | Good, with a hot spot | Charts / Stats / Monitor predate the design system: raw `TopAppBar`s, hand-rolled list rows, re-invented `KpiTile`, stock `TabRow`s. `KpiTile` and `HeroAction` are dead. 8 cross-screen copy-paste patterns worth hoisting. |
| Animation | Good | 16/21 `animate*AsState` sites and all `Animatable` settle specs already use `motionScheme`. **All 12 `NavHost` navigation transitions bypass it** with hard-coded tweens, plus 4 smaller outliers. |
| Tokens | Good | Icons: **zero bypasses** (328 `DowntifyIcons` refs). Spacing: 1,104 `Spacing.*` vs 22 raw padding lines. Color: 24 real hex hits — the vinyl turntable illustration, app-icon previews, third-party brand colors, QR scanner. |

---

## A. Component reuse

### A1. Direct duplicates of an existing shared component (drop-in replacements)

| # | Location | Hand-rolled | Should be |
|---|---|---|---|
| A1.1 | `feature/charts/ChartsScreen.kt:140`, `feature/stats/StatsScreen.kt:100`, `feature/monitor/MonitorScreen.kt:119` | Stock `TopAppBar` (menu + title + actions) | `PageHeader` (as `DiscoverScreen.kt:136` already does) |
| A1.2 | `feature/charts/ChartsScreen.kt:333-390` (`TracksTab` item) | `Surface` + `Row` + rank + 44 dp `Artwork` + title/subtitle/meta + `IconButton` | `MediaListItem` (`supportingLeading` rank, `trailing` = `CircleButton`) — same shape `RemoteSongRow`/`TrashRow` already get |
| A1.3 | `feature/stats/StatsScreen.kt:291-334` (`RankRow`) | Same recipe as A1.2 | `MediaListItem` — one shared fix covers both screens |
| A1.4 | `feature/stats/StatsScreen.kt:273-288` (`SummaryTile`) | `Surface(surfaceContainer)` + big value + label | `KpiTile` (currently **dead** — zero app usage) inside a `SectionCard` |
| A1.5 | `feature/monitor/MonitorScreen.kt:153`, `feature/charts/ChartsScreen.kt:166` | Stock `PrimaryTabRow`/`PrimaryScrollableTabRow` | `PillTabs` (the design system's section tabs; only Library uses it today) |
| A1.6 | `feature/player/NativeCastSheet.kt:230-284` (`CastDeviceRow`), `:168-227` (`ActiveCastCard`) | `Surface` + `IconAvatar` + title/subtitle/state | `SectionCard(icon=, title=, onClick=)` almost verbatim |
| A1.7 | `feature/podcasts/PodcastsScreen.kt:462-519` (`PodcastCatalogCard`) | `Surface` + 52 dp `Artwork` + title/subtitle + `FilledTonalButton` | `MediaListItem` with a trailing button |
| A1.8 | `feature/downloads/DownloadsScreen.kt:230-239` (`SectionTitle`) | Private section heading | `GroupTitle` (`ui/common/GroupedList.kt:168`) — identical (titleMedium/primary/`heading()`); StatsScreen:231/243/255 hand-rolls the same inline |
| A1.9 | `feature/player/QueueScreen.kt:154-163`, `feature/podcasts/ShowScreen.kt:150-158` | Bare `Text` empty states | `EmptyState` (the rule every sibling screen follows) |

### A2. One-to-one look-alikes (slightly more judgment)

| # | Location | Pattern |
|---|---|---|
| A2.1 | `MonitorScreen.kt:304-328` (`StatusBanner`), `ConnectScreen.kt:777-789` (`Notice`), `MonitorScreen.kt:228-252` (unlock banner), `NativeCastSheet.kt:112-131` (permission banner) | **Four** hand-rolled message banners (`Surface(secondaryContainer/errorContainer)` + optional icon + text). Hoist one shared notice/banner component. |
| A2.2 | `ChartsScreen.kt:268-288` (`SortChipRow`, used 4× in-file), `StatsScreen.kt:176-198` (period chips), `PodcastsScreen.kt:443-459` (`CategoryChipRow`), `SearchScreen.kt:229-252` (filter chips), `MonitorScreen.kt:472-479` + `:520-526` (interval presets, duplicated twice in-file) | **Five screens** reimplement a chip row. `ChoiceGroup`'s doc comment literally says "matching Charts sort chips", yet Charts still hand-rolls it. Either extend `ChoiceGroup` with a scrolling/FlowRow mode or hoist a shared `ChipRow`. |
| A2.3 | `MonitorScreen.kt:349-353` (`WatchCard` outer card) | `SectionCard` candidate |

### A3. Cross-screen duplication worth hoisting (each deletes 2–5 copies)

| # | Pattern | Copies |
|---|---|---|
| A3.1 | Play/shuffle hero action row (64 dp `FilledIconButton` Fab-shape + `CircleButton(Shuffle)`) | `CollectionScreen.kt:365-391`, `ArtistScreen.kt:210-230` |
| A3.2 | Refresh header action (`if (refreshing) CircularProgressIndicator else CircleButton(Refresh)`) | `ChartsScreen.kt:151-163`, `MonitorScreen.kt:138-150`, `StatsScreen.kt:110-124` (+ variants in Home/Discover) |
| A3.3 | "More" menu button (`Box { CircleButton(MoreVert) + DropdownMenu }`) | `LibraryItems.kt:426`, `RemoteItems.kt:156`, `DownloadsScreen.kt:475`, `ShowScreen.kt:288`, `DiscoverScreen.kt:314-331` |
| A3.4 | Radio single-select list rows | `LibraryScreen.kt:465-482` (SortSheet), `ConnectScreen.kt:429-451`, `SettingsScreen.kt:972-1012` (`ChoiceDialog`), `SettingsScreen.kt:927-945` (`StreamingQualityDialog` duplicates `ChoiceDialog`'s body instead of calling it) |
| A3.5 | Scrollbar placement wrapper (`BoxScope.Scrollbar` + `TopEnd` + `bottom = Spacing.xl + LocalBottomBarsInset`) | `LibraryScreen.kt:573-586`, `CollectionScreen.kt:89-97` |
| A3.6 | Server-status `when (status) → icon/tint/text` mapping | `HomeScreen.kt:260-272`, `AppDrawer.kt:167-176` (verbatim) |
| A3.7 | Search field with clear button (`SearchBarDefaults.InputField` + icons) | `SearchScreen.kt:194-228`, `SimilarScreen.kt:165-232` (×2), `PodcastsScreen.kt:295-316` vs `:376-396` (same file!) |
| A3.8 | Podcast browse content (search field + category chips + loading/empty/results) | `PodcastsScreen.kt:270-356` (inline) vs `:369-440` (`FindPodcastDialog`) — extract one `PodcastBrowseContent` |

### A4. Near-misses / style-only

- `LyricsScreen.kt:315-360` (`ModeTabs`) re-implements `PillTabs`' internals (same `ToggleButtonShapes` circle trick) for on-color variants → add a `colors` parameter to `PillTabs` instead.
- `ConnectScreen.kt:410-423` header row ≈ `GroupTitle` + one icon; `ConnectScreen.kt:924-992` (`ClientCertificateOption`) is a hand-built bordered settings row that `GroupedListItem(RowAction.Click, trailingIcon)` could render.
- `SimilarScreen.kt:309-366` "add to playlist" dialog hand-rolls `Row + Icon + Text` playlist rows → `MediaListItem`/`GroupedList`.
- `PodcastsScreen.kt:221-242` subscribed-show row wraps `CoverItem` with a bare `IconButton` (delete) → `CircleButton`/`MediaListItem.trailing`.
- `HomeScreen.kt:135-205` bespoke brand `TopAppBar` — **deliberate**, keep.

### A5. Dead / near-dead shared components

- **`KpiTile`** (`Containers.kt:162`): zero app usage — while StatsScreen reinvents it (A1.4). Adopt it.
- **`HeroAction`** (`Hero.kt:119`): zero usage anywhere. Remove (or adopt).
- `SkeletonBox`/`shimmerBrush` exported but only used inside `LoadingSkeletons.kt` → make private.

---

## B. Animation / motion

Baseline API in this codebase: `MaterialTheme.motionScheme.{default,fast,slow}SpatialSpec<T>()` and `{default,slow}EffectsSpec<T>()` (23 correct usages in 14 files; exemplars: `LibraryItems.kt:192-196`, `LyricsScreen.kt:161-164`, `CoverScheme.kt:48`).

### Violations

| # | Location | Problem | Fix |
|---|---|---|---|
| B1 | `ui/DowntifyApp.kt:338-361` — **all six `NavHost` transitions** (push, pop, predictive pop enter/exit, etc.) | `slideInHorizontally(tween(240, FastOutSlowInEasing)) + fadeIn(tween(220))` — 12 hard-coded tweens, the only tween cluster in navigation | `defaultSpatialSpec()` for slides, `defaultEffectsSpec()` for fades. Predictive back transitions are already defined — just on the wrong spec |
| B2 | `core/designsystem/component/Scrollbar.kt:107-109` | Opacity fade on `tween(FADE_IN_MS/FADE_OUT_MS)` | `defaultEffectsSpec()`; drop the two constants (line 114 `thumbWidth` already correctly uses `fastSpatialSpec`) |
| B3 | `feature/settings/SettingsScreen.kt:822-825` | Section-chevron rotation: spec-less `animateFloatAsState` (framework default spring) — the only spec-less site; all 9 sibling rotation/corner sites pass motionScheme specs | `fastSpatialSpec()` |
| B4 | `SettingsScreen.kt:850` | `AnimatedVisibility(visible = expanded)` with default (tween) transitions; the codebase idiom is `LyricsScreen.kt:159-164` | `expandVertically/shrinkVertically` on `defaultSpatialSpec()` + fades on `defaultEffectsSpec()` |
| B5 | `ui/DowntifyApp.kt:630-633` (queue) and `:649-652` (lyrics) | Overlay slide in/out with framework defaults | `slideInVertically(defaultSpatialSpec())` (+ effects fade) |

### Inconsistencies (same interaction, different motion)

- Expand/collapse exists three ways: motionScheme springs (Lyrics), framework defaults (Settings B4), default-spring slides (queue/lyrics overlays B5). Standardizing B3–B5 collapses this to one idiom.
- `QueueScreen.kt:227` `Modifier.animateItem()` on the default spring → `animateItem(placementSpec = defaultSpatialSpec())`. Low priority.
- `PlayerExpansion.kt:56` has a raw `spring()` fallback default, but `rememberPlayerExpansion()` (lines 130-133) always overwrites it with `defaultSpatialSpec()` — benign; make it mandatory or document it.

### Acceptable exceptions (infinite/indeterminate — judged OK, leave as-is)

Vinyl spin (`NowPlayingScreen.kt:753-756`, coast-to-stop already uses `slowSpatialSpec`), Home sync wave (`HomeScreen.kt:152-170`), skeleton shimmer (`LoadingSkeletons.kt:40-46`), `PlayingBars` equalizer (`Components.kt:129-135`), wavy seek bar (M3 component, state-lambda driven).

Predictive back for the player itself is exemplary: `DowntifyApp.kt:543-551` folds the surface live via `PlayerExpansion.foldBack`, settling on a motionScheme spatial spring — the model B1 should follow.

---

## C. Visual tokens

### C1. Hard-coded colors (24 real hits outside `theme/`)

| # | Location | Issue | Fix |
|---|---|---|---|
| C1.1 | `NowPlayingScreen.kt:789-884` — vinyl turntable Canvas | 5 literal hex (`0xFF0E0E10` disc, `0xFF28282D` rim, `0xFF1A1A1D` spindle, `0xFFD9C7A3` patina) + ~12 Black/White alpha strokes; also a hard-coded platter shadow (771-772) where `colorScheme.scrim` exists | Extract a `VinylPalette` (hues as named tokens in `theme/Color.kt`); shadow from `colorScheme.scrim`. *Judgment call: stylized illustration, not UI chrome — tokenizing is still right so dark/light/AMOLED and future themes render consistently.* |
| C1.2 | `SettingsScreen.kt:1454-1458` — app-icon preview backgrounds | 5 hex; `0xFF1AD05C` duplicates brand primary already in `theme/Color.kt:12` | Named tokens (`IconPreviewClassic`…) — they must mirror launcher assets |
| C1.3 | `Components.kt:182-185` | Spotify/YouTube brand pairs (8 hex) defined in a component file | Relocate to a `Brand` palette object in `theme/` |
| C1.4 | `QrScanner.kt:79,100,104` | `Color.Black` backdrop, `White`/`White.copy(0.8f)` overlay text | `colorScheme.scrim` + `onSurface`/`inverseSurface` |

Verified acceptable (no action): `Color.Black/Transparent` in `BlendMode.DstIn` fade masks (MarqueeText, Player — mask opacity, not color); ~20 alpha overlays derived from theme roles; `ExpandingPlayer` scrim correctly tokenized.

### C2. Typography

- `Containers.kt:172-176` (`KpiTile`): the **only raw `fontSize`** in the codebase — `displayMedium.copy(fontSize = 40.sp)` — off-scale. Promote to a `DowntifyType.kpi` token.
- `LicenseScreen.kt:190`: `bodySmall.copy(fontFamily = FontFamily.Default)` — a family set in a screen (legal text in the system face is defensible; move behind a `DowntifyType.legal` token either way).
- `FontWeight` one-step emphasis overrides (no raw sizes) in Lyrics/Home/Player/PillTabs/Components — consistent idiom, low priority.
- Acceptable: font-choice dialog (`labelFont`) and markdown changelog spans (semantic rich text).

### C3. Shapes (5 bypasses + 1 pattern)

- **Pressed-corner literals, scattered across 6 files with the same intent:** `Player.kt:205` (18/14 dp), `Player.kt:271-272` (22 dp), `NowPlayingScreen.kt:331` (12 dp), `ArtistScreen.kt:218` + `CollectionScreen.kt:376` (16 dp), `LyricsScreen.kt:553` (`PRESSED_CORNER = 24.dp`). → Add one `DowntifyShape.Pressed` token.
- `SettingsScreen.kt:1490,1495`: `RoundedCornerShape(18.dp)`/`(16.dp)` app-icon tiles → `MaterialTheme.shapes.large`.
- `LibraryScreen.kt:206,565`: `PANEL_CORNER = 32.dp` duplicates `DowntifyShape.Hero` value → derive from the token.
- `Components.kt:171`: `RoundedCornerShape(4.dp)` in `SourceBadge` → `MaterialTheme.shapes.extraSmall`.
- `LyricsScreen.kt:589` (`ROUND_PERCENT`) and `Player.kt:610` (`PILL_PERCENT`) duplicate `DowntifyShape.PlayingRow` → reference the token.
- All ~30 `CircleShape` uses are genuinely circular — fine. All morph/animation shapes derive from tokens — fine.

### C4. Spacing (healthy)

1,104 `Spacing.*` references vs 316 raw dp (mostly sizes, which the rule doesn't govern). Only **22 raw padding/`spacedBy` lines** remain; recurring off-grid value is **6.dp** (8 hits: Connect ×2, Downloads ×2, RemoteItems, LibraryItems, Components, Containers) → add `Spacing.xsPlus` (or normalize to 4/8); lone 3/1/10/14 dp one-offs; on-grid-but-untokened 20.dp ×5.

### C5. Icons — clean

Zero `Icons.Default/Filled/Outlined/AutoMirrored/Rounded` or `material.icons` usage anywhere in scope. `DowntifyIcons` used in 32 files (328 references). **No action.**

### C6. System bars & insets (mostly clean)

Edge-to-edge is handled centrally (`MainActivity.kt:90-105`); no per-screen `statusBarColor` mutations. One inconsistency: **two bottom-inset idioms coexist** — `plusBottomBars()` (18 call sites) vs a manual `Spacer(windowInsetsBottomHeight(navigationBars))` list footer in 5 screens (`ChartsScreen.kt:392`, `ArtistScreen.kt:200`, `CollectionScreen.kt:240`, `MonitorScreen.kt:265`, `StatsScreen.kt`) that ignores the mini-player/bar inset. Route the 5 through `plusBottomBars()`.

---

## Proposed fix plan

| Phase | Scope | Risk |
|---|---|---|
| **1. Motion** | B1–B5 + `animateItem` spec | Low — mechanical spec swaps, visually near-identical (springs instead of tweens) |
| **2. Drop-in replacements** | A1.1–A1.9, A2.3, C3 misc tokens (`PANEL_CORNER`, app-icon tiles, `SourceBadge`, percent-pills) | Low–medium — same visuals via the shared component; preview/fit tests (`ConnectScreenFitTest`, `SettingsScreenTest`, `TransportLayoutTest`…) guard them |
| **3. Token extraction** | C1.1–C1.4 (`VinylPalette`, icon-preview palette, `Brand`, QR theming), `DowntifyShape.Pressed`, `Spacing.xsPlus`, `DowntifyType.kpi` + `legal` | Low — additive tokens, then references |
| **4. Shared helpers** | A2.1 banner, A2.2 chip row (extend `ChoiceGroup`), A3.1–A3.8 | Medium — new small components, each replacing 2–5 copies; needs care on behavioral parity (menu contents, dialog semantics) |
| **5. Cleanup & nits** | A4 (PillTabs `colors` param, `GroupedList` rows, playlist dialog), A5 dead code (`HeroAction`, private skeleton helpers), C6 `plusBottomBars()` ×5, dead `animateDpAsState` import in PillTabs | Low |

**Deliberately left alone:** Home's brand header, hero-overlay `TopAppBar`s on Artist/Show/Collection, all infinite/indeterminate effects, `CoverTheme` usage (already consistent), the `ExpandingPlayer` spring fallback (production always overrides).

**Judgment calls for you:**
1. **Charts sort chips → `ChoiceGroup` or a scrollable `ChipRow`?** `ChoiceGroup`'s own doc says it matches Charts' sort chips, but the current row is scrollable; I'd extend `ChoiceGroup` with a scrolling mode.
2. **Vinyl palette** — token into `theme/Color.kt`, or keep inline as named constants next to the drawing code? I lean named tokens in the player file (it's illustration, not chrome).
3. **`HeroAction`** — delete, or is a use planned?
4. **License text font** — keep system face (legal convention) behind a `DowntifyType.legal` token?

**Verification plan (after fixes):** `./gradlew build detekt spotlessCheck`; targeted tests (`ConnectScreenFitTest`, `SettingsScreenTest`, `TransportLayoutTest`, `ExpandingPlayerTest`, `LyricsScreenTest`); preview smoke via `@PhonePreviews`; release build installed on the Pixel per AGENTS.md before calling it done.

**Footnote:** `CLAUDE.md` says previews play in `PreviewPlayer`, but no such symbol exists in the tree (repo-wide grep) — stale doc or planned component; flagging only.
