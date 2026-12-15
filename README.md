# CalcWin — Phase 3 final-parity desktop calculator (Windows / JVM)

**License:** GPL-3.0 — see [LICENSE](LICENSE). Third-party components keep their own licenses; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

Offline Windows port of the CalcES scientific calculator (APK `scientific-calculator-pus-991-99-4-4-229.apk`) built with **Kotlin 2.5.0 + Compose Multiplatform 1.13.0 (Skia)** and **Symja 3.2.0**. It keeps the fast text calculator from Phase 1/2 and adds the three Phase 3 pillars:

1. **Graphing** — native Compose Canvas plotter for Cartesian (with dashed derivative), polar, parametric, implicit (marching-squares), point, scatter/connected points, line, histogram and boxplot; pan/zoom/fit/trace/parameter slider; numeric analysis overlays; PNG export & clipboard copy; SQLite workspaces + `<document>` XML import/export.
2. **Programming / Scripting** — a SCRIPT workspace with line-numbered, syntax-highlighted code editor, Light/Dark/Monokai palettes, Run/Stop, captured `Print` console with plain-text and JLaTeXMath results, configurable iteration limits, 512 recursion, 60 s timeout, and `.wl`/`.txt` Open/Save.
3. **Interactive 2D Math Editor** — a toggleable **2D** input mode that lays out and edits `MathNode` structures visually (fractions, roots, powers, abs bars, integrals, sums, products, limits, inline matrices) with a blinking caret, click-to-place cursor, arrow-key placeholder navigation, parser/AST/engine sync, and the text editor still available as a fallback.

**Scope kept strict:** 100% offline; no Android/Firebase/ads/billing/telemetry/TI-84 emulation/PhotoMath; no Casio/TI manual XMLs, premium images or third-party themes; no new dependencies; only four APK-derived data/definition resources (see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)). Phase 3 adds **original code only** — graph/script/2D engines and the Light/Dark/Monokai-inspired palettes are written for this port.

> Phase 2 documentation (all scientific modes, Details, units, constants, user functions, keypad, etc.) is preserved in [docs/README-phase2.md](docs/README-phase2.md). This file covers the final Phase 3 tree.

## Screenshots (1360×800 dp @ 125% = 1700×1000 physical, DPI-aware capture)

| Main COMPUTE view | Graph view |
|---|---|
| ![Main window](docs/screenshot-main.png) | ![Graph view](docs/screenshot-graph.png) |
| 9 modes, tools in the top bar, expanded display, amber SHIFT / cyan ALPHA legends, input Text/2D toggle, history panel. | Graph1 default: `x^2` + dashed derivative + `2*sin(x)`, roots/extrema/intersections with collision-avoided labels, grid/axes/ticks/legend, workspaces & item editor, trace row and `a` slider. |

| Script view | 2D input mode |
|---|---|
| ![Script view](docs/screenshot-script.png) | ![2D editor](docs/screenshot-2d.png) |
| Built-in sample after Run: captured prints (including inside `For`), Solve/Integrate/`N[Pi,20]` rendered with JLaTeXMath + plain text, limits and status. | 2D canvas with template toolbar, focused slot highlight, caret, validation (`Fill in all placeholders` was shown for an incomplete matrix during smoke testing), and typed evaluation (`11+2 = 13`, history recorded). |

Screenshots were taken from the **packaged** `CalcWin.exe` (built by `createDistributable`) using a DPI-aware `PrintWindow`; Graph/Script use the full width (history side panel hidden in those modes).

## Download (standalone Windows build)

- **Release:** [CalcWin v1.0.0](https://github.com/abdallahao/CalcWin/releases/tag/v1.0.0) — download **`CalcWin-Windows-x64.zip`** (≈109 MB).
- **Source repository:** [github.com/abdallahao/CalcWin](https://github.com/abdallahao/CalcWin) — GPL-3.0; build from source with the commands below.
- Extract the ZIP, keep `CalcWin.exe`, `app/` and `runtime/` together, and run `CalcWin.exe` — Windows 10/11 x64, no installer and no separate JDK required, 100% offline. (The executable is unsigned, so SmartScreen may ask for **More info → Run anyway**.)
- The ZIP contains `LICENSE`, `THIRD_PARTY_NOTICES.md` and `README.txt` (run/source/license notes) beside the `CalcWin/` folder. User data lives in `%APPDATA%\CalcWin`.

## Requirements & commands

- Windows 10/11 x64, JDK 21 (tested with Corretto 21.0.13.1.2), Gradle 8.14.3 wrapper.
- Commands (from `windows_port/`):

```powershell
# Point JAVA_HOME at any JDK 21 installation (tested with Corretto 21.0.13.1.2)
$env:JAVA_HOME = 'C:\path\to\jdk-21'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

.\gradlew.bat test                  # JUnit 5: 33 suites, 402 tests
.\gradlew.bat headlessCheck         # 181-check windowless runtime verification (Phase 1 + 2 + 3)
.\gradlew.bat createDistributable   # app image: build\compose\binaries\main\app\CalcWin
.\gradlew.bat run                   # run from source
```

- Packaged app: `build\compose\binaries\main\app\CalcWin\CalcWin.exe` (run in place; keep the sibling `app\` and `runtime\` folders). `CalcWin.exe --headless-check` runs the same 181 checks in the packaged runtime.
- Verification helpers: `CalcWin.exe --start-mode GRAPH|SCRIPT|COMPUTE|...` opens a mode directly; `--start-mode SCRIPT --auto-run-script` loads and runs the sample once (used for the Script screenshot). These are optional diagnostic flags; normal launches ignore them.
- Data directory: `%APPDATA%\CalcWin` (`calces.db`, `settings.json`). The test history/settings/workspaces created during verification were removed so the first user launch starts fresh (migrations run, `Hypot` and `Graph1..3` are seeded on first use of the relevant surfaces).

## What works in Phase 3

### Graphing (GRAPH mode)

**Plot types** (`GraphItemKind`, DB `graph_items.kind`, XML tags): `cartesian`, `polar`, `parametric`, `implicit`, `point`, `points` (scatter or connected), `line`, `histogram`, `boxplot`, plus a `settings` row for global analysis switches. The sidebar "+ Add item" menu creates any type with a sensible default (`x^2`, `2*cos(3t)`, `cos(t)`/`sin(t)`, `x^2+y^2-4`, point, points, line, histogram, boxplot).

- **Cartesian**: `y = f(x)` (a leading `y =` is accepted), trace range `min`/`max` (falls back to the viewport), optional dashed derivative — a custom expression when set (Graph1's parabola stores `2*x`; the legend labels the series `d/dx`), otherwise auto `D[f,x]`; a scripted/asymptote splitter ensures `1/x` becomes two branches and never draws a vertical bridge. Sampling is batched in one Symja `Table` call per curve (~400 points) for speed.
- **Polar**: `r(t)` over `startPolar..endPolar` (default `0..2π`); **Parametric**: `x(t)`, `y(t)` over `startT..endT` (variable name editable; default `t`); **Implicit**: `f(x,y)=0` or `f(x,y)` rendered with **marching squares** on a 140×110 grid (no per-pixel engine calls); **Point**, **Points** (`xValues; yValues`, `connected`, `showPoints`, prefixes, plot start/step), **Line** (`y = slope*x + yIntersect`), **Histogram** (`value; freq`, scale), **Boxplot** (`value; freq`, quartiles/whiskers/outliers).
- **Math conventions**: graph expressions are parsed with the calculator parser and lowered with **radian** angle mode (`EvalConfig(AngleMode.RAD, CalcType.DECIMAL)`), so `sin(x)` is the standard radian wave independent of the calculator's DEG/RAD setting; polar/parametric `t` is in radians. A parameter slider (`a`, default 1, with Reset) substitutes into every expression, e.g. `a*sin(x)`; the trace readout shows the cursor's world coordinates and the hovered curve's value.
- **Interactive controls**: mouse-drag pan, **cursor-anchored wheel zoom**, **Independent zoom / Linked zoom** toggle, **Fit** (to visible objects, clamping off-screen curve values) and **Reset view**; hover/drag **Trace** readout; parameter slider.
- **Analysis overlays**: numeric **roots**, **local extrema**, **intersections** between Cartesian curves and **inflection points**, with global toggles (Roots / Extrema / Intersections / Inflections, stored in the `settings` item) and per-item flags in the editor. Scene markers are refined from the sampled curves with local cubic interpolation (~1e-6 for smooth functions); exact solvers (`GraphAnalysis.findRoots/findExtrema/findIntersections/findInflections/bisectRoot/goldenSection/dedupe`) are public and tested directly. Labels are placed by a collision-avoiding layout (`GraphMarkerLayout`) and rendered on the Canvas/PNG.
- **Appearance**: Clean graph theme switch (dark default/light), toggles for **Grid**, **Axes**, **Ticks**, **Legend**; per-item colour palette, name, enable checkbox, expression/range/derivative editing, delete.
- **Export**: **Export PNG** (native save dialog, 1400×900, follows the graph theme) and **Copy graph** (image to the Windows clipboard). PNG rendering is headless-safe AWT `Graphics2D` (`GraphPng.render/renderScene/save/encodePng/copyImageToClipboard`), tested independently of Compose.
- **Workspaces** (SQLite migration 3): `graph_workspaces` (`id, name UNIQUE, is_builtin, updated_at, view_json, raw_xml`) and `graph_items` (`id, workspace_id → graph_workspaces ON DELETE CASCADE, position, kind CHECK(...), name, active, color, payload_json, UNIQUE(workspace_id, position)`) with `idx_graph_items_ws` — exactly the Phase 3 schema in `PRE_BUILD_SPEC.md` §3.6. Operations: list/select, **New**, **Rename**, **Delete**, **Clear** (reset to defaults), **Import XML**, **Export**; auto-save on edits; per-item `payload_json` plus serialized `raw_xml` and `view_json`.
- **Clean defaults**: **Graph1** (`[-10,10]×[-6,6]`, dark): `x^2` with dashed `2*x` derivative + intersections only, `2*sin(x)` with roots/extrema/intersections — 13 analysis markers; **Graph2** (`[-4,4]×[-2.5,2.5]`): polar rose `2*cos(3t)` + parametric unit circle; **Graph3** (`[-5,5]×[-3.5,3.5]`): implicit `x^2+y^2-4` + line `0.5*x+1` + point `(2,0)`. App built-ins `Ti84`, `Regression`, `Solve` are intentionally **not** shipped (no TI emulation; clean templates only).
- **XML `<document>` format** (`input_graph.md` §B.5 compatibility): root `<document>` (optional `name`); `<bounds minX maxX minY maxY>`; `<settings showIntersect showRoot showExtrema showInflection>`; item elements `cartesian` (`function`, `color`, `min`, `max`, `name`, `active`; plus lossless derivative flags), `polar` (`function`, `startPolar`, `endPolar`), `parametric` (`functionX`, `functionY`, `variable`, `startT` — legacy `starT` tolerated — `endT`), `implicit` (`function`), `point` (`x`, `y`), `points` (`xValues;…`, `yValues;…`, `connected`, `showPoints`, `xPrefix`, `yPrefix`, `plotStart`, `plotStep`), `line` (`slope`, `yIntersect`), `histogram` (`value;…`, `freq;…`, `scale`), `boxplot` (`value;…`, `freq;…`, `topY`, `bottomY`), all with `color`/`name`/`active` and semicolon-separated lists as in the app. `color` is a decimal ARGB int. Import is tolerant: unknown elements/attributes are ignored, missing values take defaults, malformed data is reported in `GraphImportResult.errors`; non-`<document>` roots are fatal. Extra clean-port attributes (`id`, per-item analysis flags, trace/settings flags, appearance attrs on `bounds`) are written for lossless round-trips and ignored by the app.
- **Performance** (measured in this environment, under load): Graph1 cold sample + analysis ≈ 1.1 s, Graph2 ≈ 0.4 s, Graph3 implicit ≈ 2.6 s, Graph1 PNG ≈ 0.8 s; sampling is debounced 110 ms after edits. Engine cold start remains 3–6 s.

### Scripting (SCRIPT mode)

- **Editor**: line-numbered, monospace, Mathematica/Symja syntax highlighting (keywords, built-ins, numbers, strings, comments `(* … *)`, operators, user functions). Built-in **Light**, **Dark** (matches app chrome) and **Monokai-inspired** palettes — all original colour choices, no third-party theme files. Run (green) / Stop (red), Open, Save, Sample, New; status line (state, duration, limits, Ln/Col).
- **Execution**: `ScriptEngine.run(script, iterationLimit, timeoutMs)` executes statements sequentially on the shared `SymjaEngine` via the new `evaluateCapture` API, which captures Symja's `Print[...]` stream. Loop **iteration limit** selectable **10,000 / 50,000 / 100,000** (per run, clamped 1,000–1,000,000; errors report the actual limit), **recursion limit 512** (engine-enforced), **60 s total timeout** shared across statements; **Stop** cancels the in-flight evaluation (race-safe: a Stop that lands during session start is honoured) and the next run recovers on a fresh session. Saved user functions are already registered on the engine and are visible to scripts (e.g. `Hypot(3,4)`).
- **Statement rules**: one statement per top-level **newline** or **`;`**; a trailing top-level `;` suppresses the statement's value; bracketed multi-line statements (e.g. a multi-line `For[...]`, `Module[...]`) stay together; strings/escaped quotes/comments/nested comments are respected; comments are stripped; blank/comment-only statements are ignored. Newline splitting is intentionally simple: a top-level expression split across lines without brackets should be joined with `;`/brackets or kept on one line.
- **Console**: scrollable; prints appear as plain text (including inside loops), non-suppressed non-`Null` statement values appear as **JLaTeXMath-rendered results** plus small plain text (`Out[n]`); errors show in red and stop the script, keeping partial output; warnings (e.g. output truncation) appear as INFO. Copy puts the plain transcript on the clipboard; Clear resets to the idle cheat-sheet; running shows a spinner and a red Stop; cancellation leaves an ERROR entry (`Stopped after … — execution cancelled`). Output is capped at 2,000 lines / 10,000 chars per line with one INFO notice.
- **File I/O**: Open/Save use native Windows file dialogs (`java.awt.FileDialog`) for `.wl` and `.txt`; files are UTF-8 (BOM stripped on read), parents created, `.wl` appended when no extension is typed. The Windows dialog shows "All Files (*.*)" in its type dropdown (AWT limitation); both extensions are accepted. Draft code/console/theme survives mode switches **in-session** only; use Save for disk persistence.
- **Keys**: Enter inserts a newline, **Ctrl+Enter** runs, normal editing/clipboard shortcuts work; the calculator keymap is bypassed in SCRIPT mode. Leave SCRIPT with the mode chips (or `--start-mode`).
- **Sample** (`sample.wl`, loaded by default and run once by `--auto-run-script`): delayed definition `f[x_] := x^2+1`, `Print["f(3) = ", f[3]]`, a multi-line `For` accumulating/printing 1..5, a suppressed assignment, `Solve[x^2 == 4, x]`, `Integrate[x^2, x]`, `N[Pi, 20]` — 8 statements → 7 PRINT entries + 3 RESULT entries. First cold `Solve` costs ~3–5 s (Symja Gröbner init); subsequent runs are ~0.4–2 s.
- **Notes**: scripts run on Symja's full Mathematica-style language surface (including built-ins such as `Import`/`Export`/file/system functions); only run trusted scripts. `N[Pi, 20]` prints 16 digits because Symja's plain printer uses 16 (`N[Pi, 20] // InputForm` shows 20); `N[Sqrt[2], 20]` hits a Symja 3.2.0 iteration bug and should be avoided; `Print[""]` alone yields no PRINT entry (trailing newlines trimmed), while interior blank lines are preserved. Markdown/HTML/web-view tabs and formula-document editors from the app are **not** ported (out of scope for this phase).

### Interactive 2D Math Editor (Text / 2D toggle in COMPUTE and COMPLEX)

- **Toggle**: **Input: Text | 2D** in the toggles row. Text is the default fast linear editor; 2D replaces the expression field/preview with the 2D canvas (the keypad and display/result area remain; the main template bar is replaced by the 2D template row). Switching to Text serializes the current 2D tree; switching back rebuilds 2D from the text **only if the text was edited in Text mode** — otherwise an in-progress 2D tree is preserved. Enter/EXE evaluates; EXE/edit history and the controller pipeline are shared with Text mode.
- **Templates**: `a/b` (fraction), `√` (square root), `ⁿ√` (nth root), `xⁿ` (power), `|x|` (absolute value), `∫` (indefinite integral), `∫ₐᵇ` (definite integral), `∑` (sum), `∏` (product), `lim` (limit), `2×2` and `3×3` matrices. A template wraps the focused slot's content as its first editable child and moves focus to the next slot (e.g. fraction → denominator, sqrt → radicand, power → exponent, definite integral/sum/product → lower then upper then integrand, limit → target then expression, matrix → first cell).
- **Editing & navigation**: each editable slot has an inline caret; click a placeholder to place the cursor (nearest character boundary via `TwoDLayout` slot boxes); type digits/letters/operators (`+ - * / ^ ( ) . , = ! %`, space, `{ }`, Unicode `π ∞ ∠ × · ÷ −`), Backspace/Delete; Left/Right move within a slot then across slots (fill order); Up/Down move geometrically (fraction numerator↔denominator, matrix rows/columns, bounds↔body, limit target↔expr, base↔exponent, nth-root index↔radicand); Tab/Shift+Tab walk slots. A visible blinking caret and focused-slot highlight are drawn. Keypad keys insert into the focused slot; AC clears the 2D tree; keypad EXE evaluates. Incomplete structures validate to **"Fill in all placeholders"**; invalid slot text reports `Invalid expression in slot: '<text>' (<parser message>)` and is shown in the result area.
- **Inline matrices**: braces `{ ... }` are now a first-class literal (parser → `MathNode.Matrix` → nested Symja list), e.g. `{1, 2}` (1×2), `{{1, 2}, {3, 4}}` (2×2), `{{{1,2},{3,4}}}` (tolerated nested rows), with cells that are full expressions (`{{1+2, 2*3}, {sqrt(4), 1/2}}`, `{{MatA, 2}, {3, 4}}`). Empty/ragged/mixed/unclosed literals are `ParseException`s; `[1]`/`[1,2]` remain errors. Matrix lowering uses nested Symja lists, LaTeX prints `pmatrix`, and `det`, `transpose`, `trace`, `inv`, `rowreduce`, `dimensions`, `dot` work. **`*` on matrices is element-wise in Symja; use `dot(A, B)` for matrix multiplication.**
- **Sync & evaluation**: `toText()` serializes to parser-compatible text (fraction `(num)/(den)`, `sqrt(…)`, `nthroot(n, x)`, `(base)^(exp)`, `abs(…)`, `integrate(expr, x[, lower, upper])`, `sum`/`product(expr, k, lower, upper)`, `limit(expr, x, target)`, `{{…}, {…}}`); `toAst()` materializes the `MathNode` tree after parsing each slot; for every valid state `Parser.parse(toText()) == toAst()` (tested for all templates, nesting, matrices, load-from-text and edits). Evaluating 2D places the serialized text into the expression field and runs the normal `Parser` → `AstLowering` → `SymjaEngine` pipeline, so results, Details, history and LaTeX are identical to Text mode. Switching to Text shows the serialized expression; incomplete placeholders serialize as empty text (e.g. `()/(…)`), so finish placeholders before evaluating in Text mode.
- **Loading text into 2D**: recognized structures (`DIV`, `POW`, `sqrt`/`nthroot`/`abs`, `integrate` 2/4, `sum`/`product` 4, `limit` 3, matrices) become editable templates (nested too); unrecognized subtrees become one editable slot holding their canonical text (`loadFromText("2x")` → slot `2 * x`; evaluation is identical).
- **Variable names**: integral and limit templates use `x`; sum/product use `k`; loaded calculus calls preserve their variable (e.g. `t`, `j`, `y`). There is no selection/copy/paste/undo inside the 2D canvas itself (Text mode has full text editing); an entirely empty template collapses to a single empty slot on Backspace/Delete, non-empty templates are never deleted.

### Retained Phase 2 features (still green)

All Phase 2 surfaces remain implemented and tested: COMPUTE/COMPLEX/MATRIX/VECTOR/STAT/BASE-N/TABLE modes; equation `=`, `solve`, `d/dx`, `integrate`, `sum`, `product`, `limit`, `nthroot`, polar `∠`, bitwise/BASE-N, matrices/vectors + `variable_store`, STAT `$data`/1-Var/2-Var/frequencies/regressions, TABLE/CSV, Expression Details (F9), 40-entry unit converter, 40 scientific constants, user functions CRUD/validation/registration (`Hypot` seeded), expression history, themes, keyboard/keypad. Charts, Details and syntax details are in [docs/README-phase2.md](docs/README-phase2.md); the only intentional UI changes in Phase 3 are the new **GRAPH**/**SCRIPT** mode chips, tools moved to the top bar (to fit 9 modes), **Input Text/2D** chips, and hiding the history side panel in GRAPH/SCRIPT.

## Input syntax quick reference (additions)

| Area | Syntax / behaviour |
|---|---|
| Equations | `x^2 = 4` (physical/keypad `=` inserts `=`; Enter/EXE evaluates); `solve(x^2=4, x)` |
| Calculus | `d/dx(x^3, x)`, `integrate(x^2, x)`, `integrate(x^2, x, 0, 3)`, `sum(k^2, k, 1, 5)`, `product(k, k, 1, 5)`, `limit((x^2-1)/(x-1), x, 1)`; `nthroot(3, 8)`, `log(x, base)` |
| Inline matrices | `{1, 2}`, `{{1, 2}, {3, 4}}`; matrix product via `dot(A, B)`; `*` is element-wise |
| Graph | Cartesian `y = f(x)` or `f(x)`; polar `r(t)`; parametric `x(t)`, `y(t)`; implicit `f(x,y)=0` or `f(x,y)`; parameter `a`; all graph trig in radians |
| 2D modes | Templates as listed above; 2D text is serialized to the same syntax as the linear editor |
| Scripts | Mathematica/Symja expressions, `:=`, `Print[...]`, `For`, `Do`, `Module`, `Solve`, `Integrate`, `N[...]`; newline/`;` separates statements; trailing `;` hides a value |

## Keyboard & keypad

- **COMPUTE/COMPLEX Text mode**: keypad (8×6) inserts into the expression; EXE/Enter evaluates; AC/Esc clears; F9 Details; F2 history; F3 theme; `=` inserts an equation equals sign; SHIFT/ALPHA row legends are amber/cyan; keypad row 8 includes `,` and S⇌D; History/Theme are top-bar controls (history chip hidden in GRAPH/SCRIPT).
- **2D mode**: typing goes to the focused slot; Enter/EXE evaluates; Backspace/Delete/arrows/Tab edit/navigate; Esc/AC clears (also resets the input); F2/F3/F9 remain global; keypad inserts into the focused slot. Keypad ↑/↓ history recall is a Text-mode feature.
- **SCRIPT mode**: the editor receives all normal keys (Enter = newline, Ctrl+Enter = Run, clipboard shortcuts); the calculator keymap is bypassed. Run/Stop, Open/Save, themes and mode chips are clickable.
- **GRAPH mode**: mouse-driven (drag pan, wheel zoom, hover trace, click controls); Fit/Reset, zoom mode, appearance and analysis toggles in the toolbar/sidebar.

## Project layout

```text
windows_port/
├─ LICENSE, README.md, THIRD_PARTY_NOTICES.md, PRE_BUILD_SPEC.md
├─ docs/  screenshot-main.png, screenshot-graph.png, screenshot-script.png, screenshot-2d.png, README-phase2.md
├─ build.gradle.kts, settings.gradle.kts, gradle.properties, gradlew(.bat), gradle/wrapper/
└─ src/
   ├─ main/kotlin/calces/
   │  ├─ Main.kt                         window 1360×800 dp, CLI flags, app services
   │  ├─ math/     SymjaEngine (defs, user functions, capture/limits, cancellation, sessions),
   │  │            AstLowering, LatexPrinter, PlainTextPrinter, StatService, TableService, BaseN,
   │  │            LatexRenderer, EvalConfig, ...
   │  ├─ input/    MathNode (+Matrix), AstJson, Parser, Keymap, KeypadModel, TwoDEditor, TwoDLayout
   │  ├─ graph/    GraphModels, GraphEngine (sampling/implicit/derivatives/trace), GraphAnalysis
   │  │            (numeric solvers + marker layout), GraphRender (themes/ticks/legend/transform),
   │  │            GraphXml, GraphPng
   │  ├─ script/   ScriptSource (splitter), ScriptEngine, ScriptSyntax (highlighter/palettes),
   │  │            ScriptSamples, ScriptFiles
   │  ├─ details/  DetailsEngine
   │  ├─ data/     Database (migrations 1–3), HistoryRepository, SettingsRepository,
   │  │            UserFunctionsRepository/Service, VariableStoreRepository, UnitConverter,
   │  │            ScientificConstants, GraphWorkspacesRepository, AppPaths, models
   │  ├─ ui/       CalcApp, CalculatorController, Modes, ModePanels, Dialogs, UiCommon,
   │  │            GraphView (GraphPanel), ScriptView (ScriptPanel), TwoDEditorView
   │  └─ platform/ HeadlessCheck, LatexRenderer support, AppPaths
   ├─ main/resources/  symja_custom_definitions.txt, symja_stats_definitions.txt,
   │                   metric_conversion.json, scientific_constants.json
   └─ test/kotlin/calces/tests/  34 files, 33 suites (see below)
```

Final inventory: **56 main Kotlin files (~20,500 lines), 34 test files (~11,000 lines), 4 resources.**

## Persistence

- SQLite `calces.db` (`AppPaths.dbFile`), migrations applied idempotently by `CalcesDatabase`: **1** `history`; **2** `user_functions`, `variable_store`; **3** `graph_workspaces`, `graph_items` (+ index). `schema_migrations` = `[1, 2, 3]`. `Database.connect` enables `PRAGMA foreign_keys=ON` and `busy_timeout=5000` on every connection; graph repository also sets FK per connection. Settings in `settings.json`.
- Graph workspaces/items as described above; `graph_workspaces.raw_xml` mirrors the last export; `view_json` stores viewport/appearance; item payloads are JSON. XML import/export is available via the buttons and `GraphWorkspacesRepository.exportXml/importXml`.
- Default seeding: `Hypot["x","y"] Sqrt(x^2 + y^2)` on first user-functions access; `Graph1..3` on first graph/workspace access or explicit `seedDefaults()`. `clearAll(includeBuiltins=true)` deletes user workspaces and re-seeds the builtins; `clearAll(false)` deletes only user workspaces.
- Script files are ordinary `.wl`/`.txt` files chosen via the dialogs; scripts themselves are not stored in SQLite (in-session draft only). Script `Print` output is captured in memory; there is no automatic file logging.

## LaTeX & headless mode

JLaTeXMath 1.0.7 renders result/preview/Details/Script-result LaTeX offscreen to a `BufferedImage` → Compose `ImageBitmap`; graph/script/2D canvases use Compose drawing and Skia. Tests, `gradlew headlessCheck` and `CalcWin.exe --headless-check` set `java.awt.headless=true` before AWT initialises. Graph PNG export uses AWT `BufferedImage`/`Graphics2D` and works headless. The interactive Compose window needs AWT's window layer, so the GUI process does not force global headless; offscreen LaTeX rendering remains safe.

`HeadlessCheck` now verifies **181 checks** across all phases: settings, SQLite tables and migrations `[1,2,3]`, 125 definitions, all output formats, timeout/cancellation/recovery, equations, solve, `d/dx`, `integrate`, `sum`, `product`, `limit`, `nthroot`, `log`, polar, `re/im/arg`, BASE-N bases/widths/bitwise/literals, `variable_store`, matrix/vector ops, STAT `$data`/1-Var/2-Var/regressions/frequency, TABLE/CSV, Details for every preset, all 40 unit factors, 40 constants, user-function seed/CRUD/protected builtin, JLaTeXMath formula surfaces, **graph** (Graph1–3 seeding, migration/schema, workspace create/save/load/rename/delete, `1/x` asymptote split, polar rose, parametric circle, implicit circle, line/histogram/boxplot geometry, root/extremum/intersection/inflection solvers, XML export/import round-trip + repository import, PNG 640×400 export), **scripting** (results + Print capture inside loops + suppressed assignments, Solve LaTeX, user-function visibility, iteration-limit error + recovery, recursion-limit error + recovery, 500 ms timeout + recovery, cancellation + recovery, highlighter token classes/palettes, `.wl` file helpers), and **2D editor** (empty-placeholder validation, fraction serialization/round-trip/evaluation, layout bounds/non-overlap/ordering, click focus + up/down navigation, inline matrix round-trip + `det = -2`, sqrt template, loadFromText for integral/sum/limit/nthroot/abs).

## Dependency versions (pinned; unchanged since Phase 1)

| Dependency | Version | License |
|---|---|---|
| Kotlin / Compose Multiplatform | 2.5.0 / 1.13.0 (Material3 1.9.0, Skiko 0.156.1) | Apache-2.0 |
| Symja (`org.matheclipse:matheclipse-core`) | 3.2.0 | LGPL-3.0 |
| JLaTeXMath (`org.scilab.forge:jlatexmath`) | 1.0.7 | GPLv2 with Classpath Exception |
| sqlite-jdbc (`org.xerial`) | 3.55.0.0 | Apache-2.0 |
| kotlinx-coroutines | 1.11.0 | Apache-2.0 |
| kotlinx-serialization-json | 1.13.0 | Apache-2.0 |
| log4j-to-slf4j / slf4j-simple | 2.26.1 / 2.0.20 | Apache-2.0 / MIT |
| JUnit Jupiter | 5.14.5 | EPL-2.0 |
| JDK / Gradle | Corretto 21.0.13.1.2 / 8.14.3 wrapper | GPLv2+CE / Apache-2.0 |

No new dependencies were added in Phase 2 or Phase 3. **Project license: GPL-3.0** (see [LICENSE](LICENSE)). Third-party components keep their licenses: JLaTeXMath is GPLv2+ with Classpath Exception and Symja is LGPL-3.0; both are compatible with a GPL-3.0 combined distribution provided their notices and source/relinking obligations are met (see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)). Full provenance, the four APK-derived resources and port patches are in that file.

## Tests

`gradlew test` runs JUnit 5 with `java.awt.headless=true`, 1.5 GB heap. **Final result: 33 suites, 402 tests, 0 failures, 0 errors, 0 skipped** (suite time 26.1 s; wall ~40 s including compile).

Phase 3 added **208 tests** in 11 new suites; the 194 Phase 2/1 tests remain green (Phase 2 suite counts are in the archived README):

| New suite | Tests | Coverage highlights |
|---|---|---|
| `GraphAnalysisTest` | 20 | roots/extrema/intersections/inflections, bisection/golden-section, pole/cusp guards, parameter substitution, marker layout/collision |
| `GraphEngineTest` | 23 | Cartesian/derivative/asymptote splitting, polar/parametric/implicit marching squares, point/points/line/histogram/boxplot, transform/pan/zoom/fit, trace, evaluation |
| `GraphPngTest` | 7 | PNG signature/size, light/dark themes, curve/plot pixels, save, clipboard image |
| `GraphWorkspaceTest` | 7 | migration 3 tables/versions, Graph1–3 seeds, CRUD, transaction replace, FK cascade, clear/re-seed, XML import/export |
| `GraphXmlTest` | 11 | `<document>` export structure, all item tags/attrs, round-trip, legacy `starT`, tolerant import, malformed/unknown handling |
| `ScriptEngineTest` | 37 | splitter (newlines/`;`/comments/strings/nesting), results + LaTeX, Print (loops/multi-arg/blank), definitions, Solve/Integrate/N, iteration/recursion/timeout/cancel + recovery, user functions, error-stops-with-partial-output, output caps, default sample |
| `ScriptHighlighterTest` | 25 | token spans for keywords/builtins/numbers/strings/comments/operators, reconstruction/overlap invariants, Light/Dark/Monokai contrast & completeness |
| `ScriptFileTest` | 12 | UTF-8 read/write, BOM, parents, `.wl`/`.txt` detection/extension, error handling, dialog helpers in headless |
| `TwoDEditorTest` | 34 | typing/caret/backspace/delete, click focus, arrow navigation, all 12 templates, nesting, collapse, validation, toText/toAst round-trip + parser equality, loadFromText, engine evaluation |
| `TwoDLayoutTest` | 17 | slot bounds/non-overlap/purity/idempotence, fraction/radical/power/abs/integral/sum/product/limit/matrix geometry, hit-testing, hostile measurer |
| `TwoDMatrixSyntaxTest` | 15 | `{…}` parser forms/nesting/ragged/mixed errors, JSON round-trip, lowering, engine `det`/`transpose`/`dot`, LaTeX `pmatrix`, implicit multiplication |

Command: `.\gradlew.bat test` → `BUILD SUCCESSFUL` (log `build/p3-test2.log`; XML report `build/test-results/test`, HTML `build/reports/tests/test/index.html`).

### Verification results (final Phase 3 build)

| Check | Command | Result |
|---|---|---|
| Tests | `.\gradlew.bat test` | **33 suites, 402 tests, 0 failures, 0 errors, 0 skipped** (26.1 s suite; ~40 s wall) |
| Headless runtime | `.\gradlew.bat headlessCheck` | **HEADLESS_CHECK_OK (181 checks)**, 181/181 PASS, 125 definitions/0 failed, no runtime errors |
| Packaging | `.\gradlew.bat createDistributable` | **BUILD SUCCESSFUL**; image `build/compose/binaries/main/app/CalcWin` — **174.7 MB, 275 files** |
| Packaged runtime | `CalcWin.exe --headless-check` | **Exit code 0**, 181/181 PASS; cold init 3.0 s; only Symja/JAS INFO logs on stderr |
| GUI main | packaged `CalcWin.exe`, DPI-aware capture | 1360×800 dp (1700×1000 physical @125%) fits 1920×1080; 9 modes, tools in top bar, Text/2D chips, all 8 keypad rows, history panel; `docs/screenshot-main.png` |
| GUI Graph | packaged `CalcWin.exe --start-mode GRAPH` | Graph1 renders with grid/axes/ticks/labels, `x²` + dashed derivative + `2sin(x)`, 13 markers with collision-avoided labels, legend, workspaces/items/editor, trace row + `a` slider; `docs/screenshot-graph.png` |
| GUI Script | packaged `CalcWin.exe --start-mode SCRIPT --auto-run-script` | Sample ran: 7 prints + Solve/Integrate/`N[Pi,20]` JLaTeXMath results + plain text, status `Done in 2.01 s · 8 statements · 7 prints · 3 results`; `docs/screenshot-script.png` |
| GUI 2D | packaged `CalcWin.exe`, click 2D | 2D canvas + templates fit inside the display card; matrix template, keypad-digit insertion, blinking caret, validation error (`Fill in all placeholders`), typed evaluation (`11+2 = 13`) and history entry verified interactively; `docs/screenshot-2d.png` |
| GUI Script interactions | script teammate's interactive runs | Run, Stop, Ctrl+Enter, Enter newline, paste, Copy, Clear, Light/Dark/Monokai, Error state, mode-switch draft persistence, native Open/Save dialogs (Escape cancels) — screenshots in `build/script-*.png` |
| Graph engine timings | isolated measurements | Graph1 cold sample+analysis ≈ 1.1 s, Graph2 ≈ 0.4 s, Graph3 implicit ≈ 2.6 s, Graph1 PNG ≈ 0.8 s; engine cold init 3–6 s; script sample 2.0–4.6 s cold, ~0.4–0.5 s warm |
| Persistence | SQLite inspection/headless | `schema_migrations` `[1,2,3]`; tables `history, user_functions, variable_store, graph_workspaces, graph_items`; FK cascade verified; Graph1–3 seeded; Hypot seeded |

## Issues encountered during Phase 3 (and resolutions)

- **Symja sampling performance trap**: per-point Symja calls (and an early implicit grid loop) took tens of seconds to minutes (`Graph3`/headless stuck); fixed by batched `N[Table[expr, {x, {…}}]]` (integer-index/rational range) per curve, row-by-row rational-range Tables for the 140×110 implicit grid, and scene analysis refined locally from sampled curves (~1e-6 for smooth functions) instead of per-point engine calls. Exact numeric solvers remain public in `GraphAnalysis` and are unit-tested.
- **Graph `Export XML` button clipped** in the 252 dp sidebar; labels shortened to `Import`/`Export` (hint line documents XML). Graph1 stores custom derivative `2*x` (legend still labels the dashed series `d/dx`), Fit clamps off-screen values, and sampling is debounced. The unclipped buttons and Fit/trace row are confirmed in the final screenshot.
- **Cancellation race**: engine `runOnWorker` reset its cancel flag *after* submitting (and a cancel that landed during session init could be lost); fixed by clearing `cancelFlag` at the start of each public request (`evaluate`, `evaluateRaw`, `evaluateCapture`, `evaluateSymja`, user-function registration) and honouring a pending cancel immediately after the worker future is published. Script Stop/cancel and engine cancellation checks are now deterministic; a warm-up check was added to the headless cancellation test.
- **Script timeout test flake**: `Pause[1]; Pause[1]` with a 2 s budget was borderline under load (the second `Pause[1]` could finish inside the remaining time). Test changed to `Pause[1]; Pause[3]` with a 2.5 s budget, which is deterministic while still proving the shared budget and `statement 2` error.
- **`N[Pi, 20]` / `N[Sqrt[2], 20]`**: Symja's plain printer shows 16 digits for the former; the latter hits an iteration-limit bug. Documented; sample uses `N[Pi, 20]`; checks assert the plain prefix rather than 20 digits.
- **Matrix/2D navigation semantics**: Left/Right first move the caret inside a slot and only then cross to the next slot; headless matrix filling was adjusted accordingly (fill row 1, move down, type `4`, Left twice, type `3`). Bounds/limit slots are ordered in fill order (lower→upper→integrand; target→expr); matrices row-major. Incomplete 2D placeholders serialize with empty text (`()/()`), so the tree is preserved across Text↔2D toggles only while the text was not edited outside 2D; validation must pass before evaluation.
- **`MathNode.Matrix` exhaustiveness**: adding the sealed subclass required a `freeVariables` branch in `DetailsEngine` (one-line `walk` over rows) and matrix support in parser/lowering/LaTeX; all existing parser/LaTeX/Details tests stayed green.
- **Migration assertions**: `MatrixVectorTest` and `UserFunctionsTest` expected `[1, 2]`; updated to `[1, 2, 3]` after migration 3.
- **AWT file dialog filter**: the native Windows dialog lists "All Files (*.*)"; `.wl`/`.txt` are accepted and `.wl` is appended when no extension is typed.
- **Compose text API deprecation**: the script editor uses `BasicTextField(value, …)` + `VisualTransformation` (the available way to keep `AnnotatedString` highlighting); warnings only, documented in the file.
- **Layout**: adding GRAPH/SCRIPT chips pushed tools off the mode bar, so tools moved to the top bar; history is hidden in GRAPH/SCRIPT; the 2D view (116 dp canvas + 24 dp template row) fits inside the display card at 1360×800 dp with the keypad still visible; the result hint is shortened in 2D mode. Overlays remain ≤1120×700 dp.
- **UI verification limits**: native dialogs (Open/Save/Export PNG/Import/Export XML), graph drag-pan/wheel-zoom/fit/trace/slider interactions and workspace New/Rename/Delete/Clear were not exhaustively automated end-to-end in the GUI; their logic is covered by unit/headless tests, and the screenshot captures the default Graph1 state. Script Run/Stop/themes/Open/Save/Enter/Copy/Clear and 2D toggle/template/keypad/validation/evaluation were exercised interactively as listed above. The 2D screenshot's `11+2` results from synthetic key input after one focus-consuming click on AC; it demonstrates caret/typing/evaluation/history, not a cleaned demo state.
- **Matrix `*`**: Symja treats `*` on matrices element-wise; use `dot(A, B)` (documented in the 2D section and matrix tests).

## Known limitations & notes

- **Scope**: graphing, scripting and 2D editing are included; formula-document/markdown editors, help/manual content, premium gating, themes packs, TI-84/TI-36 emulation, PhotoMath, cloud/telemetry and app-store concerns are not ported. No Android/Firebase/ads/billing code exists in this tree.
- **Graphing**: graph math is radian-based; the parameter slider is named `a`; polar/parametric parameter is `t` in radians; implicit contours are not analysed with the numeric solver overlays; analysis overlays apply to Cartesian curves (roots/extrema/inflections) and Cartesian pairs (intersections); scene analysis is numeric (~1e-6 for smooth curves, coarser near poles/cusps); a very dense Graph1 still stacks labels (collision layout avoids overlap boxes, not crowding); Graph3 cold rendering is ~2.6 s; the app's `Ti84`/`Regression`/`Solve` builtin workspaces are not shipped; XML is compatible with the documented `<document>` subset plus lossless clean-port attributes, and unknown app attributes are ignored rather than preserved on re-export; the trace readout is a crosshair/value readout (no tangent-line overlay); independent zoom toggles both axes (wheel zoom is cursor-anchored; Fit frames visible objects).
- **Scripting**: Mathematica-language coverage is whatever Symja 3.2.0 supports (not full Mathematica); newline/`;` statement splitting is top-level and simple; recursion limit is fixed at 512; per-run iteration limits are clamped 1,000–1,000,000; timeout is a total 60 s budget; output caps 2,000 lines / 10,000 chars per line; no markdown/HTML view tabs, no multi-file project or REPL; draft is in-session only; AWT dialogs show "All Files"; scripts can use Symja's file/system built-ins, so only run trusted scripts; `Solve` cold start is 3–5 s; `N[Pi,20]` shows 16 digits; `N[Sqrt[2],20]` is a known Symja bug.
- **2D editor**: template set is the 12 listed structures; calculus call variables are fixed (`x`, `k`); there is no text selection, copy/paste or undo inside the canvas (use Text mode); Backspace collapses only fully empty templates; incomplete placeholders serialize as empty text and must be filled before evaluating; mixed notation inside a slot is parsed by the normal linear parser (so nested structures inside slot text render as linear text, not 2D); `{…}` matrices support `det`/`dot` etc. and element-wise `*`; 2D↔Text sync preserves an in-progress tree only when the text was not edited in Text mode; keypad ↑/↓ history is Text-mode only.
- **General**: designed for ≥1920×1080 at 100–125% scaling (window 1360×800 dp; physical 1700×1000 at 125%); 1366×768 and touch/pinch zoom were not verified. Overlays are fixed-size modal panels. The app image is a folder (no installer/MSI). The project is distributed under GPL-3.0; JLaTeXMath (GPLv2+CPE) and Symja (LGPL-3.0) are compatible with that combined distribution, and their notices must be retained (see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)). `Area` and other protected Symja built-ins cannot be redefined as user functions. BASE-N inputs are decimal or `0b/0o/0x`, with the selected base formatting outputs. STAT regressions/std-dev are computed natively in Kotlin (Symja 3.2.0 iteration-limit bugs; see archived Phase 2 notes), with `$data`/definitions still used for n/sums/means/medians/quartiles and a session reset after each STAT compute. Full Phase 2 notes are in [docs/README-phase2.md](docs/README-phase2.md).

## Licensing / attribution

- **Project license: GNU General Public License v3.0** — the full text is in [LICENSE](LICENSE). The source repository and the standalone ZIP are distributed under GPL-3.0.
- Original port code: this repository (Kotlin/Compose UI, graph/script/2D engines, XML/PNG, tests) — no app decompiled code or app theme/help/premium assets are copied. Four APK-derived **data/definition** resources (custom Symja definitions, statistics helper definitions, metric conversion table, constants table) and their provenance/port patches are documented in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
- No Casio/TI manual XMLs, premium images, third-party syntax themes or app icon assets are bundled; the Script Light/Dark/Monokai palettes and graph palette are original colour choices written for this port.
- Third-party libraries keep their own licenses: Symja **LGPL-3.0**, JLaTeXMath **GPLv2 with Classpath Exception**, and the Apache-2.0/MIT/EPL dependencies in the table above. These are compatible with the project's GPL-3.0 distribution; keep the notices in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) and the GPL/LGPL source-availability obligations when redistributing.
