# The gemstone look: a style guide

This document is the binding spec for gemstone's Metro UI — the Zune HD look the launcher
and its standard apps share. It codifies what the code already does, imports the parts of
Microsoft's own design guidance that serve the look, and states the rules that keep new
screens consistent. Where this document and the code disagree, the code is wrong and this
document wins. Where Microsoft's guidance and gemstone's look disagree, gemstone's look wins:
it is a Zune HD descendant, not a Windows Phone 7 clone, and the differences are deliberate.

The Microsoft sources this guide draws on are listed at the end, with a note on which rules
come from them and which are gemstone's own.

## Principles

Five from Metro, kept as written:

1. **Content, not chrome.** No lines, boxes, gradients or decoration that content can live
   without. Hierarchy comes from typography, white space and brightness, never from borders.
2. **Be fast and fluid.** Every touch reacts immediately, on touch-down, whether or not the
   action finished. Motion tells a story: things arrive from where they came from and leave
   to where they go.
3. **Be authentically digital.** Pixels, not skeuomorphs. No fake leather, stitch, glass or
   paper. The calculator looks like numbers, the phone like a keypad.
4. **Do more with less.** Fierce reduction. A screen does one thing; if a word or a pixel can
   go, it goes.
5. **Win as one.** Every app in the launcher uses the same ramp, the same palette, the same
   rows, the same motion. A user who has seen one screen knows how the next works.

Two from the look's Zune lineage, stated as rules:

6. **Neutrals dominate.** The page is background and ink; the accent is a thin edge, a fill
   or a press highlight, never a field and never the words of a list.
7. **Type is the interface.** The giant header, the menu word, the list row — the words are
   the controls. Size and weight carry the hierarchy; brightness carries state.

## The canvas

- The Zune HD canvas is **272 units wide**; every screen lays out in canvas units
  (`gemUnits`, `GemCanvas`). One unit scales with the screen, so proportions, not dp, are
  the spec. A spacing value is written in units, as a named constant, never as a bare dp.
- A unit is the screen's **narrow side** over 272 (`uprightUnit`), never its width: a turned
  or wide screen keeps the upright sizes and gains room instead of growing everything. The
  apps stay upright (`userPortrait`); only the full-screen picture and video pages turn, and
  the calculator, which follows Windows Phone 8.1's in turning to a scientific layout when
  the phone is sideways (`fullUser`, with its own landscape layout).
- Type and spacing snap to the **unit grid** (multiples of 1 unit; fractions only inside a
  text style's own line box). Sizes that must survive pixel rounding never use odd
  fractions of a unit.
- Content bleeds to the screen edges: no page-level box, card or inset panel except where a
  specific control (menu panel, hold sheet) defines one.

## Color

The palette has four roles and one accent (`GemPalette`, `ui/Theme.kt`):

| Role | Dark | Light | Use |
|---|---|---|---|
| background | `#000000` | `#FFFFFF` | The page. |
| text | `#FFFFFF` | `#000000` | Primary ink, full brightness. |
| dim | `#9A9A9A` | `#6A6A6A` | Secondary ink: a row's second line, timestamps, hints. |
| faint | `#3A3A3A` | `#D0D0D0` | Structure that must be nearly invisible: fade masks, track lines. |
| accent | user-chosen | user-chosen | Edge lines, fills behind initials, the press highlight, the cursor. |

Rules:

- **Text hierarchy is a closed set.** A secondary line takes `dim`; a dimmed state takes
  `TextRoles.Dimmed = 0.6`; a metadata line under a dimmed one takes `TextRoles.Quieter =
  0.4` (the quietest voice: a timestamp under a sender's name, the small line under a menu
  word, a disabled strip label); a picker's unchosen option takes
  `Choice.UnchosenAlpha = 0.6`; greyed-out content takes `TitleTone.Greyed`. **No other
  alpha values.** `copy(alpha = …)` with a literal is a bug; if a new brightness is
  genuinely needed, a role is named and documented here first.
  Two exceptions are part of this spec: `Quieter` is metadata voice, not body copy — it
  composites to about 3.7:1 on the dark page and 2.9:1 on the light, below the contrast
  rule below, and is never used for text that must be read as content; and the song-list
  texture line keeps its one local 0.5 softening (`MusicRows`), a texture rather than
  text. A **motion fade** (a row fading out as it leaves) and **over-media softening**
  (ink or a stand-in over a picture) stay local to the component that owns the media.
- **Accent discipline** (the one-meaning rule): the accent marks exactly one thing per
  screen — the primary affordance: an edge line, a fill behind an initial, the press
  highlight. It never colors a list row's words, never competes with chosen-state
  brightness, and never carries information alone (always with text or a glyph).
- **Accents are the six tokens** in `GemAccents` (magenta, orange, green, blue, purple,
  red), user-chosen, never tinted per-screen. Derived variants (`panelLine`) come from the
  palette wiring, not from ad-hoc `copy()` math.
- **Ink on an accent fill** (`onAccent`) is chosen by contrast against the accent itself,
  never by the theme: whichever neutral (background or text) contrasts harder wins, so the
  same accent carries the same ink in dark and light. With the six accents this is dark ink
  on magenta, orange, green and blue, light ink on purple and red. An initial on a tile and
  a label on the call bar both take this ink.
- **Contrast:** body text must exceed 4.5:1 against its background in **both** themes. The
  dim colors above satisfy this on their backgrounds; anything new is checked in both.
- No black tiles on a dark canvas: a tile that carries content carries a fill (accent, or
  art); a tile with only text is text on background, not a black box.
- Large low-contrast areas: a big title reads low-contrast through the **dim color plus a
  Light weight** (see `Giant`, `Huge`, `BigLight`), never through a new alpha and never
  through accent.

## Type

The ramp is `GemType` (`ui/Theme.kt`) — closed, named, documented. One family: Selawik
(Segoe-metric), five faces, black weight drawn as stroked bold. Sizes are written in sp at
twice the point size they stand for; `TypeRule` maps one point to 4/3 canvas units.
Letters are placed where the face says, to a fraction of a pixel, not on whole pixels
(`unrounded` in `ui/Type.kt`, which every ramp style takes through `onCanvas` or `forField`).

The load-bearing sizes (sp, at 2× point):

| Role | Size | Weight | Notes |
|---|---|---|---|
| Giant | 256 | Light | The giant header; stands 64 units in front of the page. |
| StoreWord | 72 | Light | Marketplace landing word. |
| Huge | 76 | Light | Large artist name over biography. |
| Pivot | 42 | Normal | Section strip names. |
| Big | 40 | Normal | Large body word. |
| Item | 32 | Medium | **The list row's title.** |
| SmallTitle | 32 | Bold | A section's title a size below an item page's title (genre page, picture folder). |
| Label | 24 | Black | A small heaviest label over a control strip (picture viewer). |
| Detail | 22 | Medium | The list row's second line. |
| MenuEntry | 22 | Black | Context menu entries, heaviest. |
| Setting | 28 | Medium | Settings row names. |
| InfoBody | 26 | Medium | Body copy and explanations. |
| Note | 20 | Bold | Small headings, statuses. |

Rules:

- **Never size text outside the ramp.** A screen asks for `GemType.<name>`; it does not
  write `fontSize = …sp`. The one sanctioned exception is the **fit-shrink pattern** for
  display copy that must not overflow (`Huge.copy(fontSize = size.sp)` in the clock and the
  calculator's Giant), where the base style is named and only the size flexes down. The
  phone's number line extends the pattern: `Big` flexed by its length, its weight dropped
  to Light — a named base, size and weight flexing together, nothing else touched.
- **Adding a style:** only when a screen needs a size/weight pair the ramp lacks, the style
  is added to `GemType` with a KDoc naming what it is for, and this document's table grows
  with it. A local `copy()` that survives one screen is a bug.
- **Case:** titles, list rows, buttons and menu entries are **lowercase**; app titles, dates,
  times and AM/PM are **ALL CAPS**; statuses, explanations and toggle labels are **sentence
  case**.
- **Punctuation:** no ellipsis in titles, buttons or row names (waiting lines count their
  dots instead — see `TextRoles`); no end punctuation on titles, buttons or option labels;
  no all-lowercase paragraphs.
- Text never justifies and never centers; flush left, ragged right. Text that does not fit
  clips at the edge (`GemText`), it does not shrink, wrap into a title, or end in an
  ellipsis.

## Layout

- **Page margins:** content insets **8 units** left/right (`gemUnits(8f)`), the value every
  role and list already uses. Page header baseline hangs per the page scaffold (`GemScreen`).
- **Group spacing:** between groups of content **24 units** (`GroupGap`); inside a group the
  list's own gap (`HeadingGap` = 16 at the top of a list). Heading blocks, list metrics and
  strip positions are the named constants in `ui/Components.kt`, `ui/TextRoles.kt` and
  `ui/GemList.kt` — screens consume them, never restate them.
- **Touch targets** (from Microsoft's phone guidance, which Android's 48 dp agrees with):
  minimum **9 mm**, never below **7 mm**; at least **2 mm between targets**; the visual
  element covers **60–100%** of its target. Enlarge the target when the touch is frequent,
  destructive, or near the screen edge. The tap must fire its feedback on touch-down.
- Primary actions live near the **bottom edge** within thumb reach; the keypad, the
  transport controls and the call button follow this rule.
- Never draw an on-screen Back or Close: system back is the navigation; back dismisses menus
  and dialogs, it does not delete text. The one exception is a full-screen media overlay,
  where system chrome is hidden: the picture viewer draws its back in the overlay's corner,
  drawn up and out so the corner cuts its ring.

## Controls

- **List rows** are `GemRow` / `GemList` / `GemGrid`: `Item` title, `Detail` second line,
  brightness-only chosen state. A new screen does not invent a row shape.
- **Buttons:** rectangular, text or glyph, **max two words**, typically a verb; states
  rest/pressed/disabled, no focus state. Wide buttons use `GemWideButton` with the `Strong`
  label. Toolbar actions are round buttons at the **top** of the page (`Toolbar.kt`), at most
  four, never menu rows.
- **Pivot** (`Pivot.kt`): the horizontal section strip. **At most six sections** in a
  hand-authored navigation pivot; a data-driven strip (the marketplace builds its sections
  from live lists) may run longer. Headers are not a task flow; no slider, toggle or map
  inside a pivot; never nest a pivot inside another horizontally scrollable (gesture
  conflict).
- **Pickers:** one value of several → `ChoiceGroup` rows (chosen at full brightness, others
  at `UnchosenAlpha`), inline. Five or fewer options never open a full-screen flyout;
  more than five may. An either-or value is two rows, never one row that flips. Several at
  once → rows with `checked` and the `onOffLine` spoken form. No dialogs for picking.
- **Menus:** the hold menu (`MenuPanel`) is the only context menu; its title `MenuTitle`, its
  entries `MenuEntry`, at most five entries.
- **Progress:** a wait over about two seconds shows progress; content-first progress (more
  content arriving) beats a spinner; an unknown wait counts dots (`Status(busy)`) or shows an
  indeterminate mark; determinate bars for known work. No modal blocking waits.
- **Glyphs** (`GemIcon` / `GlyphMark`): procedural monochrome geometry, one closed set,
  drawn in ink or accent — never multicolored, never a bitmap, never a third-party icon lib.
  A new glyph joins the set with the same stroke logic as its siblings.

## Motion

Durations and curves come from Microsoft's surviving Fluent motion spec; the composition
rules come from the Metro corpus:

- **Entrance:** 167 / 250 / 333 ms on `cubic-bezier(0,0,0,1)` (fast, decisive). Direct exits
  always **167 ms** and always fade out. Bare fade: **83 ms**, linear.
- **Composition:** a page slides in **against the reading order**; shared elements stay put
  during the transition; new content in a container rises from the bottom; refreshes fade,
  they do not slide; add/delete list animations come in matched pairs; edge UI leaves from
  the edge it lives on.
- **Restraint:** the more motion is used, the less it means. One signature move per screen.
  Everything honors the "remove animations" accessibility setting (`LocalAnimationsRemoved`).
- Touch latency is unforgivable: feedback on touch-down, not on action completion.

## The phone app

The dialer is the standard apps' reference for keypad and call UI. This section states the
approved mockup's design; the phone PRs (#199 onward) bring the code to it:

- **Keypad:** rectangular keys from the bottom margin, digits in Light weight with their
  letters dim beside them, "hold for voicemail" under the 1; the typed number runs in the
  fit-shrunk `Big` (Light) with a drawn backspace glyph, and a tappable match line under it
  names who the digits belong to. Targets ≥9 mm with ≥2 mm gaps, press feedback on
  touch-down. Digits and letters take ink, never accent.
- **Tabs:** history / speed dial / keypad / contacts as pivot sections — four, well under
  the six-section limit; lowercase section names.
- **History and speed dial:** one shared row shape — name and detail at the left, the round
  call button at the right; no bold caption line under the strip, and the missed-only
  filter is the history toolbar's one button.
- **Missed-call exception:** on the history screen, and only there, the missed call is
  named in the accent — the attention marker is that screen's one accent use. Everywhere
  else the rule stands: accent never colors the words of a list.
- **Call screen:** the duration draws `Big` in dim (sentence case), not a title; the
  person's name is `Big`-scale ink. In-call keys may form a labelled round-button grid (a
  3×2 grid of round outline buttons with labels — speaker, mute, hold, keypad, add call,
  text reply): the four-icon cap applies to page **toolbars**, not to the call screen's key
  grid.
- **The bottom-edge call bar** is the exception to the toolbar shape: one accent-filled
  rectangle button (the call action) at the bottom edge, with round secondary buttons
  beside it. The accent-filled rectangle is that screen's one accent use; its label and
  everything else on the bar take the `onAccent` ink, never accent.
- **Dual SIM:** a two-option picker is an inline `ChoiceGroup` or an explicit pair of rows —
  never a dialog, never a single row that flips.

## Extending the system

1. New shared text style → `GemType` + a row in this document.
2. New brightness level → a named constant in `TextRoles`/`Choice` + a row here. Never a
   bare alpha.
3. New glyph → `GemIcon` + `Glyphs.kt`, matching sibling stroke logic.
4. New spacing value → a named constant beside its siblings, in units.
5. New control → first check whether `GemRow`, `GemList`, `Form`, `WideButton`, `RoundButton`,
   `MenuPanel`, `SettingRow` or the pivot covers it; extend one of those before adding a new
   component file.
6. Every new screen gets screenshots in both themes (dark and light) before merging.

## Sources

Microsoft guidance used for this guide (archived in `~/repos/Windows-Phone-Design`, public
archive of Microsoft's own design docs):

- **WP7 UI & Interaction Guide v2.0** — touch targets (9 mm / 7 mm / 2 mm / 60%), case and
  punctuation rules, app bar limits (4 icons, 5 menu items), button and control behavior,
  two-word button text.
- **WP8 Design Library (WP8.1 theme resources)** — the named text-style model, accent
  discipline, chrome opacity 0/0.5/1, base margin 12 px (here: 8 units inset).
- **Windows Phone Design System: Codename Metro, 2010** — the five principles, content-not-
  chrome, brightness-only state.
- **UWP App Design Guidelines (2015)** — buttons ≥44 epx, pickers ≤5 inline rule, progress
  after 2 s, 4 px grid spirit, phone bottom-edge command placement.
- **Microsoft Visual Identity Guidelines (2013)** — headline weight (Light), max two text
  colors per grouping, 4.5:1 contrast, no self-tinted core colors, sentence case rules.
- **Zune Brand Guidelines (2008)** — the neutrals-dominant rule, the accent-gradient
  ≤8%-of-space discipline behind the thin-edge accent rule.
- **Fluent motion/color (learn.microsoft.com, current)** — the 167/250/333 ms curves, exit
  + fade, one accent color used sparingly.
- **Jensen Harris's Metro talks** — remove decoration first, glance-and-go, touch latency.

gemstone-specific values (canvas width, unit grid, the ramp's exact sizes, the dim/faint
roles, `Dimmed`/`UnchosenAlpha`, the six accents, the glyph set) are gemstone's own, drawn
from the Zune HD's look and this codebase.
