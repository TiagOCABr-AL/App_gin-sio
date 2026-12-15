# 04 · Design tokens and components (BIGorna → Jetpack Compose, Material 3)

Source of truth: `static/estilo.css` (467 lines; later rules override earlier ones, the
"layout v2" block near the end is what is live), `static/index.html`, `static/entrar.html`,
`static/icone.svg`, `static/manifest.webmanifest`, plus the theme/accent code in `static/app.js`
(lines ~1030-1060 settings, ~1200-1260 swipe, ~136 record banner, ~351 rest bar) and the mockups
in `/mnt/project-files/treinos/` (maqueta2-escuro-1, maqueta2-claro-1, cantos-treino, cantos-rotinas,
barra-fixa, recorde-nota-escuro, supersets-cores).

Design direction (comment at the top of the CSS, in Portuguese, paraphrased):
*product* = personal home-dumbbell workout log used on the phone between sets; *character* = firm,
analogue, gritty; *world* = home gym corner: rubber mat, iron plates, chalk, a paper log book;
*key moments* = the set sheet (big numbers on ruled lines, a done set "stamped" orange) and the per-exercise
chart (orange line, record in gold); *signature* = exercises numbered like a notebook (01, 02…) and the
orange iron-plate/anvil logo; *colours* = neutral rubber/paper; signal orange = action, selection and set done;
gold = records only. Typeface choice "Industrial" (2026-12-09).

All CSS `px` map 1:1 to Compose `dp` (text: `sp`). Mobile layout (< 900 px wide) is the reference;
the ≥ 900 px desktop sidebar layout is noted only where relevant.

---

## 1. Colour

### 1.1 Palette (CSS custom properties, `light-dark(light, dark)`)

| CSS var | Light | Dark | Use |
|---|---|---|---|
| `--bg` | `#F6F3EE` | `#121110` | Screen background (warm paper / rubber black), sticky workout header, bottom nav background, theme-color |
| `--sup` | `#FFFFFF` | `#1B1A18` | Surface: cards (`.cartao`), routine list, inputs (`.entrada`), focused set field, bottom sheet (`.caixa`), mini-player, popovers, active desktop nav item |
| `--sup2` | `#EBE6DE` | `#262422` | Secondary surface: set input fields (`.campo` resting bg), segmented-tabs track, hover/pressed rows, `.bolinha` squares, zero bars in weekly chart, temp-password box |
| `--ink` | `#1B1916` | `#F1EDE6` | Primary text; selected segmented tab background (with `--bg` text); "today" ring in calendar |
| `--sub` | `#67625A` | `#A39D94` | Secondary text: meta lines, labels, column headers, inactive nav, gear icon, "previous" column, ••• |
| `--neutro` | `#C9C2B7` | `#4A4642` | Neutral strokes: set-number circle border, check circle border & tick, chart bars, dashed superset separator, card hover border |
| `--linha` | `rgba(27,25,22,.10)` → `#1A1B1916` | `rgba(241,237,230,.09)` → `#17F1EDE6` | Hairlines: all 1 px dividers & card borders, nav top border |
| `--acc` | `#C63F0B` | `#FF6A2B` | Accent / signal orange: primary buttons, done-set fills, title underline bar, exercise number "01", active nav icon, focus ring/borders, links, rest progress bar, live dot |
| `--acc-ink` | `#FFFFFF` | `#1A0C05` | Content on `--acc` (button text, numbers in done circles, tick) |
| `--acc-f` | `#F8E4D9` | `#2C1A10` | Accent tint: active nav pill, selected list row, `.dica` suggestion box bg |
| `--ouro` | `#F2B705` | `#F2B705` | Gold (both themes): record banner border/icon disc, "PR" chip bg, pinned-note left bar & 12 % tint |
| `--ouro-t` | `#8A6400` | `#F2B705` | Gold as text/stroke on page background (pin icon in notes) |
| `--perigo` | `#B3261E` | `#FF7B72` | Danger text (delete buttons "Apagar", login errors) |
| `--ss0` | `#0F7D78` | `#3CC9C0` | Superset A (teal) |
| `--ss1` | `#6D3FC4` | `#A887F0` | Superset B (violet) |
| `--ss2` | `#1D5FD1` | `#6C9FF5` | Superset C (blue) |
| `--ss3` | `#2F7A2A` | `#6CCB5F` | Superset D (green) |
| `--ss4` | `#B0236A` | `#F27AB7` | Superset E (magenta) |
| `--ss5` | `#8A6400` | `#E0B234` | Superset F (mustard) |

Superset colour index = `(letter - 'A') % 6`.

Legacy aliases used by app.js (map to the above, no new colours): `--azul`=acc, `--azul-f`=acc-f,
`--verm`=ouro-t, `--verm-f`=ouro, `--ok`=acc.

**Theme-independent fixed colours** (always "dark chrome", even in light theme):

| Where | Value |
|---|---|
| Rest-timer bar (`.descanso`) bg / text / top border | `#1B1A18` / `#F1EDE6` / `rgba(241,237,230,.09)` |
| Rest-timer buttons bg+border | `#262422` |
| Toast (`.aviso`) | bg `#1B1A18`, text `#F1EDE6`, border `rgba(241,237,230,.09)` |
| Record banner (`.recorde-ban`) | bg `#1B1A18`, text `#F1EDE6`, borders `--ouro`, icon stroke `#1B1916` |
| "PR" chip text | `#1B1916` on `--ouro` |
| Modal scrim | `rgba(10,9,8,.60)` → `#990A0908` |
| Shadows | black at .18–.35 alpha (see §4.6) |

**Derived colours (computed with `color-mix`, here resolved for the default orange):**

| Token (suggested name) | Formula | Light | Dark |
|---|---|---|---|
| `startBtnBg` (routine "Começar") | acc 20 % + sup | `#F4D9CE` | `#492A1C` |
| `startBtnBorder` | acc @ 55 % alpha | `#8CC63F0B` | `#8CFF6A2B` |
| `startBtnText` | acc 85 % + ink | `#AC390D` | `#FD7E47` |
| `primaryPressed` (hover) | acc 88 % + ink | `#B13A0C` | `#FD7A41` |
| `miniPlayerBorder` | acc 45 % + linha | ≈ acc @ 50 % alpha | ≈ acc @ 50 % alpha |
| `placeholderInk` (pending set values) | ink @ 62 % alpha | `#9E1B1916` | `#9EF1EDE6` |
| `pinnedNoteBg` | ouro @ 12 % alpha over surface | `#1FF2B705` (≈`#F6ECD2` on bg) | `#1FF2B705` (≈`#2D250F` on bg) |

### 1.2 Theme selection

- Settings → **Tema**: segmented control with three options `auto` ("Automático", default),
  `claro` (light), `escuro` (dark). Stored in user settings (`DEF.tema`), synced to server
  (`PUT definicoes/geral`) and localStorage. `auto` follows the system (`prefers-color-scheme`).
  Compose: `val dark = when (tema) { "claro" -> false; "escuro" -> true; else -> isSystemInDarkTheme() }`.
- Settings → **Cor de destaque** (accent colour): user can override `--acc`. Presets (circles 44 dp):
  `''` Laranja (default, theme-dependent `#C63F0B`/`#FF6A2B`), `#D7263D` Vermelho, `#D6336C` Rosa,
  `#7B4FD6` Roxo, `#2563EB` Azul, `#0E9F9A` Turquesa, `#2F9E44` Verde, `#C98A00` Mostarda, plus a
  free colour picker (circle with a conic rainbow gradient `#d7263d,#c98a00,#2f9e44,#0e9f9a,#2563eb,#7b4fd6,#d6336c`).
  With a custom colour C (same value in both themes):
  - `acc = C`
  - `accF = mix(C 16 %, bg)` (per theme)
  - `accInk = if (luma(C) > 0.6) #1B1916 else #FFFFFF` where `luma = (0.299 R + 0.587 G + 0.114 B)/255`.
  Everything derived from acc (table above) recomputes. Selected swatch: 3 dp outline in `ink`, 2 dp offset;
  swatch border 2 dp `linha`.
- System bars: status/nav bar colour = `bg` (`#F6F3EE` light, `#121110` dark); manifest
  `theme_color` and `background_color` = `#121110` (splash background).

### 1.3 Material 3 `ColorScheme` mapping

```kotlin
// Light
primary = acc (#C63F0B), onPrimary = accInk (#FFFFFF),
primaryContainer = accF (#F8E4D9), onPrimaryContainer = startBtnText (#AC390D),
secondary = sub (#67625A), onSecondary = #FFFFFF,
tertiary = ouro (#F2B705), onTertiary = #1B1916, tertiaryContainer = pinnedNoteBg,
background = bg (#F6F3EE), onBackground = ink (#1B1916),
surface = bg (#F6F3EE), onSurface = ink,
surfaceContainerLowest = sup (#FFFFFF), surfaceContainerLow = sup, surfaceContainer = sup,
surfaceContainerHigh = sup2 (#EBE6DE), surfaceContainerHighest = sup2,
surfaceVariant = sup2, onSurfaceVariant = sub (#67625A),
outline = neutro (#C9C2B7), outlineVariant = linha (#1A1B1916),
error = perigo (#B3261E), onError = #FFFFFF,
inverseSurface = #1B1A18, inverseOnSurface = #F1EDE6, inversePrimary = #FF6A2B,
scrim = #0A0908 (use alpha .6)
// Dark
primary = #FF6A2B, onPrimary = #1A0C05, primaryContainer = #2C1A10, onPrimaryContainer = #FD7E47,
secondary = #A39D94, onSecondary = #121110,
tertiary = #F2B705, onTertiary = #1B1916,
background = #121110, onBackground = #F1EDE6, surface = #121110, onSurface = #F1EDE6,
surfaceContainerLowest..Container = #1B1A18, surfaceContainerHigh/Highest = #262422,
surfaceVariant = #262422, onSurfaceVariant = #A39D94,
outline = #4A4642, outlineVariant = #17F1EDE6,
error = #FF7B72, onError = #121110,
inverseSurface = #1B1A18, inverseOnSurface = #F1EDE6, inversePrimary = #C63F0B
```
Keep a separate `BigornaColors` data class (via `CompositionLocal`) for tokens M3 has no slot for:
`sup, sup2, sub, neutro, linha, acc, accInk, accF, ouro, ouroT, perigo, ss[0..5], startBtnBg/Border/Text,
placeholderInk, chromeDark (#1B1A18), chromeDark2 (#262422), chromeInk (#F1EDE6)`.
Disable M3 tonal elevation (surfaces must be the exact hexes above): use `tonalElevation = 0.dp` everywhere.

---

## 2. Typography

### 2.1 Families and files (`static/fonts/`)

| File | Family | Weight | Size |
|---|---|---|---|
| `chakra-petch-600.woff2` | Chakra Petch | 600 SemiBold | 9 968 B |
| `chakra-petch-700.woff2` | Chakra Petch | 700 Bold | 9 900 B |
| `ibm-plex-sans-400.woff2` | IBM Plex Sans | 400 | 22 588 B |
| `ibm-plex-sans-500.woff2` | IBM Plex Sans | 500 | 24 184 B |
| `ibm-plex-sans-600.woff2` | IBM Plex Sans | 600 | 24 252 B |
| `ibm-plex-mono-400.woff2` | IBM Plex Mono | 400 | 14 648 B |
| `ibm-plex-mono-500.woff2` | IBM Plex Mono | 500 | 14 904 B |
| `archivo.woff2` | Archivo (variable: wght 100–900, wdth 62–125 %) | var | 90 104 B |
| `OFL.txt` | Licence file | | 14 461 B |

Licences (all in `OFL.txt`): **SIL Open Font License 1.1** for all four families —
Chakra Petch © 2018 The Chakra Petch Project Authors; IBM Plex Sans/Mono © 2019 IBM Corp.;
Archivo © 2020 The Archivo Project Authors (Omnibus-Type). Bundling in an APK is allowed; ship
`OFL.txt` (e.g. in `assets/licenses/` or an "About / licences" screen).

The woff2 files are web subsets (small sizes suggest Latin subset). Android `res/font` needs TTF/OTF:
convert (e.g. `fonttools ttLib.woff2 decompress`) or, better, download the full TTFs from Google Fonts
(same OFL), which also guarantees all Portuguese glyphs (ç, ã, õ, é, …). Suggested resource names:
`chakra_petch_semibold.ttf`, `chakra_petch_bold.ttf`, `ibm_plex_sans_regular/medium/semibold.ttf`,
`ibm_plex_mono_regular/medium.ttf`, `archivo_variable.ttf` (or a static Archivo SemiBold *Expanded*
instance, since only `600 @ wdth 125 %` is used).

Roles:
- **Chakra Petch** (`--d`, display): all h1/h2/h3, routine/exercise titles, workout name, big stats in Progress.
  ALWAYS uppercase.
- **IBM Plex Sans** (`--s`): body text, buttons, labels, nav labels. Base 16/24 (line-height 1.5).
- **IBM Plex Mono** (`--m`): every number and data value (timers, kg, reps, set numbers, "01",
  column headers, dates in history month headers, chart labels, rest-bar buttons). Body has
  `font-variant-numeric: tabular-nums` → in Compose use `fontFeatureSettings = "tnum"` on Plex Sans numbers.
- **Archivo** (`--logo`): only the wordmark "BIGorna" in the desktop sidebar (600, width 125 %, 22 px,
  letter-spacing −0.01 em). On the login screen the wordmark is an h1 (Chakra Petch) with `.nome-app`.

Letter-spacing conversion: CSS `em` → Compose `em` directly (`0.04.em`).

### 2.2 Text roles

| Role (where) | Family / weight | Size / line-height | Tracking | Case | Colour |
|---|---|---|---|---|---|
| Screen title h1 in `.topo` (TREINO, ROTINAS…) | Chakra Petch 700 | clamp(34, 9.5vw, 50) → **38 sp** on 400 dp phone; line 1.1 | 0.03 em | UPPER | ink |
| Generic h1 (other screens) | Chakra Petch 700 | clamp(30, 8vw, 44) → 32 sp | 0.03 em | UPPER | ink |
| Section header h2 (`.secao`, sheet titles) | Chakra Petch 600 | 22 / 1.1 | 0.04 em | UPPER | ink |
| h3 (exercise name in sheet, card titles) | Chakra Petch 600 | 18 / 1.1 | 0.04 em | UPPER | ink |
| Card h3 (`.cartao h3`, history entries "PEITO TESTE") | Chakra Petch 600 | 17 | 0.03 em | UPPER | ink |
| h3 inside sheet (`.caixa h3`) | Chakra Petch 600 | 16 | 0.04 em | UPPER | ink |
| Live workout name (`.nome-treino`, editable) | Chakra Petch 700 | clamp(24, 7vw, 34) → 28 sp; line 1.15 | 0.03 em | UPPER | ink |
| Sticky header name (`.cabeca-treino .nome`) | Chakra Petch 600 | 18 / 1.2 | 0.03 em | UPPER | ink |
| "EM CURSO" live label | Plex Mono 500 | 12 | 0.08 em | UPPER | sub (dot acc) |
| Big stats Progress (`.numeros b`) | Chakra Petch 600 | clamp(28, 7.5vw, 42) → 30 sp; line 1.1 | 0 | – | ink |
| Live summary numbers (`.resumo-vivo b`) | Plex Mono 500 | 22 / 1.2 | 0 | – | ink; unit `small` 0.55 em sub 500 |
| Workout clock (`.relogio`, header) | Plex Mono 500 | 22 (so-relogio) / 18 | 0 | – | sub |
| Body | Plex Sans 400 | 16 / 24 | 0 | sentence | ink |
| Routine row name (`.rot-linha .info b`) | Plex Sans 600 | 17 / 1.3 | 0 | as typed | ink |
| Meta / secondary (`.meta`) | Plex Sans 400 | 14 / 21 | 0 | – | sub; inline `b` = Plex Mono 500 13 ink |
| Small labels (`.numeros span`, `.resumo-vivo`) | Plex Sans 400 | 13 | 0 | – | sub |
| Field label (`.rotulo`) | Plex Sans 400 | 14 | 0 | – | sub; margin 16 top / 8 bottom |
| Button | Plex Sans 600 | 16 (inherits) ; big CTA 17 | 0 | sentence | per variant |
| Bottom-nav label | Plex Sans 400 → active **700** | 11 | 0 | sentence | sub → active ink |
| Exercise number "01" (`.tit::before`) | Plex Mono 500 | 12 / 1 | 0 | – | acc; 2-digit zero-padded |
| Superset tag "· Superset A" | Plex Mono 500 | 12 / 1 | 0 | – | superset colour ("· " in sub) |
| Set table header (Série, Anterior, kg, Reps) | Plex Mono 400 | 11 | 0 | as is | sub |
| Set number in circle | Plex Mono 500 | 14 | 0 | – | ink |
| "Anterior" previous value (`15 kg × 10`) | Plex Mono 400 | 12 | 0 | – | sub |
| Set input value (`.campo`) | Plex Mono 500 | 18 | 0 | – | ink; placeholder ink@62 % 500 |
| "PR" chip | Plex Mono 500 | 10 / 16 | 0 | UPPER | #1B1916 on ouro |
| History month header (`.mes`) | Plex Mono 400 | 13 | 0 | – | sub |
| Chart axis/labels, week labels | Plex Mono 400 | 10–11 | 0 | – | sub |
| Rest timer value | Plex Mono 500 | 22 | 0 | – | #F1EDE6 |
| Rest buttons (−15 / +15 / Saltar) | Plex Mono 500 | 16 | 0 | – | #F1EDE6 |
| Records grid value (`.recs b`) | Plex Mono 500 | clamp(16, 4.4vw, 22) → 18 | −0.02 em | – | ink |
| Record banner kicker "NOVO RECORDE" | inherits (Plex Sans) 700 | 11 | 0.08 em | UPPER | ouro |
| Record banner title | Plex Sans 600 (b) | 16 | 0 | – | #F1EDE6 |
| Segmented tabs | Plex Sans 400 → on 500 | 14 | 0 | – | sub → on: bg on ink |
| Toast | Plex Sans 400 | 15 | 0 | – | #F1EDE6 |
| Logo wordmark | Archivo 600 wdth 125 % (sidebar) / Chakra Petch (login h1) | 22 | −0.01 em | "BIG" + "orna" | see §5.17 |

Note the mockup `supersets-cores.png` shows an older mixed-case exercise title; the current
CSS/mockups (`maqueta2-*`, `recorde-nota-escuro`) use UPPERCASE Chakra Petch. Use uppercase.

### 2.3 Compose `Typography`

```kotlin
val Chakra = FontFamily(Font(R.font.chakra_petch_semibold, FontWeight.SemiBold), Font(R.font.chakra_petch_bold, FontWeight.Bold))
val PlexSans = FontFamily(Font(R.font.ibm_plex_sans_regular, FontWeight.Normal), Font(R.font.ibm_plex_sans_medium, FontWeight.Medium), Font(R.font.ibm_plex_sans_semibold, FontWeight.SemiBold), /* 700 used on active tab: add Bold TTF or let synthesis bold 600 */)
val PlexMono = FontFamily(Font(R.font.ibm_plex_mono_regular, FontWeight.Normal), Font(R.font.ibm_plex_mono_medium, FontWeight.Medium))
val Archivo = FontFamily(Font(R.font.archivo_variable, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600), FontVariation.width(125f))))

Typography(
  displayLarge  = TextStyle(Chakra, Bold, 38.sp, lineHeight = 42.sp, letterSpacing = 0.03.em), // .topo h1 (uppercase in composable)
  displayMedium = TextStyle(Chakra, Bold, 28.sp, lineHeight = 32.sp, letterSpacing = 0.03.em), // workout name
  displaySmall  = TextStyle(Chakra, SemiBold, 30.sp, lineHeight = 33.sp),                       // Progress big stats
  headlineSmall = TextStyle(Chakra, SemiBold, 22.sp, lineHeight = 24.sp, letterSpacing = 0.04.em), // h2
  titleLarge    = TextStyle(Chakra, SemiBold, 18.sp, lineHeight = 20.sp, letterSpacing = 0.04.em), // h3 / exercise
  titleMedium   = TextStyle(Chakra, SemiBold, 17.sp, lineHeight = 19.sp, letterSpacing = 0.03.em), // card h3
  titleSmall    = TextStyle(PlexSans, SemiBold, 17.sp, lineHeight = 22.sp),                       // routine row name
  bodyLarge     = TextStyle(PlexSans, Normal, 16.sp, lineHeight = 24.sp),
  bodyMedium    = TextStyle(PlexSans, Normal, 14.sp, lineHeight = 21.sp),                         // meta
  bodySmall     = TextStyle(PlexSans, Normal, 13.sp, lineHeight = 19.sp),
  labelLarge    = TextStyle(PlexSans, SemiBold, 16.sp, lineHeight = 20.sp),                       // buttons
  labelMedium   = TextStyle(PlexSans, Normal, 14.sp, lineHeight = 18.sp),                         // tabs, field labels
  labelSmall    = TextStyle(PlexSans, Normal, 11.sp, lineHeight = 14.sp),                         // nav labels
)
// Extra mono styles (CompositionLocal "BigornaType"):
monoTimer   = TextStyle(PlexMono, Medium, 22.sp)   // clocks, rest timer, live numbers
monoInput   = TextStyle(PlexMono, Medium, 18.sp)   // set fields
monoSetNum  = TextStyle(PlexMono, Medium, 14.sp)
monoMeta    = TextStyle(PlexMono, Medium, 13.sp)
monoPrev    = TextStyle(PlexMono, Normal, 12.sp)
monoKicker  = TextStyle(PlexMono, Medium, 12.sp, lineHeight = 12.sp)  // "01", superset tag, EM CURSO (+0.08em, uppercase)
monoHeader  = TextStyle(PlexMono, Normal, 11.sp)
monoChip    = TextStyle(PlexMono, Medium, 10.sp, lineHeight = 16.sp)
```
Uppercase is applied in code (`text.uppercase(Locale("pt","PT"))`) for all Chakra styles.
Set `platformStyle = PlatformTextStyle(includeFontPadding = false)` for exact line heights.
Decimal comma: mono font makes "10,5" look gappy; the web wraps the comma in `.vg{margin:0 -.18em}`
→ in Compose either render with an `AnnotatedString` + negative `letterSpacing` (−0.18 em) on the
comma and its neighbours, or accept the gap.

---

## 3. Spacing, sizes, layout

- Base grid 4 dp. Scale used: **2, 4, 6, 8, 10, 12, 14, 16, 20, 24, 28, 32, 40, 48** (56/64 for bars).
- Screen padding: top 24, horizontal **16** (respect safe-area), bottom 150 + insets (to clear nav + mini-player).
  Max content width 880 (tablet: centre it). Desktop: 40/48 padding, sidebar 240.
- `.topo` (screen header block) margin-bottom 32; subtitle `p` margin-top 8, colour sub.
- Sections (`.secao`): margin 40 top / 16 bottom; top-level sections additionally 48 top + 24 padding-top +
  1 dp `linha` divider above (except first).
- Card (`.cartao`): padding 20, margin-bottom 16, gap 16 in grids.
- Exercise block (`.ex`): padding 28 top / 12 bottom, 1 dp `linha` top border, margin-top 24.
- Touch targets ≥ 44 dp (buttons 44, CTA 48/56, check 40 inside 44 row, nav 56).
- Breakpoints: < 520 compact (routine row stacks, chart labels thinned), 620 modal becomes centred dialog,
  900 sidebar nav. A phone app only needs compact; tablets may use the 620+ dialog variant.

---

## 4. Shapes, borders, background, shadows

### 4.1 Corners ("layout v2: cantos quase retos")
A global override sets **2 dp radius on everything** except: set-number circles, check circles,
colour swatches, calendar days (all **CircleShape**), the bottom sheet (`.caixa`, **14 dp top corners**,
14 all round in dialog mode) and SVG icons. The mockup `cantos-*` compared "Atual" (rounded),
"A · Quadrado total" (0) and "B · Quase quadrado" (2 px) — **B (2 dp) is the chosen, live one**.
Pills: the active nav indicator is a full pill (radius 999) — it is applied to an svg so the 2 px rule
doesn't hit it. Live dots (8 dp) are circles. Record-banner icon disc is a circle.

```kotlin
Shapes(extraSmall = RoundedCornerShape(2.dp), small = RoundedCornerShape(2.dp), medium = RoundedCornerShape(2.dp),
       large = RoundedCornerShape(2.dp), extraLarge = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))
```

### 4.2 Borders
- Hairline: **1 dp `linha`** for card borders, dividers, table rows, nav top border, sheet border.
- Circles (set number, check): **1.5 dp `neutro`**; warm-up set (`A`) circle **dashed** 1.5 dp, text sub.
- Focus: 2 dp `acc` outline, 2 dp offset (keyboard focus); inputs on focus: 1 dp border `acc`.
- Accent left bars: **3 dp** (superset blocks, `.dica`, pinned note, disk warning in gold); record banner
  4 dp left + 1 dp all round in `ouro`.
- Superset linked exercises: separator between them is **1 dp dashed `neutro`** instead of solid.

### 4.3 Title underline bar
Every main screen title (`.topo h1::after`): a block **44 × 5 dp, colour `acc`, 10 dp below the title text**,
sharp corners (2 dp). Compose: `Box(Modifier.padding(top = 10.dp).size(44.dp, 5.dp).background(acc))`.

### 4.4 Grain background texture
`body` background = `bg` colour + a tiled 160 × 160 SVG noise, `background-attachment: fixed` (doesn't scroll):
`feTurbulence type=fractalNoise baseFrequency=.9 numOctaves=3 stitchTiles=stitch` →
`feColorMatrix` making each pixel mid-grey (0.5, 0.5, 0.5) with **alpha = 0.14 × noise alpha**
(so ≈ 0–14 % grey speckle, roughly 7 % average). Same tile in both themes (grey lightens the dark bg and
darkens the light bg slightly). It's visible as a fine paper/rubber grain in the mockups.

Compose proposal (pick one):
1. **Bitmap tile (recommended, cheapest, matches exactly):** pre-render a 160 × 160 px (or 256 × 256)
   PNG of that noise (export the SVG in a browser or generate with a script: per-pixel grey 128 with
   alpha = rand fractal × 0.14 × 255), put it in `res/drawable-nodpi/grain.png`, and draw it behind content:
   `Modifier.drawBehind { drawRect(bg); drawRect(ShaderBrush(ImageShader(grain, TileMode.Repeated, TileMode.Repeated))) }`
   on the root `Scaffold` (non-scrolling layer → "fixed").
2. **Procedural:** on API 33+ an AGSL `RuntimeShader` with a hash/value-noise function, alpha 0.07 avg,
   wrapped in `ShaderBrush`; fall back to option 1 below API 33.
Apply only to the page background (`bg`), not to cards/surfaces (they are flat `sup`).

### 4.5 Dividers in stat rows
`.resumo-vivo`, `.numeros`: items separated by **1 dp vertical `linha` line**, 12 dp horizontal padding,
first item no left padding/line.

### 4.6 Shadows (sparse; app is mostly flat)
| Element | CSS | Compose |
|---|---|---|
| Mini-player "treino em curso" | `0 6 20 rgba(0,0,0,.22)` | `shadow(10.dp, RectangleShape(2dp), ambient/spot = Black.copy(.22f))` |
| Bottom sheet | `0 -8 30 rgba(0,0,0,.25)` | top shadow ~12 dp elevation |
| Set-type popover | `0 10 30 rgba(0,0,0,.3)` | ~12 dp |
| Record banner | `0 10 30 rgba(0,0,0,.35)` | ~14 dp |
| Dragged routine row | `0 8 24 rgba(0,0,0,.18)`, radius 10 | ~10 dp while dragging |
No shadows on cards, buttons, nav.

---

## 5. Components

### 5.1 Bottom navigation bar (`.nav`, mobile)
- Fixed bottom, full width, bg `bg` (opaque, no grain needed), **1 dp `linha` top border**, + bottom inset.
- 5 equal columns, each min height **56 dp**, padding 8 top / 4 bottom, gap 4 between icon and label.
- Icon 22 × 22 dp, `fill = sub`; label 11 sp Plex Sans, `sub`.
- **Active:** icon sits in a **pill** = icon box padded 3 dp vertical × 16 dp horizontal → pill **54 × 28 dp**,
  radius full, bg `accF`; icon tinted `acc`; label `ink`, **weight 700**. Pill bg transitions 200 ms.
  (Desktop/old variant used a 24 × 2 acc bar on top; mobile now hides it.)
- Order & icons (custom 24-viewbox filled paths in index.html):

| Tab | Label | Original icon (description) | Material Symbols equivalent |
|---|---|---|---|
| treino | Treino | Dumbbell drawn with rectangles (two plates each side + bar) | `fitness_center` |
| rotinas | Rotinas | 4 left-aligned bars of decreasing length (list/notes) | `notes` (or `subject`) |
| historico | Histórico | Circular arrow clock (history) | `history` |
| progresso | Progresso | Baseline + 3 vertical bars | `bar_chart` (or `monitoring`) |
| exercicios | Exercícios | 3 thick bars, last shorter | `segment` / `view_headline` (or `format_list_bulleted`) |

  Better fidelity: copy the five `<path d=…>` from index.html into `ImageVector`s (they're simple 24×24
  fills) — recommended, since `rotinas`/`exercicios` have no exact Material match.
- Use a custom Row instead of M3 `NavigationBar` (M3 indicator is 64 × 32 with 16 radius; can be
  customised via `NavigationBarItemDefaults.colors(indicatorColor = accF)` but the size differs slightly).

### 5.2 Screen header (`.topo`) with gear
- Title h1 (§2.2) + orange bar (§4.3) + optional subtitle `p` (sub, 16 sp, 8 dp top) e.g. "5 rotinas, sem limite".
- On main sections (Treino, Rotinas, Histórico, Progresso, Exercícios) a **settings gear** sits top-right:
  48 × 48 touch area, icon **26 dp**, colour `sub`, offset −6 dp top / −12 dp right. Icon = Material
  "settings" path (the web literally uses the Material `settings` glyph) → `Icons.Filled.Settings`.
  Header reserves 44 dp right padding for it.
- Buttons row under header (Rotinas: "Ordenar" text button + "Nova rotina" primary), gap 8.

### 5.3 Buttons (`.btn`)
Base: min height **44 dp**, horizontal padding 16, radius 2, border 1 dp `linha`, bg `sup`, text ink
Plex Sans 600 16 sp, icon gap 8, no wrap. Press: scale **0.98** (100 ms, `--curva`), bg → `sup2`.
Disabled: alpha 0.5.

| Variant | Bg | Border | Text | Notes |
|---|---|---|---|---|
| Secondary (default `.btn`) | sup | linha | ink | |
| Primary `.pri` / `.ok` | acc | acc | accInk | pressed bg = primaryPressed |
| Text / ghost `.lig` | transparent | transparent | ink (or sub) | padding 12, pressed bg sup2 |
| Danger `.perigo` | (inherits) | | perigo | usually `.lig` |
| Full width `.larga` | | | | fillMaxWidth |
| Hero CTA (`.topo + .btn.pri.larga`, "Começar treino vazio") | acc | | accInk | height **56**, 17 sp |
| Routine "Começar" | startBtnBg | 1 dp startBtnBorder | startBtnText | full width, height **48**, 16 sp |
| Grid-card primary (`.grelha .btn.pri`) | accF | transparent | acc 78 % + ink (`#A0370D` / `#FC8754`) | |
| "+ Adicionar série" (`.ex > .btn.lig.larga`) | none | none | sub 500 | left aligned, 4 dp padding; pressed → acc text |
| Rest bar buttons | #262422 | #262422 | #F1EDE6 Plex Mono 500 | height 40, padding 12 |

Compose: build one `BigornaButton(variant)` on top of `Button`/`Surface` with `RoundedCornerShape(2.dp)`,
`contentPadding = PaddingValues(horizontal = 16.dp)`, `defaultMinSize(minHeight = 44.dp)`, no elevation,
and an `interactionSource`-driven `graphicsLayer { scale }`.

### 5.4 Routine list (`.lista-rot` / `.rot-linha`)
- Container: one card, bg `sup`, 1 dp `linha` border, radius 2, clip; rows separated by 1 dp `linha`.
- Row padding 16 top/bottom, 16 right, 20 left (compact: 16 all). Layout = grid `[1fr, auto]`,
  gap 12 vertical / 8 horizontal:
  - Row 1 col 1: name (Plex Sans 600 17 sp, line 1.3, ink) + meta line 4 dp below
    ("6 exercícios · Peito, Ombros, Bíceps", 14 sp sub, single line ellipsis).
  - Row 1 col 2: **••• button** (text "•••", 18 sp, sub, 44 × 44, offset −8 top/right).
  - Row 2 spanning: **"Começar"** button, full width, 48 dp, startBtn colours.
- A superset routine card gets a 3 dp left border in its superset colour.
- "Ordenar" mode: rows padding 10/12/10/8, a **drag handle** (6-dot grip, 40 × 44, icon 22 sub;
  Material `drag_indicator`) at start; dragged row lifts (bg `bg`, radius 10, shadow §4.6, handle acc).

### 5.5 ••• menus
- Trigger: text glyph "•••" in a ghost button (44 × 44, 18 sp, sub). Material: `Icons.Filled.MoreHoriz`
  (`more_horiz`) at 22–24 dp in `sub`.
- Action: opens the **options bottom sheet** (`opcoes()`): h2 title, then a vertical stack (gap 12, margin-top 32)
  of full-width centered secondary buttons, destructive ones with `perigo` text, last "Cancelar" ghost button.
- Set-type quick popover (tap a set number): anchored floating card, bg sup, 1 dp linha, shadow, padding 6,
  min width 200; items 42 dp tall, Plex Sans 500 15, leading mini circle 26 dp (12 sp) showing 1/A/F/D;
  selected/pressed row bg sup2; last "more options" item has a 1 dp linha top border, 14 sp sub.
  Enters with 180 ms ease-out (translateY 12 → 0, scale .98 → 1, fade). Compose: `DropdownMenu` restyled
  or a `Popup`.

### 5.6 Live workout screen
- **Sticky header** (`.cabeca-treino.so-relogio`): bg `bg`, 1 dp linha bottom, padding 12 × 16, items:
  live dot (8 dp circle acc) + "EM CURSO" (mono 12, +0.08 em, upper, sub) left;
  clock `15:54:00` (mono 500 22, sub); **Terminar** primary button right.
- Below: editable workout name (§2.2 `nome-treino`; focus shows 1 dp dashed acc underline).
- **Live summary** row (`.resumo-vivo`): 3 columns "1204,3 kg / volume", "3 / séries feitas", "6 / exercícios",
  numbers mono 500 22 ink (unit 0.55 em sub), label 13 sp sub, vertical 1 dp linha separators.
- **Exercise block** (`.ex`): top divider, then header row: `01` (mono 12 acc) [+ " · Superset A" in ss colour],
  title (h3 uppercase Chakra 18), meta "Descanso 1:30" / "Sem descanso: segue para o próximo" (14 sub),
  ••• at right. Optional pinned note (§5.11), notes textarea ("Notas deste treino", 14 sub, borderless,
  padding 8/16), optional suggestion box `.dica` (§5.13), the set table, "+ Adicionar série".

### 5.7 Set rows table (`.series`)
Columns (for type `kg`; other types: `pc` → +kg/Reps, `reps` → Reps, `tempo` → Seg, `dist` → km/Min):

| # | Header | Content | Width (≈ on 360–400 dp) | Align |
|---|---|---|---|---|
| 1 | "Série" | set-number circle **32 dp** | 36 dp (circle + 2 dp pad each side) | center |
| 2 | "Anterior" | previous value button "15 kg × 10", mono 12 sub, + optional PR chip | flexible (weight 1), min ~80 | start, 4 dp left pad |
| 3 | "kg" | input field | **≤ 84 dp** (max), 44 tall | center |
| 4 | "Reps" | input field | **≤ 84 dp**, 44 tall | center |
| 5 | (blank) | check circle **40 dp** | 44 dp | center |

- Header row: mono 400 11 sub, 8 dp bottom padding, 1 dp linha bottom border.
- Each row: padding 8 vertical / 2 horizontal per cell, 1 dp linha bottom border (the "ruled lines").
- **Input field (`.campo`)**: bg `sup2`, radius 2, 1 dp transparent border, mono 500 18 ink, centered.
  Placeholder (pre-filled from previous/target) = ink @ 62 %, weight 500. Focus: border acc, bg sup.
  Done row: bg transparent, 1 dp linha border (still looks editable); focus border acc.
- Extra line under a set (RPE/note): mono 12 sub, left aligned, spanning columns 2..end, 0 top padding.

### 5.8 Set-number circle & check circle states
| Element | Pending | Done (`tr.feito`) |
|---|---|---|
| Set number (32 dp circle, 1.5 dp border) | border neutro, transparent bg, mono 500 14 ink, text "1","2"… (normal sets counted) | **fill acc, border acc, text accInk** |
| Warm-up `A` | **dashed** border neutro, text "A" sub | fill acc |
| Failure `F` / Drop `D` | solid border, text "F"/"D" in sub | fill acc |
| Check button (40 dp circle, 1.5 dp border) | border neutro, tick **18 dp** stroke neutro 2.5 dp round caps | **fill acc, border acc, tick accInk** |
Tick path: `M5 12.5l4.5 4.5L19 7.5` (24 viewport) → `Icons.Rounded.Check`-like; better to copy the path.
Press: scale 0.92 (100 ms). Colour transitions 150 ms. Done also triggers the rest timer.
Dashed circle in Compose: `drawCircle(style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3f.dp, 3f.dp))))`.

### 5.9 Superset colour bar
- An exercise in a superset (`.ex.ss`): **3 dp left border in its colour** (`ss0..ss5`), content indented
  12 dp. Kicker line "01 · Superset A" – number acc, "· " sub, "Superset A" superset colour (mono 500 12).
- Consecutive exercises in the same superset: the first has reduced bottom padding (4); the next uses a
  **1 dp dashed neutro** top separator with 0 top margin, so the coloured bar looks continuous.
- Same 3 dp bar on routine cards (`.cartao.ss`) and routine-editor rows (`.rot-ex.ss`).
- Colours: A teal `#0F7D78/#3CC9C0`, B violet `#6D3FC4/#A887F0`, C blue `#1D5FD1/#6C9FF5`,
  D green `#2F7A2A/#6CCB5F`, E magenta `#B0236A/#F27AB7`, F mustard `#8A6400/#E0B234` (light/dark).

### 5.10 Rest timer bottom bar (`.descanso`)
- Fixed above the nav (bottom = 57 dp + inset), full width, z above content; **always dark**: bg `#1B1A18`,
  text `#F1EDE6`, 1 dp top border `rgba(241,237,230,.09)`, padding 12 × 16, gap 8.
- **Progress bar**: absolutely positioned at its top edge (−1 dp), **3 dp tall, acc**, width = remaining
  fraction, animated linearly per second (`transition: width 1s linear`).
- Content: "Descanso 1:30" style time, mono 500 22, flex 1; buttons **−15**, **+15**, **Saltar**
  (40 dp tall, padding 12, bg/border `#262422`, mono 500).
- Enter: slide up from 100 % translateY, **320 ms cubic-bezier(.22,.8,.3,1)**.
- When visible, the mini-player moves up to bottom = 128 dp + inset.
- At end: vibration `[300,150,300]` ms and three 880 Hz beeps (0.18 s each at 0, .35, .7 s), optional
  notification.

### 5.11 Pinned note (`.nota-fixa`) and record notice
- **Pinned note**: full-width button, bg ouro @ 12 %, **3 dp left bar ouro**, radius 2, padding 8 × 10
  (large variant 12 × 14, 15 sp), 14 sp line 1.35, text ink; leading **pin icon** 16 dp, stroke ouroT 2 dp
  (path `M9 4h6l-1 6 3 3H7l3-3-1-6zM12 13v7`; Material `push_pin` outlined).
- **"PR" chip** in the Anterior cell: bg ouro, text `#1B1916`, mono 500 10 / line 16, radius 2 (CSS 3),
  padding 0 × 4, 6 dp left margin.
- **Record banner** (`.recorde-ban`, live new record): top of screen, 12 dp below status bar, centred,
  width min(440, screen − 24); bg `#1B1A18`, text `#F1EDE6`, **1 dp ouro border + 4 dp ouro left border**,
  radius 2, padding 12/16/12/12, gap 12, shadow §4.6.
  - Leading icon: 34 dp **gold circle** (padding 6) with a trophy line icon stroke `#1B1916` 1.8 dp
    (Material `trophy` / `emoji_events` outlined).
  - Text: kicker "NOVO RECORDE" (11 sp, 700, +0.08 em, uppercase, ouro); exercise name (16 sp 600,
    one line ellipsis); detail line 14 sp @ 85 % opacity: "26 kg × 21 · 1RM estimado **44 kg**" (value in
    ouro 700) " (antes 41 kg)" @ 60 % opacity.
  - Motion: enters from translateY(−140 %) + fade, **450 ms cubic-bezier(.2,1.3,.4,1)** (overshoot spring)
    opacity 250 ms; icon pulses twice (0.9 s ease-out, 250 ms delay): ring shadow from 0 to 14 dp spread,
    gold .6 → 0 alpha. Auto-hides after **5 s**. Vibration `[60,40,60,40,120]`.
  - Compose: `AnimatedVisibility(slideInVertically { -it*1.4 } + fadeIn(tween(250)))` with
    `spring(dampingRatio ≈ 0.6, stiffness ≈ 400)` to mimic the overshoot.

### 5.12 Fixed "workout in progress" bar (mini-player, `.em-curso`)
- Visible on every screen except the live workout when a workout is active.
- Fixed: left/right **8 dp**, bottom **64 dp + inset** (just above nav), z below nav.
- bg `sup`, **1 dp border acc 45 % mixed with linha** (soft orange outline), radius 2, padding 10 × 14,
  shadow `0 6 20 rgba(0,0,0,.22)`, 13 sp sub text.
- Left: 8 dp acc dot + "Treino em curso: " + **routine name** (600, ink), single line ellipsis.
- Right: elapsed clock mono 500 15 ink (`15:54:02`), ticking.
- Tap → opens workout tab. (Old `barra-fixa.png` shows the earlier in-flow version at the top of the page;
  the current design is the floating bottom bar seen in `maqueta2-*`.)

### 5.13 Suggestion box (`.dica`)
3 dp acc left bar, bg accF, radius 2, padding 12, gap 12, 14 sp line 1.35; trailing ghost buttons
("Aplicar"/"Adicionar", padding 4 × 10) and "×" dismiss.

### 5.14 Modals / bottom sheets (`.modal` + `.caixa`)
- Scrim `rgba(10,9,8,.6)`, fades in **240 ms ease-out**.
- Sheet: bottom-anchored, max width 560, max height 92 % of screen minus keyboard; bg **sup**, 1 dp linha
  border (no bottom border), **top corners 14 dp**, shadow `0 -8 30 rgba(0,0,0,.25)`, padding 24 top,
  16 sides, 24 + inset bottom. Scrolls internally.
- Enter: translateY(40 dp) + fade → 0, **340 ms cubic-bezier(.22,.8,.3,1)**. (≥ 620 dp: centred dialog,
  radius 14 all round, enter translateY 12 + scale .98, same easing.)
- Title h2 (Chakra 22 upper) margin-bottom 12; optional close "×" ghost button floated right.
- Footer actions row right-aligned, gap 8, margin-top 14: destructive ghost on the far left ("Apagar",
  perigo), "Cancelar" ghost, primary "Guardar".
- Compose: `ModalBottomSheet(containerColor = sup, shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
  scrimColor = Color(0x990A0908), dragHandle = null, tonalElevation = 0.dp)`; respect `imePadding()`.

### 5.15 Inputs (`.entrada`, selects, checkboxes)
- Text field: min height 44, radius 2, 1 dp linha border, bg sup, padding 8 × 12, 16 sp ink. Focus: border acc,
  no glow. Label above (`.rotulo` 14 sp sub, 16 top / 8 bottom). Hint `.dica-campo` 13 sp sub, 6 top.
- Password field: trailing 48 dp eye toggle (icon 22, stroke 1.8, sub → ink) – Material `visibility` /
  `visibility_off`.
- Selects: same as text field, 32 dp right padding for the arrow (Compose: `ExposedDropdownMenuBox` styled as above).
- Checkbox options (`.opcao`): row min 44, gap 12, 20 dp checkbox tinted acc, text 1.4 line, description `.meta`.
- Segmented tabs (`.tabs`): track bg sup2, padding 2, gap 2, radius 2; items 32 dp tall, padding 0 × 12,
  14 sp sub; selected: **bg ink, text bg, weight 500** (inverted). Used for Theme, chart metric, login
  mode (Entrar / Criar conta). Compose: custom Row (M3 `SegmentedButton` looks different).
- Compose `OutlinedTextField` is heavier; prefer `BasicTextField` + decoration box to hit 44 dp exactly.

### 5.16 Other recurring bits
- **Cards** (`.cartao`): bg sup, 1 dp linha, radius 2, padding 20; clickable cards: border → neutro on press;
  chevron "›" at right for navigation cards.
- **History**: month header mono 13 sub with 1 dp linha underline ("Dezembro de 2026 · 2 treinos"), cards
  with uppercase Chakra title, meta "domingo, 6/12 · **1 h 00 min** · **3300 kg**" (bold parts mono 500 13 ink),
  exercise lines "3 × Supino com barra" 14 sub.
- **Progress**: big-number row (Chakra 600 30), weekly bar chart (12 cols, height 160, bars max 28 wide,
  radius 2, neutro; current week acc; zero weeks sup2, min height 2), muscle bars 4 dp tall neutro,
  line chart 260 tall (orange line, gold record), records grid 3 cols (bg sup, linha border, padding 12).
- **Calendar**: 7-col grid, days circles ≤ 44 dp mono 13 sub; trained day: fill acc, text accInk 600;
  today: 2 dp inset ring ink.
- **Toast** (`.aviso`): bottom centred at 76 dp + inset, dark chrome colours, padding 12 × 16, radius 2,
  15 sp; fade + slide 10 dp, 300 ms `--curva`, hides after 3.2 s. Compose: custom Snackbar host with these colours.
- **Back link** (`.voltar`): chevron-left (18 dp, stroke 1.75) + "Voltar", 15 sp sub; Material `chevron_left`.
- **Selection list** (exercise picker `.esc-lista`): rows padding 12 × 4, 1 dp linha bottom, leading 36 dp
  square `.bolinha` (radius 2, bg sup2, mono 14 sub, e.g. initials/count); selected row bg accF, square acc/accInk.

### 5.17 Logo "BIGorna"
- Wordmark: the text **"BIG" + "orna"** — "BIG" in **acc** weight 700, "orna" in ink weight 500
  (`.nome-app`). Login screen: 72 dp app icon centred, then the wordmark as h1 (Chakra Petch, uppercase rule
  applies to h1 → renders "BIGORNA" with "BIG" orange). Desktop sidebar: 32 dp anvil symbol (acc fill) +
  wordmark in Archivo 600 width 125 %, 22 sp, −0.01 em, mixed case.
  Compose: `buildAnnotatedString { withStyle(SpanStyle(color = acc, fontWeight = Bold)) { append("BIG") }; withStyle(SpanStyle(fontWeight = Medium)) { append("orna") } }`.
- Symbol: the anvil path (§7) filled with the current accent (`fill: var(--acc)`), so it follows the
  custom accent colour.

---

## 6. Motion

Easing tokens:
- `--curva` = `cubic-bezier(.2,.7,.2,1)` → `CubicBezierEasing(0.2f, 0.7f, 0.2f, 1f)` (general: button press, toast)
- `SUAVE` = `cubic-bezier(.22,.8,.3,1)` → `CubicBezierEasing(0.22f, 0.8f, 0.3f, 1f)` (sheets, rest bar, swipe settle)
- Exit accelerate = `cubic-bezier(.4,0,1,1)` → `CubicBezierEasing(0.4f, 0f, 1f, 1f)`
- Record overshoot = `cubic-bezier(.2,1.3,.4,1)`

| Motion | Spec |
|---|---|
| Colour/border state changes (buttons, inputs, circles, nav colour) | 150 ms (nav pill bg 200 ms) |
| Button press | scale 0.98, 100 ms `--curva`; check circle 0.92 |
| **Swipe between main tabs** (Treino ↔ … ↔ Exercícios) | Content follows finger horizontally; direction locks after 8 dp when \|dx\| > 1.3·\|dy\|; opacity = 1 − min(.35, \|dx\|/width·.5); rubber-band ×0.2 at the ends. Commit if \|dx\| > 28 % width, or velocity > 0.45 px/ms and \|dx\| > 30. Exit: slide to ∓45 % width + fade to 0, **200 ms** accelerate. Enter new tab: from ±56 dp + opacity 0 → 0, **320 ms SUAVE**. Cancel: spring back **300 ms SUAVE**. Tapping a nav tab plays the same enter animation (direction by tab index). Disabled over inputs, the set table, charts, tabs, calendar, reorder list. Compose: `HorizontalPager` with custom `pageSize`/`flingBehavior` or `AnimatedContent` keyed by tab with `slideInHorizontally { ±56.dp } + fadeIn(tween(320, easing = Suave))` / `slideOutHorizontally { ∓0.45f * it } + fadeOut(tween(200, easing = Accel))`. |
| Modal scrim | fade in 240 ms ease-out |
| Bottom sheet | translateY 40 dp + fade → 0, 340 ms SUAVE |
| Centred dialog | translateY 12 + scale .98 + fade, 340 ms SUAVE |
| Set-type popover | translateY 12 + scale .98 + fade, 180 ms ease-out |
| Rest bar enter | slide up from 100 %, 320 ms SUAVE; progress width linear 1 s steps |
| Toast | opacity + translateY 10 → 0, 300 ms `--curva`; visible 3.2 s |
| Record banner | see §5.11 (450 ms overshoot, 2 × 0.9 s pulse, 5 s) |
| Dragged routine row | shadow/background 200 ms |
| Reduced motion | all transitions/animations disabled (`prefers-reduced-motion`) → in Android check `Settings.Global.ANIMATOR_DURATION_SCALE == 0` and skip |

---

## 7. App icon

### 7.1 `icone.svg`
- `viewBox 0 0 64 64`. Background: rounded square `rx=14` filled **`#121110`** (the dark bg).
- Foreground: one path, **`#FF6A2B`** (dark-theme accent), `fill-rule="evenodd"`: an **anvil with two
  flexed biceps arms** rising from its horns (fists at the top corners, flat anvil face in the middle, waist
  and two-footed base) — "BIGorna" = *bigorna*, Portuguese for anvil (see `simbolo-final.png`: approved
  "Vetor na app" version and the lockup anvil + "BIGorna" with BIG orange, orna off-white, Archivo expanded). Path bbox ≈ x 0.72–63.28,
  y 0.72–48.38; placed with `translate(32 32) scale(.8) translate(-32 -24.55)` → centred, ~78 % of icon width.
  Several small evenodd sub-paths are cut-outs (knuckle lines, eye-like slots, horn highlights).
- PNGs: `icone-180.png` (Apple touch), `icone-192.png`, `icone-512.png` (manifest, purpose "any maskable").
- In index.html the same path is a `<symbol id="disco">` filled with `var(--acc)` (follows accent).

### 7.2 Android adaptive icon
- **Background layer:** solid `#121110` → `res/values/ic_launcher_background.xml`:
  `<color name="ic_launcher_background">#121110</color>` (the 14-radius square is replaced by the
  launcher mask, so don't draw it).
- **Foreground layer:** `ic_launcher_foreground.xml` (written next to this file:
  `/home/claude/spec/ic_launcher_foreground.xml`). 108 × 108 dp viewport, anvil path copied verbatim
  (SVG `M…L…Z` data is valid `pathData`), `fillType="evenOdd"`, fill `#FF6A2B`, placed with nested groups:
  outer `translate(54,54) scale(0.9)`, inner `translate(-32,-24.55)`. Result: anvil ≈ 56 dp wide
  (x 25.8–82.2, y 32.6–75.4), farthest point 28.2 dp from centre → fully inside the 66 dp safe zone
  (radius 33) and ≈ 78 % of the 72 dp visible area, matching the web icon's proportion.
- **Monochrome (Android 13 themed icons):** reuse the same vector (fill colour is ignored, alpha used):
  ```xml
  <!-- res/mipmap-anydpi-v26/ic_launcher.xml (and ic_launcher_round.xml) -->
  <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
      <background android:drawable="@color/ic_launcher_background"/>
      <foreground android:drawable="@drawable/ic_launcher_foreground"/>
      <monochrome android:drawable="@drawable/ic_launcher_foreground"/>
  </adaptive-icon>
  ```
- Legacy (< API 26) mipmaps: export PNGs from `icone-512.png` (48/72/96/144/192 px) or let Android Studio's
  Image Asset tool generate them from the vector.
- Splash screen (`androidx.core:core-splashscreen`): `windowSplashScreenBackground = #121110`,
  `windowSplashScreenAnimatedIcon = @drawable/ic_launcher_foreground`.
- In-app logo symbol (`disco`): same path as an `ImageVector` (viewport 64 × 64, path translated by
  `(0, 7.45)` to vertically centre), tinted with `acc`.

---

## 8. Quick reference: things easy to get wrong
1. Corners are **2 dp** almost everywhere (not M3's 12–28). Only circles and the sheet top (14) differ.
2. Titles are **uppercase Chakra Petch** with **+0.03/0.04 em** tracking; every number is **IBM Plex Mono**.
3. Rest bar, toast and record banner are **dark in both themes**.
4. Gold is reserved for records/pinned notes; orange for actions/done; superset colours only for bars & tags.
5. Background has the **fixed grain** texture; surfaces (`sup`) are flat.
6. No M3 tonal elevation tint; no shadows on cards/buttons.
7. Accent is user-configurable; `accF` and `accInk` are derived (§1.2).
