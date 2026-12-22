# 03 · Outros ecrãs (navegação, histórico, progresso, medidas, definições, perfil, contas, entrada, CSV, Hevy, biblioteca)

Source analysed (read-only): `static/app.js` lines 518–1260 plus the action handlers (1261–1627) and helpers (1–517) they depend on, `static/biblioteca.js`, `static/entrar.html`, `static/index.html`, and the relevant parts of `server.py`.

Conventions used below:
- "verbatim" strings are in `code` or quoted blocks and must be copied exactly, including the typographic characters (`·`, `…`, `—`, `−` U+2212, `×`, `≈`, `‹ ›`, `→`).
- `{x}` marks an interpolated value.
- Plural rules are explicit in the source (1 vs other); keep them.
- Number formatting `fmtN(n, d=2)`: round to `d` decimals, then format with locale pt-PT (decimal comma, thousands grouping only from 10 000 with a no-break space, e.g. `12 345,5`; `1234,5` is not grouped). `fmtKg(n)` = `fmtN(n, 1)` with the no-break space replaced by a normal space.
- Date formats (pt-PT, as Chrome renders them):
  - `fData` = weekday short + day + month short → e.g. `seg., 5 de jan.`
  - `fDataAno` = day + month short + year → e.g. `5 de jan. de 2026`
  - `fMes` = month long + year → e.g. `janeiro de 2026` (first letter capitalised where noted)
  - `fHora` = `HH:MM` (24 h)
  - Today header on Treinar: weekday long + day + month long → `segunda-feira, 5 de janeiro`
- Durations `fmtDur(ms)`: minutes rounded; `< 60` → `{m} min`; else `{h} h {mm} min` (mm zero-padded).
- `fmtRelogio(ms)`: `m:ss` or `h:mm:ss`.
- `fmtDesc(s)`: `m:ss` (e.g. `1:30`), `0` → `sem descanso`.
- Week start function `semana(t)`: local Monday 00:00 of the week containing `t`.
- Toast (`aviso`) = transient message at the bottom, 3.2 s.
- Confirm dialog (`confirmar(texto, sim, perigo=true)`): text + buttons `Cancelar` and `{sim}` (red if `perigo`, accent otherwise).
- Options dialog (`opcoes(titulo, lista)`): title + vertical list of buttons + final `Cancelar`.
- Any save failure from the server shows toast `Não foi possível guardar: {mensagem}` and aborts the action.

---

## 1. Navigation model

### 1.1 Sections (bottom tab bar)

Five main sections, in this fixed order (`PRINCIPAIS`), each with an icon + label:

| Order | Route | Tab label |
|---|---|---|
| 0 | `treino` | `Treino` |
| 1 | `rotinas` | `Rotinas` |
| 2 | `historico` | `Histórico` |
| 3 | `progresso` | `Progresso` |
| 4 | `exercicios` | `Exercícios` |

On wide screens the bar is a side rail with the brand mark (`BIG`**orna** logo: "BIG" bold + "orna").

Every main section has a gear button (aria-label `Definições`) at the right of its title row, opening Settings.

### 1.2 All routes and which tab is highlighted

| Route | Screen | Highlighted tab |
|---|---|---|
| `treino` (default when empty) | Treinar home / live workout / workout edit | Treino |
| `rotinas` | Routines list | Rotinas |
| `rotina/{id}` or `rotina/nova` | Routine editor | Rotinas |
| `historico` | History list | Histórico |
| `treinoH/{id}` | Workout detail | Histórico |
| `progresso` | Progress | Progresso |
| `medidas` | Measurements | Progresso |
| `exercicios` | Exercise library list | Exercícios |
| `exercicio/{id}` | Exercise detail / per-exercise progress | Exercícios |
| `definicoes` | Settings | none |
| `perfil` | Profile | none |
| `contas` | Accounts admin | none |
| `bemvindo` | Welcome (after sign-up) | none |
| unknown | falls back to Treinar | Treino |

### 1.3 Back-stack model ("Rotinas is the base")

Comment in source: *"Rotinas é a base. As outras secções ficam por cima dela, por isso o "voltar" do telemóvel leva sempre a Rotinas; os ecrãs de detalhe voltam ao ecrã de onde vieste."*

- On launch the stack is built as `[Rotinas]` and, if the target is not Rotinas, `[Rotinas, Target]`. The default target is `Treino`. So the app opens on Treino; system Back goes to Rotinas; Back again leaves the app.
- Switching tab (tap or swipe) to section `v`:
  - to Rotinas → pop everything back to the base.
  - from depth 0 (on Rotinas) → push `v`.
  - from depth 1 → replace the top with `v` (stack stays `[Rotinas, v]`).
  - from depth > 1 (inside detail screens) → pop to depth 1, then replace with `v`.
  - tapping the tab of the current route does nothing.
- Detail screens (routine editor, workout detail, exercise detail, measurements, settings, profile, accounts…) are pushed on top; their "Voltar" goes back one entry; if the stack is at depth 0 it navigates to a fallback route instead (fallbacks listed per screen).
- Every dialog/modal/bottom sheet is also a back-stack entry: system Back closes the dialog (result = cancel). Tapping the scrim or pressing Escape also cancels.
- Navigating while a dialog is closing waits for it to finish.
- On every route change: re-render, scroll to top (only if the route actually changed), play entrance animation if one was requested.
- Leaving the `treino` route while editing a past workout silently discards the edit.
- Leaving `rotina/...` discards the in-progress routine edit; leaving `rotinas` exits reorder mode.

Native mapping: one NavHost whose start destination is Rotinas, with Treino pushed on top at launch; bottom-bar navigation uses `popUpTo(Rotinas)` + single-top; details are normal pushes; dialogs handle `BackHandler`.

### 1.4 "Workout in progress" banner

When a live workout exists and we are not editing a past workout, every route except `treino` shows at the top a tappable banner:
`Treino em curso: {nome}` + live clock (`fmtRelogio(now − início)`, updated every second). Tap → Treino. Window/task title is `● BIGorna` while a workout is live, otherwise `BIGorna`.

### 1.5 Swipe between sections

Only on the five main sections (not on detail screens), only when no dialog is open, single finger.

- Ignored if the touch starts on: text inputs/textareas/selects, segmented tabs, horizontally-scrollable areas, charts, set tables, filter row, calendar grid, the reorder list.
- Direction lock: after the finger moves ≥ 8 px in either axis; horizontal if `|dx| > |dy| × 1.3`, otherwise vertical (gesture abandoned, normal scroll).
- While dragging: content follows the finger (`translateX(dx)`), opacity `1 − min(0.35, |dx| / width × 0.5)`. If there is no neighbour section in that direction (first/last), movement is damped to `dx × 0.2` and opacity unchanged.
- Velocity is smoothed: `vel = (Δx/Δt) × 0.6 + vel × 0.4` (px/ms).
- On release, go to the neighbour (left swipe = next index, right swipe = previous) if it exists and either `|dx| > 28 % of width`, or `|vel| > 0.45` in the swipe direction and `|dx| > 30 px`.
- Commit animation: current content slides out to `−dir × width × 0.45` with opacity → 0 in 200 ms (`cubic-bezier(.4,0,1,1)`), then the new section enters from `dir × 56 px`, opacity 0 → 1, 320 ms (`cubic-bezier(.22,.8,.3,1)`).
- Cancel: animate back to 0 in 300 ms with the same soft easing.
- Tab taps also use the 320 ms entrance animation with direction = sign(newIndex − oldIndex).
- With "reduce motion" enabled: no animations; a committed swipe navigates immediately.
- Touch-cancel resets to 0.

### 1.6 Resync on return

When the app becomes visible again and there is no pending save, no past-workout edit, no routine edit and no open dialog: reload all data from the server; re-render only if live workout, number of workouts, routines or number of custom exercises changed.

### 1.7 Load failure screen

If the initial load fails: card with
- title `Sem ligação ao servidor`
- `Confirma que o portátil está ligado e que estás na rede de casa.`
- the error message (small)
- button `Tentar outra vez` (reload).

Initial placeholder text: `A carregar…`.

Any API 401 → go to the login screen (`sessão expirada`).

---

## 2. Treinar (home, route `treino`, when no live workout and no edit)

(Live workout editor is covered in the workout spec; only the home and the edit-mode differences are here.)

- Title `Treinar`; subtitle `{hoje} · {n} esta semana` where `{n}` is `1 treino` or `{n} treinos`, counting workouts with start ≥ this week's Monday 00:00.
- Primary full-width button `Começar treino vazio` → starts an empty workout named `Treino`.
- Section `As minhas rotinas` with link `Gerir` → Rotinas.
  - List of routine cards (same as Rotinas, see §3) or the empty card.
- If at least one workout exists: section `Último treino` with link `Ver todos` → Histórico, followed by the card of the most recent workout (§4.1).

Starting while a workout is live asks: `Já tens um treino em curso. Queres descartá-lo e começar outro?` → button `Descartar e começar`.

---

## 3. Rotinas (route `rotinas`) and routine order

### 3.1 Backup-disk warning banner (admin only)
Shown at the top of Rotinas when the account is admin, backup state is known, the external disk is configured, and (there is a disk error, or the last disk copy is older than 2 days, or never). Tappable → Settings. Text:
- if error contains `não está ligado`: **`O disco das cópias não estava ligado na última cópia.`**
- other error: **`A última cópia para o disco externo falhou.`**
- stale: **`Há mais de 2 dias que não se faz cópia para o disco externo.`**
- subline: `Confirma que o disco está ligado à corrente e ao portátil. A cópia seguinte é às 03:30.`

### 3.2 Header
- Title `Rotinas`.
- Subtitle: normal mode `{n} rotina` / `{n} rotinas` + `, sem limite` (i.e. `3 rotinas, sem limite`); reorder mode `Arrasta pela pega ou usa as setas`.
- Buttons, normal mode: `Ordenar` (only when ≥ 2 routines) and primary `Nova rotina` (→ `rotina/nova`). Reorder mode: primary `Concluído`.

### 3.3 Routine card
- Name (bold) and meta: `{n} exercício` / `{n} exercícios` + ` · ` + up to 3 distinct muscle groups joined by `, ` + `…` if more than 3; or `Sem exercícios`.
- `•••` button (aria `Opções da rotina`) → options dialog titled with the routine name: `Editar` (→ routine editor), `Mudar a ordem` (enter reorder mode).
- Primary `Começar` → starts a workout from the routine.

### 3.4 Empty state (shared with Treinar)
Card: `Ainda não tens rotinas. Uma rotina é um plano de treino que repetes, por exemplo "Pernas" ou "Superior".`
Buttons: primary `Criar rotina` (→ `rotina/nova`) and `Usar 4 rotinas de exemplo`.

Example routines: create 4 routines from `ROTINAS_EXEMPLO` (§12.5), each with notes `Rotina de exemplo: ajusta à tua vontade.`, `ordem = existingCount + k`, exercises `{exId, series, reps, kg: null, descanso: 90}`. Toast `Rotinas de exemplo criadas`.

### 3.5 Ordering rules
- Sort: by `ordem` ascending (missing = 0), then by name (`localeCompare`).
- New routine gets `ordem = max(ordem) + 1` (0 when none).
- Reorder mode (only possible with ≥ 2 routines; auto-exits if fewer): each row has a drag handle (grip icon), the name, `↑` (aria `Subir`, disabled on first) and `↓` (aria `Descer`, disabled on last).
  - Drag by the handle: the row moves live to the position where the pointer is above the vertical midpoint of the next row; autoscroll when within 80 px of the top or 120 px of the bottom (8 px per move).
  - On drop or arrow tap, if the order changed, every routine whose index differs from its stored `ordem` gets `ordem = index` and is saved individually (`PUT rotinas/{id}`); failure toast `Não consegui guardar a ordem`.
  - Focus stays on the same arrow after moving.

### 3.6 Routine editor (`rotina/{id}` / `rotina/nova`) — summary
(Full detail in the routines spec.) Title `Nova rotina` / `Editar rotina`; `Cancelar` / `Guardar`; fields `Nome` (placeholder `Ex.: Pernas e glúteos`, max 60) and `Notas` (placeholder `Opcional`); section `Exercícios`; per exercise: `Superset {L}` label, name, group, `↑ ↓ ×`, `+ Superset com o seguinte` / `Separar do seguinte`, fields `Séries` (1–20), `Reps` or `Segundos` (placeholder `8-12`), `kg` or `+kg` (only for kg/pc), `Descanso` select (`nenhum` for 0); empty `Sem exercícios.`; buttons `Adicionar exercícios`, and for existing routines `Duplicar rotina`, `Apagar rotina`.
Messages: `Dá um nome à rotina`, `Rotina guardada`, confirm `Apagar a rotina "{nome}"? Os treinos já feitos ficam no histórico.` → `Apagar`. Duplicate appends ` (cópia)` to the name. New exercise in a routine: series 3, reps `30` for tempo else `10`, kg null, descanso = setting default.

---

## 4. Histórico

### 4.1 Workout card (used in History, Treinar "Último treino")
Tappable → `treinoH/{id}`.
- Title: workout name.
- Meta: `{fData(início)} · **{fmtDur(fim − início)}**` + (if volume > 0) ` · **{fmtKg(v)} kg**` + (if PRs > 0) ` · {n} PR` (red badge).
- Body: one line per exercise `{nº de séries} × {nome do exercício}`.

Volume `v` of a workout (`estatTreino`): for every set that is not warm-up (`tipo !== 'A'`), add `volTotal(exercise, set, bodyWeightAt(início))` (§7.2); set count `n` counts all sets including warm-ups.

### 4.2 History list (`historico`)
- Empty: title `Histórico` + `Os teus treinos terminados aparecem aqui. Para trazer o histórico do Hevy, vai a Definições.` (`Definições` is a link to Settings).
- Otherwise title `Histórico`, subtitle `{N} treinos registados` (always plural form in source).
- Workouts sorted newest first, grouped by month: month header `{Mês de AAAA} · {n} treino|treinos` with first letter capitalised (`Janeiro de 2026 · 12 treinos`), followed by the cards.

### 4.3 Workout detail (`treinoH/{id}`)
- Not found: `Treino não encontrado.`
- Back link `Histórico` (chevron icon). NOTE: in the web app this is a forward navigation to the History route (not a pop). Native: navigate to Histórico section (pop to it if present).
- Title: workout name; subtitle `{fDataAno(início)}, {fHora(início)}`.
- Number tiles: `{fmtDur}` / `duração`; `{fmtKg(v)}` / `kg de volume`; `{n}` / `séries`; if PRs: `{prs}` (red) / `recordes`.
- Workout notes paragraph if present.
- One card per exercise, in order:
  - superset label `Superset {A|B|…}` and coloured side (letter assigned by order of first appearance; colour index `(letter − 'A') % 6`).
  - Exercise name is a link → `exercicio/{id}`.
  - Exercise note (per-workout) if present.
  - Table: column 1 = set number counting only Normal sets (`1, 2, 3…`), or the type letter `A`/`F`/`D` for other types; column 2 = set text (`textoSerie`, §12.4); column 3 = `RPE {x} · ` if RPE, plus for `kg` exercises with kg and reps: `1RM ≈ {fmtKg(e1rm)} kg`.
- Action buttons:
  - primary `Repetir este treino` → starts a live workout with same name, same `rotinaId`, exercises `{exId, series: count, descanso, ss}` (no targets).
  - `Editar` → edit mode (§4.4).
  - `Guardar como rotina` → creates a routine: name = workout name, notes empty, `ordem` = next, exercises: `series` = count of non-warm-up sets (or all if 0), `reps` = string of last set's reps, else its seg, else `''`; `kg` = last set kg or null; `descanso` = exercise rest or 90; `ss` kept. Saves and opens the routine editor.
  - `Apagar treino` (red) → confirm `Apagar este treino do histórico? Não dá para desfazer.` → `Apagar`; deletes and goes back (fallback Histórico).

### 4.4 Edit a past workout (route `treino` in edit mode)
Uses the live-workout editor with these differences:
- Header: name text field (aria `Nome do treino`), `Cancelar`, primary `Guardar`.
- Row: `Início` (date-time picker, local) and `Duração (min)` (numeric, rounded minutes). Changing start keeps the duration (end shifts); changing duration sets `fim = início + min × 60000`.
- All existing sets are marked done. Un-ticking a set means it will be dropped on save.
- No rest timer, no live PR banner, no progression suggestion, no warm-up suggestion, no `Descartar treino` button, no autosave.
- "Previous" values and placeholders are taken from workouts before this workout's start, excluding itself.
- `Guardar`: keep only done sets, drop exercises with no sets, normalise supersets; if nothing left → toast `O treino tem de ter pelo menos uma série feita`. Recompute `prs` (§7.3), save, re-sort history, toast `Alterações guardadas`, go back (fallback `treinoH/{id}`).
- `Cancelar`: discard, go back (fallback Histórico).

---

## 5. Progresso (route `progresso`)

Order of content:

### 5.1 Header and measurements shortcut
- Title `Progresso`.
- Tappable card → Medidas. If a weight is recorded (latest measurement with `peso`): bold `{fmtKg(peso)} kg`, meta `peso a {fDataAno(data)} · ver medidas`. Otherwise bold `Medidas`, meta `Regista o teu peso e as tuas medidas`.

### 5.2 Number tiles
- `{total}` / `treinos no total`
- `{n}` / `este mês` (start ≥ 1st of current month, 00:00 local)
- `{seq}` / `semana seguida` (1) or `semanas seguidas`
- `{fmtN(horas, 1)}` / `horas a treinar` (sum of `fim − início` over all workouts, in hours)

Streak `seq`: let `w` = current week start. If no workout has `semana(início) == w`, set `w` = previous week. Then while some workout is in week `w`, `seq++` and `w` = previous week. (So a streak isn't broken until a whole week passes without training.) Previous week computed by calendar date −7 days (DST-safe).

### 5.3 Weekly summary card ("Esta semana")
- Header `Esta semana`, meta `desde {fData(segunda-feira)}`.
- Current week = workouts with start ≥ Monday 00:00 this week; previous week = start in [Monday − 7 days, Monday).
- For each week compute:
  - `dias` = number of distinct local calendar days with a workout start;
  - `v` = sum of workout volumes (§4.1);
  - `s` = number of sets with `tipo ≠ 'A'` and `feito ≠ false`;
  - `d` = sum of `(fim || início) − início`;
  - per muscle group (`grupo`, empty → `Outro`): the same set count.
- Four tiles, each with a comparison line `semana passada: {valor da semana passada}` which is highlighted (class `sobe`) when current ≥ previous and current ≠ 0:
  - `{dias}` / `dia de treino` | `dias de treino`
  - `{kgT(v)}` / `volume` where `kgT(v)` = `{fmtN(v/1000, 1)} t` if v ≥ 1000 else `{fmtKg(v)} kg`
  - `{s}` / `séries`
  - `{fmtDur(d)}` / `a treinar`
- Footer: if any group has > 0 sets: `Séries por músculo: {Grupo} **{n}** · {Grupo} **{n}** …` sorted by count desc; else `Ainda não treinaste esta semana.`

### 5.4 Calendar card
- Month shown = current month + offset `calDesl` (≤ 0; in-memory, persists while app is alive).
- Header: `‹` (aria `Mês anterior`), title `{Mês} {AAAA}` (month name long, capitalised, e.g. `Janeiro 2026`) with small `{total} treino|treinos` (workouts started in that month), `›` (aria `Mês seguinte`, disabled when offset ≥ 0).
- Weekday header (Monday first): `S T Q Q S S D`.
- Leading blanks = `(weekday(1st) + 6) % 7`.
- Day cells: days with ≥ 1 workout are highlighted buttons (aria `{d}: {n} treino|treinos`); today has an extra ring; days without workouts are plain.
- Tap highlighted day: if exactly one workout → its detail; else options dialog `Treinos deste dia` listing `{HH:MM} · {nome}` → detail of chosen.
- Swipe between sections is disabled when the touch starts on the grid.

### 5.5 "Últimas 12 semanas" bar chart
- Segmented tabs: `Treinos` (n), `Volume` (v), `Horas` (h). Default `Treinos`; selection persists in memory.
- 12 weeks: week starts `semana(now) − 7×k` for k = 11…0 (calendar arithmetic). Week k range = [start_k, start_{k+1}), last one open-ended.
- Value: count of workouts / sum of volumes / sum of durations in hours.
- Bars: height = `max(2 %, 100 % × v / max × 0.78)` where `max = max(values, 1)`; zero bars get the "zero" style.
- Label above each bar (empty for 0): Treinos → integer; Volume → `{fmtN(v/1000,1)} t` if ≥ 1000 else `fmtKg(v)`; Horas → `fmtN(v, 1)`.
- Label under each bar: `{dia}/{mês}` of week start, no zero padding (e.g. `5/1`).

### 5.6 "Séries por músculo, últimos 30 dias"
- Workouts with start ≥ now − 30 × 24 h. For each exercise, add the number of non-warm-up sets to its group (`Outro` if empty).
- Rows sorted desc: group name, horizontal bar width `100 % × n / maxN`, count.
- Empty: `Sem treinos nos últimos 30 dias.`

### 5.7 "Por exercício"
- Section title `Por exercício` with link `Todos` → Exercícios.
- Top 10 exercises by number of exercise occurrences across all workouts (each exercise block in a workout counts 1). Row: circle with first 2 chars of group (or `?`), name, sub `{n} treino|treinos · melhor: {melhorTexto}`. Tap → exercise detail.
- `melhorTexto`: among all non-warm-up sets of that exercise, the set with the highest value — for `kg` exercises the highest `kg`; for others `principal(tipo, s)` (§12.4). Shown as `textoSerie`; `—` if none.
- Empty: `Termina o primeiro treino para veres aqui a tua evolução.`

### 5.8 Exercise detail / per-exercise progress (`exercicio/{id}`)
- `Voltar` button (back; fallback Exercícios).
- Title: exercise name; subtitle `{grupo} · {equipamento} · {TIPOS[tipo]}`.
- For custom, non-deleted exercises only: `Editar` (opens exercise form) and `Apagar` (red; confirm `Apagar "{nome}"? Os treinos antigos continuam a mostrá-lo.` → `Apagar`; soft delete `apagado: true`; back).
- Pinned note: if a fixed note exists, a pin button showing it (tap edits); else button `Adicionar nota fixa` (pin icon). Fixed-note dialog: title `Nota fixa`, meta `{nome} · aparece sempre que fizeres este exercício`, textarea (max 500) placeholder `Ex.: banco na posição 4, pega média, cuidado com o ombro esquerdo`, buttons `Apagar` (only if a note exists, red), `Cancelar`, `Guardar`. Stored in settings doc `notas-ex`.
- If the exercise was never done: `Ainda não fizeste este exercício.` and nothing else.
- Records tiles (value, label, date `fDataAno` of the workout); `—` if none. Only non-warm-up sets; the first set reaching a strictly greater value wins:
  - type `kg`: `Peso máximo` (max kg; text `{fmtKg(kg)} kg × {reps}`), `1RM estimado` (max e1rm; `{fmtKg(e1rm)} kg`), `Melhor série` (max kg×reps; `{fmtKg(vol)} kg`).
  - type `pc`: `Mais repetições` (max reps; `textoSerie('pc')`), `Mais carga extra` (max `kg×1000 + reps`; `textoSerie('pc')` or `sem carga` if kg empty).
  - others: `Melhor marca` (max `principal`; `textoSerie`).
- Chart card with metric tabs (default first; resets to first if the stored one isn't valid for the type):
  - `kg`: `Peso máximo` (kg), `1RM estimado` (kg), `Volume` (kg).
  - `pc`: `Reps máximas`, `Total de reps`, `Carga extra` (kg).
  - `reps`: `Reps máximas`, `Total de reps`.
  - `tempo`: `Tempo máximo` (s).
  - `dist`: `Distância` (km), `Ritmo` (min/km).
  - Per workout (oldest → newest), over its non-warm-up sets of this exercise: max kg; max e1rm; Σ kg×reps; max reps; Σ reps; max seg; max km; ritmo = min over sets with km and min of `min/km`. Points with value ≤ 0 are dropped.
  - Needs ≥ 2 points, else `O gráfico aparece a partir do segundo treino com este exercício.`
- Section `Histórico`: newest first, one tappable card per workout → detail: `**{fDataAno}** · {nome do treino}` and all sets of this exercise as `textoSerie` joined by ` · `.

### 5.9 Line chart (shared by exercise progress and measurements)
- Margins: left 48, right 18, top 18, bottom 30 px.
- Y range: `[min, max]` padded by `pad = (max−min)×0.15`, or `max×0.1` if flat, or 1; lower bound clamped at 0.
- Y grid step: `r = (y1−y0)/4`, `e = 10^floor(log10 r)`, `n = r/e`; step = `(n<1.5?1 : n<3?2 : n<7?5 : 10) × e`; horizontal grid lines and labels `fmtN(v,1)` at multiples of the step.
- X axis is linear in time; only first and last dates labelled: if span > 300 days format `{mês curto} {ano}`, else `{dia} {mês curto}`.
- Area fill under the line (accent blue, 8 % opacity) + 2.5 px line, round joins.
- Point markers (r 3) only if ≤ 40 points.
- Exercise chart only: red marker (r 5, tooltip `Recorde`) on the highest point (last one if tied).
- Label near the last point: `{fmtN(y,1)} {unidade}` (bold, with halo).
- Accessible label `Evolução`. Redraw on resize.

---

## 6. Exercícios list (route `exercicios`) — summary
- Title `Exercícios`, subtitle `{total} exercícios, {n} criados por ti` (total = library + non-deleted custom); primary `Criar exercício`.
- Search field (placeholder `Procurar`; accent- and case-insensitive substring on name), selects `Músculos` (all groups) and `Equipamento` (all equipment).
- Rows sorted by name (pt collation): circle with first 2 letters of group; name; `{grupo} · {equip}` + ` · criado por ti` for custom. Tap → detail. Empty: `Nenhum exercício encontrado`.
- Exercise form (dialog): title `Novo exercício` / `Editar exercício`; `Nome` (max 80); `Músculo principal` (groups, default `Peito`); `Equipamento` (default `Halteres`); `Peso corporal no volume`: `Não conta` (0), `50% do teu peso` (0.5), `65% (como nas flexões)`, `85% (como no agachamento)`, `100% (como nas elevações)`; `O que registas`: the five `TIPOS` labels (default `Peso e repetições`); buttons `Cancelar`, `Guardar`. Validation `Dá um nome ao exercício`. New id `c-{uid}`.

---

## 7. Medidas (route `medidas`)

### 7.1 Fields (`CAMPOS_MED`, in this order)
| key | label | unit |
|---|---|---|
| `peso` | `Peso` | `kg` |
| `gordura` | `Gordura` | `%` |
| `cintura` | `Cintura` | `cm` |
| `peito` | `Peito` | `cm` |
| `anca` | `Anca` | `cm` |
| `braco` | `Braço` | `cm` |
| `coxa` | `Coxa` | `cm` |
| `gemeo` | `Gémeo` | `cm` |

Record: `{ id, data (epoch ms, saved at 12:00 local of the chosen date), notas, <any subset of the fields> }`. Records kept sorted by `data` ascending.

### 7.2 Body weight used in volume (`pesoEm(ms)`)
Walking records in date order, ignoring those without `peso`: result = the last `peso` whose `data ≤ ms + 24 h`; if none, the first `peso` ever recorded; if none at all, null.
`volTotal(x, s, peso)`: only for types `kg`, `pc`, `reps`; `extra = (tipo == reps ? 0 : s.kg || 0)`; `corp = x.pctCorp × peso` if both present else 0; result `(extra + corp) × (s.reps || 0)`. Other types → 0.

### 7.3 PR count of a workout (stored as `prs`)
For each exercise of the workout: best done non-warm-up set by `principal`; it counts as a record if > 0, the exercise had been done in an earlier workout (start < this start, different id), and it beats the best of all earlier workouts (sets with `feito ≠ false`, non-warm-up). `prs` = number of exercises with a record.

### 7.4 Screen
- `Voltar` button (back; fallback route is `exercicios` — generic "voltar" action).
- Title `Medidas`; subtitle `O teu peso mais recente entra no volume dos exercícios de peso corporal.`
- "Used" fields = fields that appear in at least one record.
- If any used: number tiles, one per used field: big `{fmtN(último,1)}` + small ` {unidade}`, label `{Campo}` + (if variation) ` · {variação}`. Variation (needs ≥ 2 records with that field; compares the last two): `+{fmtN(|d|,1)} desde {fDataAno(data do penúltimo)}` or `−{…} desde …` (U+2212); zero difference → `igual ao registo anterior`.
- Form card, title `Novo registo` or `Editar registo`:
  - `Data` (date picker; default today local, or record's date when editing).
  - One decimal field per measurement labelled `{Campo} ({unidade})`; value when editing; placeholder = latest known value of that field.
  - `Notas` with placeholder `Opcional (ex.: em jejum, de manhã)`.
  - Buttons: `Cancelar` (edit mode only; exits edit mode) and primary `Guardar`.
  - Save: numbers accept comma or dot; at least one field required, else toast `Preenche pelo menos uma medida`. Invalid date → now. Upsert by id; toast `Medidas guardadas`; exit edit mode.
- Chart card (if any used): tabs one per used field (default `peso`, or the first used field if `peso` unused); chart with the field's unit; needs ≥ 2 records with that field else `O gráfico aparece a partir do segundo registo.` No record marker.
- Section `Registos`, newest first: card with **`{fDataAno(data)}`** and `{Campo} {fmtN(v,1)} {unidade}` joined by ` · ` + ` · {notas}`; buttons `Editar` (fills the form, scrolls to top) and `Apagar` (red; confirm `Apagar este registo de medidas?` → `Apagar`).
- Nothing recorded: `Ainda não tens registos. Começa pelo peso: é o que entra no volume dos treinos.`

---

## 8. Definições (route `definicoes`)

### 8.1 Stored settings (`DEF`, doc id `geral`)
| key | default | meaning |
|---|---|---|
| `cor` | `''` (= orange `#c63f0b`) | accent colour hex |
| `tema` | `'auto'` | `auto` / `claro` / `escuro` |
| `descanso` | `90` | default rest (s) for exercises newly added to routines/workouts with no history |
| `incKg` | `2.5` | suggested weight increase |
| `sugestoes` | `true` | progression suggestions |
| `som` | `true` | beep at end of rest |
| `vibrar` | `true` | vibrate at end of rest |
| `ecra` | `true` | keep screen on during workout |
| `notif` | `true` | ongoing rest notification |

Persistence: cached locally (key `definicoes`) for instant theming at start, and saved to the server (`PUT definicoes/geral`) debounced 400 ms after each change. On load, server values override defaults. Local cache is cleared on logout, login and account deletion.

Accent application: if a colour is set, accent = that colour, accent-faint = 16 % mix with background, on-accent text = `#1b1916` if luminance `(0.299R + 0.587G + 0.114B)/255 > 0.6` else `#ffffff`.

### 8.2 Screen
- `Voltar` (back; fallback Exercícios).
- Title `Definições`.
- Card → Perfil: **`Perfil`**, meta `{nome do perfil ou @utilizador} · dados pessoais, palavra-passe e sessão`.
- Admin only, card → Contas: **`Contas`**, meta `Gerir as contas dos outros e a criação de contas novas`.
- Card `Cor de destaque`: 8 swatches (aria/title = name) + custom colour picker (`Outra cor`):
  `''` `Laranja` (shown as #c63f0b), `#d7263d` `Vermelho`, `#d6336c` `Rosa`, `#7b4fd6` `Roxo`, `#2563eb` `Azul`, `#0e9f9a` `Turquesa`, `#2f9e44` `Verde`, `#c98a00` `Mostarda`. Selected swatch marked.
- Card `Tema`: tabs `Automático`, `Claro`, `Escuro`.
- Card `Treino`:
  - `Descanso por defeito nos exercícios novos`: select of `0, 30, 45, 60, 75, 90, 120, 150, 180, 240, 300` s, labels `fmtDesc` (`0:30`, `1:30`, …) and `Sem descanso` for 0.
  - `Aumento de peso sugerido`: `0,5 kg`, `1 kg`, `1,25 kg`, `2 kg`, `2,5 kg`, `5 kg`.
  - Checkboxes (title + optional description):
    - `Sugerir quando subir o peso ou as repetições` — `Aparece quando chegas ao topo das repetições da rotina em todas as séries, duas vezes seguidas.`
    - `Som no fim do descanso`
    - `Vibrar no fim do descanso` — `Só em telemóveis Android.`
    - `Notificação com o tempo de descanso` — one of: `Só funciona pelo endereço https do Tailscale (guia 4).` (notifications unsupported) / `Bloqueaste as notificações: ativa-as nas definições do Chrome para este site.` (denied) / `Mostra a contagem quando sais da aplicação ou bloqueias o ecrã, com +15 s e Saltar.` Turning it on requests notification permission. Native: request POST_NOTIFICATIONS; adapt the description for "denied" to Android settings.
    - `Manter o ecrã ligado durante o treino` — `Funciona com a aplicação instalada ou com o ajuste do Chrome.`
- Card → Medidas: **`Medidas e peso corporal`**, meta `Peso atual: {fmtKg(p)} kg` or `Ainda sem peso registado` (p = `pesoEm(now)`).
- Backups and import/export (§8.3).
- Section `Aplicação`: card `Para a teres com ícone próprio, no telemóvel ou no computador.` + button `Como instalar` (§8.4). Native: drop this section (not applicable) or keep only if the spec owner decides.

### 8.3 Backups, CSV export, Hevy import
- Section `Cópias de segurança`, card text:
  - non-admin: `O servidor faz uma cópia de tudo todas as noites.`
  - admin, state not yet loaded: `O servidor faz uma cópia todas as noites às 03:30.`
  - admin, loaded (multi-line): `Todas as noites às 03:30.` / `No portátil: {quando(local)}` / disk line / (if configured) GitHub line. `quando(seg)` = `{fDataAno}, {fHora}` or `nunca`.
    - disk not configured: `Disco externo: **por configurar** (guia 3 no repositório)`
    - disk error: `Disco externo: **{erro}**` (red) + ` · última cópia {quando}` if any
    - ok: `Disco externo: {quando}` + ` · {livre} livres` where livre = `{fmtN(b/1e12,1)} TB` if ≥ 1e12 bytes else `{fmtN(b/1e9,0)} GB`
    - GitHub: `GitHub: **falhou** ({erro})` (red) or `GitHub: {quando}`
  - `Podes também descarregar uma cópia dos teus dados para guardares noutro sítio, ou repor uma cópia.`
  - Buttons `Descarregar cópia` (GET `/api/exportar`, file `bigorna-copia-AAAA-MM-DD.json`, JSON `{formato:"treinos-v1", conta, exportado:"AAAA-MM-DD HH:MM", rotinas, treinos, exercicios, medidas, definicoes, ativo, agora}`) and `Repor cópia` (pick `.json`; confirm `Repor a cópia de {exportado ou "data desconhecida"}? Treinos, rotinas e exercícios com o mesmo identificador são substituídos; os outros mantêm-se.` → `Repor` (accent); POST `importar`; reload; toast `Cópia reposta`; on error toast `Ficheiro inválido: {mensagem}`). Server accepts `treinos-v1` or `treinos-v2` (full-server backup; uses the part whose `nome` = current user, else error `Esta cópia não tem dados da tua conta`); other → `Ficheiro de cópia inválido`. Docs with ids not matching `^[A-Za-z0-9_-]{1,64}$` are skipped; others upserted.
- Section `Exportar para folha de cálculo`, card: `Ficheiros CSV que abrem no Excel ou no Google Sheets. O dos treinos usa as mesmas colunas do Hevy, por isso também serve para levar os dados para outra aplicação.` Buttons `Treinos (CSV)` and `Medidas (CSV)` (§9).
- Section `Importar do Hevy`, card: `No Hevy: Perfil → Definições → Exportar e importar dados → Exportar treinos. Escolhe aqui o ficheiro **workouts.csv**. Podes importar várias vezes: os treinos repetidos são atualizados, não duplicados.` Primary button `Escolher ficheiro do Hevy` (accepts `.csv`) (§10).

### 8.4 Install help (web only; listed for completeness)
Dialog `Como instalar` with `Fechar`, optional `Instalar agora`, sections `Telemóvel Android (Chrome)`, `Computador (Chrome ou Edge)`, Tailscale/flags instructions; toast `Aplicação instalada`. Not needed in the native app.

---

## 9. CSV export

Common: UTF-8 with BOM (`﻿`) prefix, CRLF line endings, a trailing CRLF after the last row. Cell quoting: empty/null → empty; if the text contains `"`, `,`, LF or CR, wrap in double quotes and double inner quotes. Numbers are written in JS `String(number)` form: dot decimal, no thousands separators, integers without `.0` (port carefully from Kotlin doubles). File names use today's local date: `treinos-AAAA-MM-DD.csv`, `medidas-AAAA-MM-DD.csv`. Native: write via Storage Access Framework (`ACTION_CREATE_DOCUMENT`) or share sheet.

### 9.1 Treinos CSV — exact columns (Hevy-compatible)
```
title,start_time,end_time,description,exercise_title,superset_id,exercise_notes,set_index,set_type,weight_kg,reps,distance_km,duration_seconds,rpe,set_notes,muscle_group
```
One row per set. Workouts from oldest to newest; within each, exercises and sets in order.
| column | value |
|---|---|
| title | workout name |
| start_time | local `AAAA-MM-DD HH:MM:00` of `início` |
| end_time | same for `fim` (or `início` if missing) |
| description | workout notes or empty |
| exercise_title | exercise display name (Portuguese; `Exercício removido` if unknown) |
| superset_id | empty if not in a superset; else 0-based index of the superset in order of first appearance within the workout |
| exercise_notes | per-workout exercise note |
| set_index | 0-based index of the set within that exercise block (warm-ups included) |
| set_type | `N`→`normal`, `A`→`warmup`, `F`→`failure`, `D`→`dropset` (unknown → `normal`) |
| weight_kg | `kg` (for `pc` this is the extra load) or empty |
| reps | `reps` or empty |
| distance_km | `km` or empty |
| duration_seconds | `seg` if present; else `round(min × 60)` if `min` present; else empty |
| rpe | `rpe` or empty |
| set_notes | set note |
| muscle_group | exercise group (Portuguese) or empty |

Workouts with zero exercises produce no rows.

### 9.2 Medidas CSV
Header: `data,Peso (kg),Gordura (%),Cintura (cm),Peito (cm),Anca (cm),Braço (cm),Coxa (cm),Gémeo (cm),notas`
Rows in date order ascending: `AAAA-MM-DD` (local date of `data`), each field raw number or empty, notes.

---

## 10. Hevy CSV import

### 10.1 CSV parser
- RFC-4180-like: `"` toggles quoted mode; `""` inside quotes = literal quote; `,` separates; `\n`, `\r` or `\r\n` end a row (outside quotes). Final row added if non-empty.
- First row = header; each header trimmed and a leading BOM removed.
- Data rows with fewer than 2 cells are skipped; missing cells = `''`. Rows become maps header → value.

### 10.2 Date parsing (`dataHevy`)
Accepts, in this order (local time):
1. `Mon D, YYYY, H:MM [AM|PM]` — regex `([A-Za-z]{3})[a-z]*\.?\s+(\d{1,2}),?\s+(\d{4}),?\s+(\d{1,2}):(\d{2})\s*([AaPp][Mm])?` (e.g. `Nov 26, 2026, 7:06 AM`)
2. `D Mon YYYY, HH:MM [AM|PM]` — `(\d{1,2})\s+([A-Za-z]{3})[a-z]*\.?\s+(\d{4}),?\s+(\d{1,2}):(\d{2})\s*([AaPp][Mm])?` (e.g. `26 Nov 2026, 07:06`)
3. otherwise ISO / anything `Date.parse` accepts; failure → null.
Month table (first 3 letters, lower-case, EN + PT): jan, feb/fev, mar, apr/abr, may/mai, jun, jul, aug/ago, sep/set, oct/out, nov, dec/dez. Unknown month → null. 12-hour: PM and h < 12 → +12; AM and h = 12 → 0.

### 10.3 Conversion rules
For each row:
- `ini = dataHevy(start_time)`, `titulo = trim(exercise_title)`. If either missing → row ignored (`ignoradas++`).
- Workout key = `title + "|" + start_time` (raw strings). New workout: `id = "h" + hash(key)`, `nome = trim(title)` or `Treino`, `inicio = ini`, `fim = max(dataHevy(end_time) or ini + 1 h, ini + 60 s)`, `notas = description`, `importado: "hevy"`.
- Hash (must be bit-exact for dedupe): `h = 5381`; for each UTF-16 code unit `c`: `h = ((h × 33 as 32-bit int multiply) XOR c) as unsigned 32-bit`; output `h` in base 36 lower-case.
- Exercise id: if `titulo` is a key of the `HEVY` table (exact, case-sensitive match) → `"b-" + HEVY[titulo]`. Otherwise `"c-hevy-" + slug(titulo)` where slug = lower-case, NFD, strip combining marks, runs of non `[a-z0-9]` → `-`, trim leading/trailing `-`, max 50 chars. If no custom exercise with that id exists yet, a new one is queued: `{id, nome: titulo, grupo: "Outro", equip: "Outro", tipo: inferred}`.
- Superset: `ss = "h" + superset_id` when the column is non-empty, else null.
- Exercise blocks: a new block starts when the previous block of this workout has a different `exercise_title` or a different superset id; otherwise the set is appended. New block: `{exId, nota: exercise_notes, descanso: 90, ss, series: []}`.
- Set: `tipo` = `normal`→`N`, `warmup`→`A`, `failure`→`F`, `dropset`→`D`, anything else `N`; `feito: true`. Numbers parsed with comma-or-dot:
  - `kg` set only if weight non-zero;
  - `reps` set if present (0 kept);
  - if distance non-zero: `km = distance` and, if duration non-zero, `min = round(duration/6)/10` (minutes, 1 decimal); else if duration non-zero: `seg = duration`;
  - `rpe` if non-zero.
- Inferred type of new custom exercises from all their sets: any `km` → `dist`; else any set with `seg` and no `reps` → `tempo`; else all sets have `kg` → `kg`; else `pc`.
- After all rows: superset normalisation per workout (consecutive exercises sharing the same `ss` form a superset; a lone `ss` becomes null; ids are regenerated).

### 10.4 "Weighted" variants rules
- Pull-ups, chin-ups, push-ups and diamond push-ups with weight are separate exercises (`Pull Up (Weighted)`→`elevacoes-peso`, `Chin Up (Weighted)`→`elevacoes-supinadas-peso`, `Push Up (Weighted)`→`flexoes-peso`, `Weighted Diamond Push Up`→`flexoes-diamante-peso`; all type `kg`).
- All other `(Weighted)` variants listed in the table map to the same exercise as the unweighted version; the load goes into the `kg` field (shown as `+kg` for `pc` exercises): `Lying Neck Curls (Weighted)`, `Lying Neck Extension (Weighted)`, `Russian Twist (Weighted)`/`(Bodyweight)`, `Sissy Squat (Weighted)`, `Sit Up (Weighted)`.
- Weighted variants not in the table fall into the custom-exercise path.

### 10.5 Name mapping table (`HEVY`, 87 entries; ids get prefix `b-`)
| Hevy `exercise_title` | app exercise id |
|---|---|
| Assisted Pistol Squats | b-pistol-assistido |
| Behind The Head Pull Up | b-elevacoes-atras |
| Bent Over Row (Barbell) | b-remada-curvada-barra |
| Bent Over Row (Dumbbell) | b-remada-curvada-halteres |
| Bicep Curl (Barbell) | b-curl-barra |
| Bicep Curl (Dumbbell) | b-curl-halteres |
| Bicep Curl (Band) | b-curl-elastico |
| Bulgarian Split Squat (Dumbbell) | b-agachamento-bulgaro |
| Bulgarian Split Squat | b-agachamento-bulgaro |
| Chest Fly (Dumbbell) | b-aberturas-halteres |
| Chin Up | b-elevacoes-supinadas |
| Chin Up (Weighted) | b-elevacoes-supinadas-peso |
| Concentration Curl | b-curl-concentrado |
| Crunch | b-abdominal-crunch |
| Dead Hang | b-suspensao-barra |
| Decline Push Up | b-flexoes-declinadas |
| Diamond Push Up | b-flexoes-diamante |
| Weighted Diamond Push Up | b-flexoes-diamante-peso |
| Dumbbell Row | b-remada-halter |
| Good Morning (Barbell) | b-good-morning-barra |
| Hammer Curl (Dumbbell) | b-curl-martelo |
| Inverted Row | b-remada-invertida |
| Lateral Raise (Dumbbell) | b-elevacao-lateral |
| Lateral Raise (Band) | b-elevacao-lateral-elastico |
| Low Row (Suspension) | b-remada-suspensao |
| Lying Neck Curls | b-pescoco-flexao |
| Lying Neck Curls (Weighted) | b-pescoco-flexao |
| Lying Neck Extension | b-pescoco-extensao |
| Lying Neck Extension (Weighted) | b-pescoco-extensao |
| Overhead Press (Dumbbell) | b-press-ombros-halteres |
| Overhead Press (Barbell) | b-press-militar-barra |
| Arnold Press (Dumbbell) | b-press-arnold |
| Pike Pushup | b-flexoes-pike |
| Plank | b-prancha |
| Pull Up | b-elevacoes |
| Pull Up (Weighted) | b-elevacoes-peso |
| Pull Up (Assisted) | b-elevacoes-assistidas |
| Push Up | b-flexoes |
| Push Up (Weighted) | b-flexoes-peso |
| Push Up (Knees) | b-flexoes-joelhos |
| Rear Delt Reverse Fly (Dumbbell) | b-aberturas-invertidas |
| Ring Dips | b-fundos-argolas |
| Chest Dip | b-fundos-paralelas |
| Bench Dip | b-fundos-banco |
| Romanian Deadlift (Barbell) | b-peso-morto-romeno-barra |
| Romanian Deadlift (Dumbbell) | b-peso-morto-romeno-halteres |
| Deadlift (Barbell) | b-peso-morto-barra |
| Russian Twist (Weighted) | b-russian-twist |
| Russian Twist (Bodyweight) | b-russian-twist |
| Scapular Pull Ups | b-elevacoes-escapulares |
| Seated Palms Up Wrist Curl | b-curl-pulso |
| Seated Wrist Extension (Barbell) | b-extensao-pulso-barra |
| Shrug (Dumbbell) | b-encolhimento-halteres |
| Side Plank | b-prancha-lateral |
| Single Arm Leaning Lateral Raise | b-elevacao-lateral-inclinada |
| Single Arm Tricep Extension (Dumbbell) | b-extensao-triceps-um-braco |
| Sissy Squat (Weighted) | b-sissy-squat |
| Sissy Squat | b-sissy-squat |
| Sit Up (Weighted) | b-sit-up |
| Sit Up | b-sit-up |
| Skullcrusher (Barbell) | b-testa-barra |
| Skullcrusher (Dumbbell) | b-testa-halteres |
| Squat (Barbell) | b-agachamento-barra |
| Squat (Bodyweight) | b-agachamento-livre |
| Goblet Squat | b-agachamento-goblet |
| Standing Calf Raise (Barbell) | b-gemeos-barra |
| Standing Calf Raise (Dumbbell) | b-gemeos-pe |
| Superman | b-superman |
| Triceps Extension (Dumbbell) | b-extensao-triceps-halter |
| Triceps Kickback (Dumbbell) | b-kickback |
| Zottman Curl (Dumbbell) | b-curl-zottman |
| Hip Thrust (Barbell) | b-hip-thrust-barra |
| Glute Bridge | b-ponte-gluteos |
| Lunge (Dumbbell) | b-lunge-halteres |
| Lunge | b-lunge-livre |
| Bench Press (Dumbbell) | b-supino-halteres |
| Bench Press (Barbell) | b-supino-barra |
| Incline Bench Press (Dumbbell) | b-supino-inclinado-halteres |
| Kettlebell Swing | b-kettlebell-swing |
| Leg Raise Parallel Bars | b-elevacao-pernas |
| Lying Leg Raise | b-elevacao-pernas |
| Mountain Climber | b-mountain-climbers |
| Burpee | b-burpees |
| Jumping Jack | b-polichinelos |
| Jump Rope | b-saltar-corda |
| Running | b-corrida |
| Walking | b-caminhada |

### 10.6 Confirmation dialog and dedupe
- Parse error → toast `Não consegui ler o ficheiro: {mensagem}`. No workouts → toast `Não encontrei treinos neste ficheiro. Confirma que é o workouts.csv do Hevy.`
- Dialog `Importar do Hevy`:
  - tiles `{n}` / `treinos`, `{distinct exIds}` / `exercícios`, `{total sets}` / `séries`;
  - `De {fDataAno(min início)} a {fDataAno(max início)}.` + if some ids already exist: ` {r} destes treinos já tinham sido importados e vão ser atualizados, sem duplicar.`
  - meta: if new exercises: `{k} exercícios não estão na biblioteca e vão ser criados com o nome do Hevy: {nomes, separados por ", "}. Depois podes editá-los em Exercícios.` else `Todos os exercícios foram reconhecidos e associados aos da biblioteca.`; always ` Elevações e flexões com peso ficam como exercícios separados das versões sem peso.`; if ignored rows: ` {k} linhas sem data ou exercício foram ignoradas.`
  - Routine suggestions: imported workouts whose start is within 60 days before the latest imported start (strictly greater than `max − 60 d`), newest first, one per distinct name, excluding names that already exist as routines. Label `Criar rotinas a partir dos treinos dos últimos 60 dias`, then one checkbox each (checked by default): `{nome} ({n} exercícios)`.
  - Buttons `Cancelar`, primary `Importar`.
- On Importar: toast `A importar…`; add new custom exercises; replace any existing workouts with the same id (dedupe = same `title|start_time`), merge, sort newest first; recompute `prs` of each imported workout against the merged history (§7.3).
- Routines created from ticked suggestions: `nome` = workout name, `notas` = `Criada a partir do Hevy.`, `ordem = currentRoutineCount + k`; per exercise: `series` = number of non-warm-up sets (or all if none), `u` = first Normal set, else first non-warm-up, else first set; `reps = String(u.reps ?? u.seg ?? '')`; `kg = u.kg ?? null` only if exercise type is `kg`, else null; `descanso: 90`; `ss` kept.
- One POST `importar` with `{formato:"treinos-v1", exercicios: novos, treinos, rotinas}` (server upsert by id). Reload everything. Toast `Importados {n} treinos` + ` e {k} rotinas` if any + `.`. On failure reload and re-render.

---

## 11. Perfil, Contas, Bem-vindo, Entrar

### 11.1 Profile form (shared by Perfil and Bem-vindo)
| field | control | stored key | rules |
|---|---|---|---|
| `Nome` | text, max 60, placeholder `Como queres ser tratada/o` | `nome` | trimmed |
| `Sexo` | select: `Não indicar` (empty), `Feminino`, `Masculino`, `Outro`, `Prefiro não dizer` | `sexo` | |
| `Data de nascimento` + ` ({n} anos)` live | date, max today | `nascimento` (`AAAA-MM-DD`) | age shown if 0–129 |
| `Altura (cm)` | decimal | `altura` | 50–260, else toast `A altura deve estar entre 50 e 260 cm` |
| `Objetivo principal` | select: `Não indicar`, `Ganhar força`, `Ganhar massa muscular`, `Perder gordura`, `Melhorar a resistência`, `Manter a forma e a saúde` | `objetivo` | |
| `Experiência de treino` | select: `Não indicar`, `Iniciante (menos de 1 ano)`, `Intermédio (1 a 3 anos)`, `Avançado (mais de 3 anos)` | `experiencia` | |

Server sanitising: strings trimmed and cut to nome 60, sexo 30, nascimento 10 (must match `\d{4}-\d{2}-\d{2}`), objetivo 60, experiencia 30; empty strings dropped; altura kept only if numeric in [50, 260], rounded to 1 decimal. Age = full years, birthday-aware.

### 11.2 Perfil (route `perfil`)
- `Voltar` (back; fallback Definições).
- Title `Perfil`; subtitle `@{utilizador}` + ` · conta principal` (admin) + ` · desde {fDataAno(criado)}`.
- Card `Sobre ti`, meta `Tudo opcional. Só tu vês estes dados.`, the form, button `Guardar` → toast `Perfil guardado`.
- Card → Medidas: **`Medidas e peso corporal`**, meta `Peso atual: {kg} kg` or `Ainda sem medidas registadas`.
- Section `Conta`:
  - Card `Mudar a palavra-passe`: `Palavra-passe atual`, `Nova palavra-passe (mínimo 8 caracteres)`, `Repete a nova palavra-passe` (all password fields with show/hide eye toggle, aria `Mostrar palavra-passe` / `Esconder palavra-passe`); button `Mudar palavra-passe`. Validation toasts: `Preenche a palavra-passe atual e a nova`, `A nova palavra-passe tem de ter pelo menos 8 caracteres`, `As duas palavras-passe novas não são iguais`. Server errors: `A palavra-passe atual está errada.`, `Demasiadas tentativas. Espera 15 minutos.`, `A palavra-passe é demasiado comprida.` (> 200), `A palavra-passe não pode ser igual ao nome de utilizador.`. Success toast `Palavra-passe mudada. As outras sessões foram terminadas.`
  - Card `Sessão`: `Se entraste num telemóvel ou computador que não é teu, termina lá a sessão, ou termina-a aqui em todos os outros.` Buttons `Terminar sessão` (confirm `Terminar a sessão neste dispositivo?` → `Terminar sessão` (accent); POST `sair`, clear local settings, go to login) and `Terminar nos outros dispositivos` (toast `Terminadas {n} sessão|sessões` or `Não havia outras sessões abertas`).
  - Non-admin only, card `Apagar conta`: `Apaga a conta e todos os teus treinos, rotinas e medidas. Não dá para desfazer: se quiseres guardar os dados, descarrega primeiro uma cópia em Definições.` Button (red) `Apagar a minha conta` → dialog `Apagar a conta` / `Todos os teus treinos, rotinas e medidas vão ser apagados. Escreve a tua palavra-passe para confirmar.` + password field + `Cancelar` / (red) `Apagar tudo`. Errors: `Palavra-passe errada.`, `A conta principal não pode ser apagada.`, `Demasiadas tentativas. Espera 15 minutos.` Success → clear local settings → login screen.

### 11.3 Contas (route `contas`, admin only)
- Non-admin: `Só a conta principal pode gerir contas.`
- `Voltar` (fallback Definições). Title `Contas`; subtitle `{n} conta|contas` or `A carregar…`. Load error → toast with message.
- Checkbox card `Permitir criar contas novas` — `Desliga quando os teus amigos já tiverem conta. Quem já tem conta continua a entrar normalmente.` Change → PUT `registos {abertos}`; toast `Já se podem criar contas novas` / `Criação de contas novas fechada`; revert checkbox on failure.
- One card per account (ordered by id): **`@{nome}`** + (admin) ` · conta principal (tu)`; meta `{n} treino|treinos · criada a {fDataAno(criado)|nunca} · última entrada {fDataAno(visto)|nunca}` (`visto` = most recent session activity).
  - Non-admin rows: `Nova palavra-passe` → confirm `Criar uma palavra-passe temporária para @{nome}? A atual deixa de funcionar e a pessoa sai de todos os dispositivos.` → `Criar` (accent) → dialog `Palavra-passe temporária` / `Dá esta palavra-passe a **@{nome}**:` / big `{senha}` (format `xxxx-xxxx-xxxx`, 3 groups of 4 hex chars) / `Depois de entrar, a pessoa deve mudá-la em Definições → Perfil. Esta palavra-passe não volta a aparecer.` / `Feito`.
  - `Apagar` (red) → confirm `Apagar a conta @{nome} e todos os treinos dessa pessoa? Não dá para desfazer.` → `Apagar conta`; toast `Conta apagada`. Error `Conta não encontrada`.
- Footer: `Se alguém se esquecer da palavra-passe, carrega em **Nova palavra-passe**: aparece uma palavra-passe temporária para lhe dares. Depois de entrar, a pessoa muda-a em Definições → Perfil.`

### 11.4 Bem-vindo (route `bemvindo`, opened right after sign-up)
- Title `Olá, {nome do perfil ou utilizador}!`; subtitle `Conta-nos um pouco sobre ti. É tudo opcional e podes mudar mais tarde em Definições → Perfil.`
- Card `Sobre ti` with the profile form.
- Only if the user has no measurements: card `Medidas iniciais` / `Ficam como o primeiro registo em Medidas, para veres a evolução. O peso entra no volume dos exercícios de peso corporal.` + the 8 measurement fields `{Campo} ({unidade})`.
- Buttons `Saltar` (back; fallback Rotinas) and primary `Guardar e começar`: save profile (altura validation), then if any measurement filled save a record `{data: now, notas: "Medidas iniciais", …}`; toast `Perfil guardado`; back (fallback Rotinas).

### 11.5 Entrar / Criar conta (login screen, `entrar.html`)
- Window title `Entrar · BIGorna`. Logo + `BIG`**orna** wordmark.
- Tabs `Entrar` / `Criar conta`.
- Fields: `Nome de utilizador` (no autocapitalise/autocorrect; trimmed and lower-cased on submit), `Palavra-passe` (eye toggle). Create mode adds hint under name `3 a 30 caracteres: letras sem acentos, números, ponto, hífen ou _. É com ele que entras.`, hint under password `Pelo menos 8 caracteres. Uma frase curta é mais fácil de lembrar e mais segura.`, and field `Repete a palavra-passe`.
- Submit button text `Entrar` / `Criar conta`; disabled while waiting.
- Intro message (create mode): if no accounts exist yet: `Ainda não há contas. Esta será a conta principal: fica com todos os treinos que já estão na aplicação e pode gerir as contas dos outros.`; if registrations closed: `A criação de contas novas está fechada. Pede a quem gere a BIGorna para a abrir.`
- On open: if already signed in → go to app. `GET registo` → `{abertos, primeira}`: if `primeira`, hide tabs and force create mode; else if not `abertos`, hide the `Criar conta` tab.
- Client validation (error text below button): `Preenche o nome de utilizador e a palavra-passe.`; create: `O nome de utilizador deve ter 3 a 30 caracteres: letras sem acentos, números, ponto, hífen ou _.` (regex `^[a-z0-9._-]{3,30}$`), `A palavra-passe tem de ter pelo menos 8 caracteres.`, `As duas palavras-passe não são iguais.`
- Server errors shown verbatim: `Nome de utilizador ou palavra-passe errados.`, `Demasiadas tentativas erradas. Espera 15 minutos e tenta outra vez.` (5 failures per name or 20 per address in 15 min → 15 min block), `A criação de contas novas está fechada. Pede a quem gere a BIGorna para a abrir.`, `Foram criadas demasiadas contas a partir daqui. Tenta mais tarde.`, `Esse nome de utilizador já existe. Escolhe outro.`, `A palavra-passe não pode ser igual ao nome de utilizador.`, `A palavra-passe é demasiado comprida.`; fallback `Não foi possível entrar.`; network: `Sem ligação ao servidor.`
- Success: clear local settings cache; login → app (default route); sign-up → `#bemvindo`. Session cookie lasts 180 days. The first account becomes admin (id 1) and owns pre-existing data.

---

## 12. Exercise library (`biblioteca.js`) — must be ported verbatim as Kotlin data

### 12.1 Structure
- `GRUPOS` (15, in order): `Peito`, `Costas`, `Ombros`, `Bíceps`, `Tríceps`, `Antebraço`, `Quadríceps`, `Posteriores`, `Glúteos`, `Gémeos`, `Abdominais`, `Pescoço`, `Cardio`, `Corpo inteiro`, `Outro`.
- `EQUIPAMENTOS` (10, in order): `Halteres`, `Barra`, `Kettlebell`, `Elástico`, `Peso corporal`, `Banco`, `Suspensão`, `Máquina`, `Polia`, `Outro`.
- `BIBLIOTECA`: **126** entries, each a tuple `[slug, nome, grupo, equip, tipo]` mapped to `{ id: "b-" + slug, nome, grupo, equip, tipo, base: true, pctCorp: PCT_CORPORAL[slug] || 0 }`. Keep the source order (lists are sorted by name at display time). Slugs/names must be byte-identical (ids are stored in user data and in the Hevy table).
  - Per group: Peito 15, Costas 19, Ombros 12, Bíceps 7, Tríceps 10, Antebraço 4, Quadríceps 15, Posteriores 7, Glúteos 9, Gémeos 3, Abdominais 11, Cardio 7, Corpo inteiro 5, Pescoço 2 (none in `Outro`).
  - Per type: `kg` 63, `pc` 31, `reps` 20, `tempo` 7, `dist` 5.
  - Per equipment: Peso corporal 40, Halteres 37, Elástico 16, Barra 14, Máquina 6, Kettlebell 5, Outro 4, Suspensão 2, Banco 1, Polia 1.
  - Note: `burpees` sits under the "Cardio" comment but its group is `Corpo inteiro`.
- `PCT_CORPORAL` (26 entries; fraction of body weight lifted, used in volume): flexoes .65, flexoes-peso .65, flexoes-joelhos .5, flexoes-inclinadas .55, flexoes-declinadas .7, flexoes-diamante .65, flexoes-diamante-peso .65, flexoes-pike .7, elevacoes 1, elevacoes-peso 1, elevacoes-supinadas 1, elevacoes-supinadas-peso 1, elevacoes-atras 1, elevacoes-assistidas .7, elevacoes-escapulares 1, fundos-paralelas 1, fundos-argolas 1, fundos-banco .7, remada-invertida .6, remada-suspensao .6, agachamento-livre .85, agachamento-salto .85, lunge-livre .85, pistol-assistido .85, sissy-squat .85, gemeos-uma-perna 1.
- `HEVY` map: 87 entries (§10.5); all targets exist in the library.
- `ROTINAS_EXEMPLO` (§12.5).
- Custom exercises live in the database (ids `c-…`, or `c-hevy-…` from import), same fields plus optional `apagado: true` (soft delete: hidden from lists/pickers, still resolvable for old workouts). Unknown ids resolve to `{nome: "Exercício removido", grupo: "", equip: "", tipo: "kg"}`.

Suggested Kotlin: `data class Exercicio(val id: String, val nome: String, val grupo: String, val equip: String, val tipo: Tipo, val base: Boolean, val pctCorp: Double, val apagado: Boolean = false)`, `enum class Tipo { kg, pc, reps, tempo, dist }`; generate `Biblioteca.kt` mechanically from the JS file to avoid typos.

### 12.2 Types (`TIPOS` labels)
`kg` `Peso e repetições`; `pc` `Peso corporal + carga extra (opcional)`; `reps` `Só repetições`; `tempo` `Tempo`; `dist` `Distância e tempo`.
Set columns per type: kg → `kg`, `Reps`; pc → `+kg` (optional), `Reps`; reps → `Reps`; tempo → `Seg`; dist → `km`, `Min`.

### 12.3 Set types
`N` `Normal` (shown as running number), `A` `Aquecimento`, `F` `Até à falha`, `D` `Drop set`.

### 12.4 Shared formulas
- `e1rm(s)` = 0 unless kg and reps; reps = 1 → kg; else `kg × (1 + reps/30)` (Epley).
- `principal(tipo, s)`: kg → e1rm; pc → `kg×1000 + reps`; reps → reps; tempo → seg; dist → km.
- `textoSerie(tipo, s)`: kg → `{fmtKg(kg??0)} kg × {reps??0}` (empty if both null); reps → `{reps} reps`; pc → `{reps} reps` + ` +{fmtKg(kg)} kg` if kg; tempo → `{seg} s`; dist → `{fmtN(km??0)} km · {fmtN(min??0)} min`.

### 12.5 Example routines
| name | exercises (id, sets, reps/seconds) |
|---|---|
| `Corpo inteiro A` | agachamento-goblet 3×10, supino-halteres 3×10, remada-halter 3×10, hip-thrust-halter 3×12, prancha 3×40 |
| `Corpo inteiro B` | peso-morto-romeno-halteres 3×10, press-ombros-halteres 3×10, agachamento-bulgaro 3×8, puxada-elastico 3×12, elevacao-pernas 3×12 |
| `Superior` | supino-halteres 4×8, remada-curvada-halteres 4×10, press-ombros-halteres 3×10, elevacao-lateral 3×12, curl-halteres 3×12, extensao-triceps-halter 3×12 |
| `Inferior` | agachamento-goblet 4×10, peso-morto-romeno-halteres 4×10, lunge-halteres 3×10, hip-thrust-halter 3×12, gemeos-pe 3×15, prancha 3×45 |
(all ids prefixed `b-`; reps stored as strings.)

---

## 13. Verbatim user-visible strings by screen

### Navigation / global
`Treino`, `Rotinas`, `Histórico`, `Progresso`, `Exercícios`, `Definições` (gear aria), `BIGorna`, `● BIGorna`, `Treino em curso: `, `A carregar…`, `Sem ligação ao servidor`, `Confirma que o portátil está ligado e que estás na rede de casa.`, `Tentar outra vez`, `Voltar`, `Cancelar`, `Confirmar`, `Fechar`, `Não foi possível guardar: {msg}`, `sessão expirada`, `Exercício removido`.

### Treinar home
`Treinar`, `{hoje} · 1 treino esta semana` / `{n} treinos esta semana`, `Começar treino vazio`, `As minhas rotinas`, `Gerir`, `Último treino`, `Ver todos`, `Já tens um treino em curso. Queres descartá-lo e começar outro?`, `Descartar e começar`, `Treino` (default name).

### Rotinas
`Rotinas`, `{n} rotina, sem limite` / `{n} rotinas, sem limite`, `Arrasta pela pega ou usa as setas`, `Ordenar`, `Concluído`, `Nova rotina`, `Opções da rotina`, `•••`, `Começar`, `Editar`, `Mudar a ordem`, `Subir`, `Descer`, `↑`, `↓`, `{n} exercício` / `{n} exercícios`, `Sem exercícios`, `Ainda não tens rotinas. Uma rotina é um plano de treino que repetes, por exemplo "Pernas" ou "Superior".`, `Criar rotina`, `Usar 4 rotinas de exemplo`, `Rotina de exemplo: ajusta à tua vontade.`, `Rotinas de exemplo criadas`, `Não consegui guardar a ordem`, `O disco das cópias não estava ligado na última cópia.`, `A última cópia para o disco externo falhou.`, `Há mais de 2 dias que não se faz cópia para o disco externo.`, `Confirma que o disco está ligado à corrente e ao portátil. A cópia seguinte é às 03:30.`
Routine editor: `Nova rotina`, `Editar rotina`, `Guardar`, `Nome`, `Ex.: Pernas e glúteos`, `Notas`, `Opcional`, `Exercícios`, `Superset {L}`, `Remover`, `×`, `Separar do seguinte`, `+ Superset com o seguinte`, `Séries`, `Segundos`, `Reps`, `8-12`, `+kg`, `kg`, `Descanso`, `nenhum`, `Sem exercícios.`, `Adicionar exercícios`, `Duplicar rotina`, `Apagar rotina`, `Dá um nome à rotina`, `Rotina guardada`, ` (cópia)`, `Apagar a rotina "{nome}"? Os treinos já feitos ficam no histórico.`, `Apagar`.

### Histórico / detalhe / edição
`Histórico`, `{n} treinos registados`, `Os teus treinos terminados aparecem aqui. Para trazer o histórico do Hevy, vai a ` + `Definições` + `.`, `{Mês de AAAA} · 1 treino` / `· {n} treinos`, `{n} PR`, `{n} × {exercício}`, ` kg`, `Treino não encontrado.`, `duração`, `kg de volume`, `séries`, `recordes`, `Superset {L}`, `RPE {x} · `, `1RM ≈ {x} kg`, `Repetir este treino`, `Editar`, `Guardar como rotina`, `Apagar treino`, `Apagar este treino do histórico? Não dá para desfazer.`, `Apagar`.
Edit mode: `Nome do treino`, `Cancelar`, `Guardar`, `Início`, `Duração (min)`, `Adicionar exercício`, `Ainda não há exercícios neste treino.`, `O treino tem de ter pelo menos uma série feita`, `Alterações guardadas`.

### Progresso
`Progresso`, `Medidas`, `Regista o teu peso e as tuas medidas`, `{x} kg`, `peso a {data} · ver medidas`, `treinos no total`, `este mês`, `semana seguida`, `semanas seguidas`, `horas a treinar`, `Esta semana`, `desde {data}`, `dia de treino`, `dias de treino`, `volume`, `séries`, `a treinar`, `semana passada: {x}`, ` t`, `Séries por músculo: `, `Ainda não treinaste esta semana.`, `Outro`, `Mês anterior`, `Mês seguinte`, `‹`, `›`, `{n} treino` / `{n} treinos`, `S`, `T`, `Q`, `Q`, `S`, `S`, `D`, `{d}: {n} treino(s)`, `Treinos deste dia`, `{HH:MM} · {nome}`, `Últimas 12 semanas`, `Treinos`, `Volume`, `Horas`, `Séries por músculo, últimos 30 dias`, `Sem treinos nos últimos 30 dias.`, `Por exercício`, `Todos`, `{n} treino(s) · melhor: {x}`, `—`, `Termina o primeiro treino para veres aqui a tua evolução.`

### Exercise detail
`Voltar`, `{grupo} · {equip} · {tipo}`, `Editar`, `Apagar`, `Adicionar nota fixa`, `Apagar "{nome}"? Os treinos antigos continuam a mostrá-lo.`, `Peso máximo`, `1RM estimado`, `Melhor série`, `Mais repetições`, `Mais carga extra`, `sem carga`, `Melhor marca`, `Volume`, `Reps máximas`, `Total de reps`, `Carga extra`, `Tempo máximo`, `Distância`, `Ritmo`, units `kg`, `s`, `km`, `min/km`, `O gráfico aparece a partir do segundo treino com este exercício.`, `Histórico`, `Ainda não fizeste este exercício.`, `Recorde`, `Evolução`.
Fixed note: `Nota fixa`, `{nome} · aparece sempre que fizeres este exercício`, `Ex.: banco na posição 4, pega média, cuidado com o ombro esquerdo`, `Apagar`, `Cancelar`, `Guardar`.

### Exercícios list / form
`Exercícios`, `{n} exercícios, {k} criados por ti`, `Criar exercício`, `Procurar`, `Músculos`, `Equipamento`, ` · criado por ti`, `Nenhum exercício encontrado`, `Novo exercício`, `Editar exercício`, `Nome`, `Músculo principal`, `Peso corporal no volume`, `Não conta`, `50% do teu peso`, `65% (como nas flexões)`, `85% (como no agachamento)`, `100% (como nas elevações)`, `O que registas`, the `TIPOS` labels, `Dá um nome ao exercício`.

### Medidas
`Medidas`, `O teu peso mais recente entra no volume dos exercícios de peso corporal.`, field labels/units (§7.1), `{Campo} ({unidade})`, `+{x} desde {data}`, `−{x} desde {data}`, `igual ao registo anterior`, `Novo registo`, `Editar registo`, `Data`, `Notas`, `Opcional (ex.: em jejum, de manhã)`, `Cancelar`, `Guardar`, `O gráfico aparece a partir do segundo registo.`, `Registos`, `Editar`, `Apagar`, `Ainda não tens registos. Começa pelo peso: é o que entra no volume dos treinos.`, `Preenche pelo menos uma medida`, `Medidas guardadas`, `Apagar este registo de medidas?`.

### Definições
`Definições`, `Perfil`, ` · dados pessoais, palavra-passe e sessão`, `Contas`, `Gerir as contas dos outros e a criação de contas novas`, `Cor de destaque`, `Laranja`, `Vermelho`, `Rosa`, `Roxo`, `Azul`, `Turquesa`, `Verde`, `Mostarda`, `Outra cor`, `Tema`, `Automático`, `Claro`, `Escuro`, `Treino`, `Descanso por defeito nos exercícios novos`, `Sem descanso`, `Aumento de peso sugerido`, `{x} kg`, `Sugerir quando subir o peso ou as repetições`, `Aparece quando chegas ao topo das repetições da rotina em todas as séries, duas vezes seguidas.`, `Som no fim do descanso`, `Vibrar no fim do descanso`, `Só em telemóveis Android.`, `Notificação com o tempo de descanso`, `Só funciona pelo endereço https do Tailscale (guia 4).`, `Bloqueaste as notificações: ativa-as nas definições do Chrome para este site.`, `Mostra a contagem quando sais da aplicação ou bloqueias o ecrã, com +15 s e Saltar.`, `Manter o ecrã ligado durante o treino`, `Funciona com a aplicação instalada ou com o ajuste do Chrome.`, `Medidas e peso corporal`, `Peso atual: {x} kg`, `Ainda sem peso registado`, `Cópias de segurança`, `O servidor faz uma cópia de tudo todas as noites.`, `O servidor faz uma cópia todas as noites às 03:30.`, `Todas as noites às 03:30.`, `No portátil: {quando}`, `nunca`, `Disco externo: `, `por configurar`, ` (guia 3 no repositório)`, ` · última cópia {quando}`, ` · {x} livres`, ` TB`, ` GB`, `GitHub: `, `falhou`, `Podes também descarregar uma cópia dos teus dados para guardares noutro sítio, ou repor uma cópia.`, `Descarregar cópia`, `Repor cópia`, `Repor a cópia de {data}? Treinos, rotinas e exercícios com o mesmo identificador são substituídos; os outros mantêm-se.`, `data desconhecida`, `Repor`, `Cópia reposta`, `Ficheiro inválido: {msg}`, `Exportar para folha de cálculo`, `Ficheiros CSV que abrem no Excel ou no Google Sheets. O dos treinos usa as mesmas colunas do Hevy, por isso também serve para levar os dados para outra aplicação.`, `Treinos (CSV)`, `Medidas (CSV)`, `Importar do Hevy`, `No Hevy: Perfil → Definições → Exportar e importar dados → Exportar treinos. Escolhe aqui o ficheiro workouts.csv. Podes importar várias vezes: os treinos repetidos são atualizados, não duplicados.`, `Escolher ficheiro do Hevy`, `Aplicação`, `Para a teres com ícone próprio, no telemóvel ou no computador.`, `Como instalar`. Server import errors: `Esta cópia não tem dados da tua conta`, `Ficheiro de cópia inválido`.

### Importar do Hevy dialog
`Não consegui ler o ficheiro: {msg}`, `Não encontrei treinos neste ficheiro. Confirma que é o workouts.csv do Hevy.`, `Importar do Hevy`, `treinos`, `exercícios`, `séries`, `De {data} a {data}.`, ` {n} destes treinos já tinham sido importados e vão ser atualizados, sem duplicar.`, `{n} exercícios não estão na biblioteca e vão ser criados com o nome do Hevy: {lista}. Depois podes editá-los em Exercícios.`, `Todos os exercícios foram reconhecidos e associados aos da biblioteca.`, ` Elevações e flexões com peso ficam como exercícios separados das versões sem peso.`, ` {n} linhas sem data ou exercício foram ignoradas.`, `Criar rotinas a partir dos treinos dos últimos 60 dias`, `{nome} ({n} exercícios)`, `Cancelar`, `Importar`, `A importar…`, `Criada a partir do Hevy.`, `Importados {n} treinos`, ` e {k} rotinas`, `.`.

### Perfil
`Perfil`, `@{nome}`, ` · conta principal`, ` · desde {data}`, `Sobre ti`, `Tudo opcional. Só tu vês estes dados.`, form labels/options (§11.1), `Não indicar`, `Como queres ser tratada/o`, `({n} anos)`, `Guardar`, `Perfil guardado`, `A altura deve estar entre 50 e 260 cm`, `Medidas e peso corporal`, `Ainda sem medidas registadas`, `Conta`, `Mudar a palavra-passe`, `Palavra-passe atual`, `Nova palavra-passe (mínimo 8 caracteres)`, `Repete a nova palavra-passe`, `Mudar palavra-passe`, `Preenche a palavra-passe atual e a nova`, `A nova palavra-passe tem de ter pelo menos 8 caracteres`, `As duas palavras-passe novas não são iguais`, `Palavra-passe mudada. As outras sessões foram terminadas.`, `A palavra-passe atual está errada.`, `Sessão`, `Se entraste num telemóvel ou computador que não é teu, termina lá a sessão, ou termina-a aqui em todos os outros.`, `Terminar sessão`, `Terminar nos outros dispositivos`, `Terminar a sessão neste dispositivo?`, `Terminadas {n} sessão` / `Terminadas {n} sessões`, `Não havia outras sessões abertas`, `Apagar conta`, `Apaga a conta e todos os teus treinos, rotinas e medidas. Não dá para desfazer: se quiseres guardar os dados, descarrega primeiro uma cópia em Definições.`, `Apagar a minha conta`, `Apagar a conta`, `Todos os teus treinos, rotinas e medidas vão ser apagados. Escreve a tua palavra-passe para confirmar.`, `Apagar tudo`, `Palavra-passe errada.`, `A conta principal não pode ser apagada.`, `Demasiadas tentativas. Espera 15 minutos.`, `Mostrar palavra-passe`, `Esconder palavra-passe`.

### Contas
`Só a conta principal pode gerir contas.`, `Contas`, `{n} conta` / `{n} contas`, `A carregar…`, `Permitir criar contas novas`, `Desliga quando os teus amigos já tiverem conta. Quem já tem conta continua a entrar normalmente.`, `Já se podem criar contas novas`, `Criação de contas novas fechada`, `@{nome}`, ` · conta principal (tu)`, `{n} treino(s) · criada a {data} · última entrada {data}`, `nunca`, `Nova palavra-passe`, `Apagar`, `Criar uma palavra-passe temporária para @{nome}? A atual deixa de funcionar e a pessoa sai de todos os dispositivos.`, `Criar`, `Palavra-passe temporária`, `Dá esta palavra-passe a @{nome}:`, `Depois de entrar, a pessoa deve mudá-la em Definições → Perfil. Esta palavra-passe não volta a aparecer.`, `Feito`, `Apagar a conta @{nome} e todos os treinos dessa pessoa? Não dá para desfazer.`, `Apagar conta`, `Conta apagada`, `Conta não encontrada`, `Sem permissão`, `Se alguém se esquecer da palavra-passe, carrega em Nova palavra-passe: aparece uma palavra-passe temporária para lhe dares. Depois de entrar, a pessoa muda-a em Definições → Perfil.`

### Bem-vindo
`Olá, {nome}!`, `Conta-nos um pouco sobre ti. É tudo opcional e podes mudar mais tarde em Definições → Perfil.`, `Sobre ti`, `Medidas iniciais`, `Ficam como o primeiro registo em Medidas, para veres a evolução. O peso entra no volume dos exercícios de peso corporal.`, `Saltar`, `Guardar e começar`, `Medidas iniciais` (record note), `Perfil guardado`.

### Entrar
`Entrar · BIGorna`, `BIG` + `orna`, `Entrar`, `Criar conta`, `Nome de utilizador`, `3 a 30 caracteres: letras sem acentos, números, ponto, hífen ou _. É com ele que entras.`, `Palavra-passe`, `Pelo menos 8 caracteres. Uma frase curta é mais fácil de lembrar e mais segura.`, `Repete a palavra-passe`, `Ainda não há contas. Esta será a conta principal: fica com todos os treinos que já estão na aplicação e pode gerir as contas dos outros.`, `A criação de contas novas está fechada. Pede a quem gere a BIGorna para a abrir.`, `Preenche o nome de utilizador e a palavra-passe.`, `O nome de utilizador deve ter 3 a 30 caracteres: letras sem acentos, números, ponto, hífen ou _.`, `A palavra-passe tem de ter pelo menos 8 caracteres.`, `As duas palavras-passe não são iguais.`, `Não foi possível entrar.`, `Sem ligação ao servidor.`, `Nome de utilizador ou palavra-passe errados.`, `Demasiadas tentativas erradas. Espera 15 minutos e tenta outra vez.`, `Foram criadas demasiadas contas a partir daqui. Tenta mais tarde.`, `Esse nome de utilizador já existe. Escolhe outro.`, `A palavra-passe não pode ser igual ao nome de utilizador.`, `A palavra-passe é demasiado comprida.`, `Mostrar palavra-passe`, `Esconder palavra-passe`.

### Install help (web-only, likely dropped)
`Aplicação instalada`, `Como instalar`, `Instalar agora`, `Telemóvel Android (Chrome)`, `Computador (Chrome ou Edge)`, `No computador (Chrome ou Edge)`, `No telemóvel Android (Chrome)` and the step lists in `app.js` lines 550–565.

---

## 14. Port notes / gotchas
- Hevy workout id hash and slug must be bit-exact for re-import dedupe with data imported by the web app.
- CSV numbers must use JS-style number to string (no `.0`, dot decimal).
- `estatTreino` (cards, detail, weekly volume, 12-week volume) counts all non-warm-up sets; the weekly "séries" count also excludes `feito === false`; the 30-day muscle chart counts non-warm-up sets regardless of `feito`. Saved workouts only contain done sets, so these agree in practice; keep the formulas anyway.
- The workout-detail back link navigates to Histórico (not a pop); the Medidas and Definições "Voltar" fall back to Exercícios when there is nothing to pop (generic action); Perfil/Contas fall back to Definições; Bem-vindo falls back to Rotinas.
- Calendar offset, 12-week metric, per-exercise metric and measurement metric are in-memory UI state (not persisted).
- The admin backup state (`GET copias`) is fetched lazily on Settings/Rotinas and re-rendered when it changes.
