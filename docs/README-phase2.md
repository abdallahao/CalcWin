# CalcWin — Phase 2 desktop scientific calculator (Windows / JVM)

Clean, standalone Windows desktop port of the CalcES scientific calculator, built with **Kotlin + Compose Multiplatform Desktop** on **JDK 21**. This repository implements **Phase 1 (MVP)** plus **Phase 2 (Scientific Modes, Expression Details, Unit Converter, Constants, User Functions and UI Polish)** of `PRE_BUILD_SPEC.md`.

**Phase 2 strict scope:** no graphing and no programming/scripting editor (Phase 3). No Android dependencies, Firebase, ads, Play Billing, telemetry, remote config, anti-tamper, TI-84 emulation or PhotoMath. The app makes **no network calls**.

![CalcWin Phase 2 main window](docs/screenshot-main.png)

*Main window (1360×800 dp, captured offscreen at 125 % Windows scaling): mode bar + tools, expanded display card, 8×6 keypad with amber SHIFT and cyan ALPHA legends above the main label, `,` / S⇌D / EXE / `=` keys, and the collapsible history side panel.*

---

## Requirements & commands

| Tool | Version used here | Notes |
|---|---|---|
| JDK | **21** (Amazon Corretto `21.0.13.1.2`, LTS) | Required for the toolchain and packaging. Set `JAVA_HOME` to a JDK 21 install. |
| Gradle | **8.14.3** (included wrapper) | First run downloads the distribution unless cached. |
| OS | Windows 10 x86-64 (tested, 1920×1080 @ 125 %) | Targets Windows (`%APPDATA%`); the UI is a Compose Desktop window. |
| Network | Only for the first dependency download | Runtime is fully offline. |

```powershell
$env:JAVA_HOME = "C:\path\to\jdk-21"
cd windows_port
.\gradlew.bat test                 # JUnit 5 suite (22 suites, 194 tests)
.\gradlew.bat compileKotlin        # compile the app
.\gradlew.bat headlessCheck        # 152-check windowless runtime verification
.\gradlew.bat run                  # launch the Compose Desktop window
.\gradlew.bat createDistributable  # app image -> build/compose/binaries/main/app/CalcWin
```

`packageMsi` / `packageExe` additionally need the WiX Toolset. `createDistributable` produces the runnable app image without WiX.

---

## What works in Phase 2

### UI polish

- **Mode bar** with `COMPUTE`, `COMPLEX`, `MATRIX`, `VECTOR`, `STAT`, `BASE-N`, `TABLE` and the quick tools **Details (F9)**, **Units**, **Constants**, **Functions** in one scrollable bar.
- **8×6 keypad** with **both secondary legends above the main label**: SHIFT in **amber**, ALPHA in **cyan/blue**; Shift is one-shot, Alpha latches; the main label follows the active layer.
- **Redundant keys removed**: the old History/Theme keypad keys were replaced by **`,`** (argument separator) and **S⇌D** (quick FRAC ↔ DEC toggle). History/theme remain in the top bar.
- **`=` vs evaluate**: physical **`=`** and the keypad **`=`** insert an equation equals sign; **Enter / EXE** evaluate. This enables typing equations such as `x^2=4` while preserving a dedicated evaluate key.
- **Expanded display/result card** with live LaTeX preview and a scrollable multi-line result area (matrices/polynomials breathe comfortably).
- **Collapsible history side panel** (left of the keypad area, right side of the window), recall/delete/clear-all, mode badge per entry.
- Window defaults to **1360×800 dp** (physical 1700×1000 at the tested 125 % scaling), sized so all eight keypad rows, the history panel and overlays fit on a 1920×1080 display. Overlays are 1040–1120×700 dp.
- Material 3 dark/light themes, full physical keyboard support, tooltips/legends in plain language.

### Advanced math syntax & templates

| Feature | Syntax / behaviour |
|---|---|
| Equations | `x^2 = 4` (also `==`); equality binds weaker than `+ -`, bitwise, `∠`, `* /`. Evaluates to `x^2 = 4`; numeric equations give `True`/`False`. |
| Solve | `solve(expr, var)`; `solve(x^2=4, x)` and `solve(x^2-4, x)` (auto `= 0`) → `{{x -> -2}, {x -> 2}}`. |
| Derivative | `d/dx(expr, var)` (alias `diff(expr, var)`) → `D[expr, var]`, e.g. `d/dx(x^3, x)` → `3*x^2`. |
| Integral | `integrate(expr, var)` → `Integrate[...]`; `integrate(expr, var, a, b)` → definite integral (`integrate(x^2, x, 0, 3)` → `9`). |
| Sum / Product | `sum(expr, var, a, b)` (`sum(k^2, k, 1, 5)` → `55`), `product(expr, var, a, b)` (`120`). |
| Limit | `limit(expr, var, target)` (`limit(1/x, x, ∞)` → `0`; `limit(sin(x)/x, x, 0)` → `1` in RAD). |
| Roots / logs | `nthroot(n, x)` → `Surd[x, n]` (`nthroot(3, -8)` → `-2`); `log(x)` base 10, `log(x, base)` (`log(8, 2)` → `3`). |
| Polar complex constructor | `r ∠ θ` — `2 ∠ 30` in DEG → `sqrt(3) + i`; `2 ∠ pi/2` in RAD → `2*i`. `∠` binds looser than `* /` so angles can contain fractions: `2 ∠ pi/2` = `2 ∠ (pi/2)`. |
| Bitwise | Infix `AND OR XOR NAND NOR`, prefix `NOT`; function forms `AND(12,10)`, `OR(...)`, `XOR(...)`, `NAND(...)`, `NOR(...)`; `NOT` binds tighter than the binary ops. |
| Base literals | `0b1010` = 10, `0o17` = 15, `0xFF` = 255 (uppercase/lowercase prefixes and hex digits). |
| User functions | Unknown names followed by `(` are calls, e.g. `Hypot(3,4)` → `5`, `f(3)` for a saved single-letter function (the parser is given the registered function names). |
| Matrix/vector names | `MatA`…`MatD`, `VecA`…`VecD` are recognized symbols and substituted with the saved grids. Uppercase/underscore identifiers such as `MatA`, `N_A`, `c_0` are single symbols; all-lowercase words still split as products (`xy2` = `x*y*2`), and constant symbols such as `mp`, `a0` arrive through the known-symbol set. |
| Templates | COMPUTE template bar inserts `solve(`, `d/dx(`, `integrate(`, `sum(`, `product(`, `limit(`, `nthroot(`, `log(`. COMPLEX palette inserts `i`, `r ∠ θ`, `re(`, `im(`, `conj(`, `arg(`. |

Angle handling from Phase 1 is unchanged: trig, inverse trig, `arg`, `atan2`, `vectorangle` and the polar constructor honour DEG/RAD/GRAD. **Calculus and Details also honour the angle mode**: in DEG, `sin(x)` is lowered to `SinDegree[x]`, so `limit(sin(x)/x, x, 0)` is `pi/180` and `d/dx(sin(x), x)` is `pi*cos(pi*x/180)/180`; use RAD for the standard identities (`1`, `cos(x)`).

### COMPLEX mode

Dedicated palette (`i`, `∠`, `re`, `im`, `conj`, `arg`) on top of the normal keypad; angle-aware `arg`; all Phase 1 complex/polar formatting remains (`a+bi`, polar format, complex LaTeX).

### BASE-N mode

- Base switching **BIN / OCT / DEC / HEX**, bit width **8 / 16 / 32 / 64**.
- Integer results are masked to the selected width (two's-complement/unsigned) and formatted: HEX zero-padded to width/4, OCT padded to ceil(width/3), BIN zero-padded and grouped in 4-bit nibbles (`1111 1111`), DEC unsigned (`-1` at 8 bits → `255`). Non-integer results and non-NORMAL output formats fall back to normal formatting.
- Bitwise buttons insert ` AND `, ` OR `, ` XOR `, ` NAND `, ` NOR `, `NOT `; literal buttons insert `0b`, `0o`, `0x`. Base literals always mean their stated radix regardless of the selected display base.
- Bit-width rules apply at formatting time (`NAND`/`NOR` lower to `BitNot[BitAnd…]`/`BitNot[BitOr…]`; `NOT 5 AND 12` = `8` at 8 bits, `-1` raw).

### MATRIX & VECTOR modes

- Grid editors for **MatA–MatD** (1–4 rows × 1–4 columns) and **VecA–VecD** (2–5 components), cells accept Symja expressions (`1/2`, `sqrt(2)`).
- **Persisted in SQLite** `variable_store` (namespace `matrix`/`vector`, JSON value); loaded when a name is selected, saved by **Save** and before every operation; **Insert** copies the name into the expression.
- Operations: `det`, `inv`, `transpose`, `rank`, `rowreduce`, `eigenvalues`, `eigenvectors`, `trace`, `dimensions`; vectors: `norm`, `normalize`, `dot(VecA, VecB)`, `cross(VecA, VecB)`, `dimensions`.
- **Singular inverse** returns a clear error (`Matrix is singular: inverse does not exist`) instead of Symja's unevaluated `Inverse[...]`; Details omits the inverse for singular matrices.
- Note: `*` is not matrix multiplication in Symja (it threads element-wise); use `dot(...)`. `eigenvectors` returns floating approximations; `eigenvalues` is largest-first.

### STAT mode

- Data grid: `x`, `y` (for 2-var/regressions), optional `freq`; blank rows ignored; frequencies expand rows (max 5000 expanded points); data may be decimals or expressions.
- Presets: **1-Var**, **2-Var**, **Linear**, **Quadratic**, **Logarithmic**, **Exponential** (`y = A·B^x`), **AB Exponential** (`y = A·e^(Bx)`), **Power** (`y = A·x^B`), **Inverse** (`y = A + B/x`).
- `$data` is injected into Symja as expanded `{{x, y}, …}` rows; the app definitions (`NumberOfItems`, `SumX/SumX2`, `MeanX`, `MinX`, `MaxX`, `StatMedian`, `FirstQuartile`, `ThirdQuartile` and Y variants) are evaluated for count/sums/mean/min/max/median/quartiles.
- **Standard deviation/variance and all regressions are computed natively** with the same formulas as the app definitions. Rationale: Symja 3.2.0's `StandardDeviation`/`Total` over real values and `TiLnReg` hit `IterationLimitExceeded` (and could poison the session); the extracted `Ti*` definitions remain in `symja_stats_definitions.txt` for parity and work for integer data. See "Issues" below.
- Outputs: population/sample σ and σ² for x (and y in 2-var), n, sums, mean, min/max, median, Q1/Q3; regression coefficients (Slope/Intercept or a/b/c or A/B), correlation `r` (where defined), `r²`, and the equation (`1 + 2*x`, `3 + 2*x + x^2`, `2 + 3*ln(x)`, `2*3^x`, `2*e^(0.5*x)`, `2*x^2`, `1 + 2/x`).
- Domain checks: linear ≥2 points; quadratic ≥3; log/power need `x > 0`; exponential/AB exponential need `y > 0`; inverse needs `x ≠ 0`.

### TABLE mode

- Evaluate **f(x)** and optional **g(x)** over `[start, end]` with `step` (bounds may be expressions, e.g. `1/2`; negative and fractional steps supported; up to 200 rows).
- Scrollable table with **LaTeX bitmap cells** (with text fallback) for f/g and text for x; **Copy CSV** button (plain-text values, `x,f(x),g(x)` header, CSV quoting).
- Honours angle mode, calc type, user functions and constants/matrix variables; zero step, wrong direction, too many rows, malformed expression and non-numeric bounds return clear errors.

### Expression Details (F9)

`DetailsEngine` analyses the current input and picks a preset: **Expression**, **Polynomial**, **Equation**, **Number**, **Complex**, **Matrix** or **Vector**. The modal panel (F9, or Details next to the result) renders JLaTeXMath sections:

- **Result** (for equations, the equation/solutions).
- **Alternative Forms**: `FullSimplify`, `ExpandAll`, `Factor`, `Apart`, `Together`, and `TrigToExp` when trig is present; deduplicated. For equations the forms apply to `LHS − RHS`; for equations the difference is also simplified/factored.
- **Derivative** (`D` per free variable, up to 3), **Integral** (indefinite, first variable), **Limit** (`→ ∞`), **Solve** (roots; equations use `Solve[eq, var]`; expressions solve `expr == 0`). Conditional/periodic solutions are shown as returned (e.g. `ConditionalExpression`).
- **Number Theory** for integer results: prime factorization, divisors, BIN/OCT/HEX, Roman numerals (1–3999; own converter).
- **Matrix properties**: dimensions, determinant, trace, rank, nullity, inverse (omitted when singular), RREF, transpose, eigenvalues, eigenvectors (numericalized with `N[matrix]` so radicals don't leave them unevaluated).
- **Vector properties**: dimensions, norm, normalized vector.
- **Complex components**: Re, Im, modulus, argument in the active angle unit, conjugate, and polar form `r ∠ θ`.
- `solve(...)` inputs show their solution rules; failures of individual Symja commands are skipped rather than failing the whole panel.

### Unit Converter (Units tool)

- Loads all **40** entries of `metric_conversion.json` (categories: English Metric conversion, Speed and length conversion, Pressure conversion, Power and energy conversion, Temperature conversion, Other).
- Category filter + search over symbol/description/category/order/code (substring; `"gallon"` finds the four US/UK forward/reverse rows).
- **Exact rational evaluation** via `FactorEvaluator`: integers, decimals, scientific notation, fractions, `+ - * /`, parentheses and `{term}` temperature formulas (`({term}-32)/1.8`, `{term}*1.8+32`). Examples: 1 in → `127/50` cm; 1 km/h → `5/18` m/s; 1 kgf/cm² → `196133/2` Pa; 32 °F → `0` °C; 100 °C → `212` °F; −40 maps to −40 both ways.
- Value input (number/fraction/decimal), exact fraction result + 10-decimal approximation, **Insert into expression** (exact rational, or decimal button).
- Every one of the 40 factors is covered by `UnitConverterTest` against an embedded exact-rational table.

### Scientific Constants (Constants tool)

- All **40** constants from `scientific_constants.json`, searchable by symbol/name/unit.
- `<sup><small>…</small></sup>` units are converted to Unicode superscripts (`JT⁻¹`, `m³mol⁻¹`, `NA⁻²`, …), no HTML remains.
- Parser-safe symbols (`mp`, `mn`, `me`, `a0`, `h_planck`, `c_0`, `eps_0`, `N_A`, …) and numeric `valueExpression` / `symjaValue` forms; **Insert symbol** inserts the safe symbol, **Insert value** inserts the numeric literal. The constants' symbols are known to the parser and substituted with values during evaluation; e.g. `mp` evaluates to `1.67262189821E-27`, `c_0` to `299792458`.
- The JSON values are verified against their double values for all 40 constants (exact `BigDecimal` equality and ≤1e-9 relative error in tests).

### User Functions (Functions tool)

- New `user_functions` table (migration 2) seeded with **`Hypot(x, y) = Sqrt(x^2 + y^2)`** (`Hypot[x_, y_] := Sqrt(x^2 + y^2)`) on first run.
- CRUD dialog: list of functions, Insert call, New/Edit/Delete; fields name, parameters (comma-separated), expression, description.
- **Validation via Symja**: identifier rules for name/params, reserved names (`sin`, `sum`, `pi`, `Ans`, …), unique params, 1–8 parameters, expression length; evaluates the `SetDelayed` definition and a test call with arguments 1, 2, …; restores the previous live definition on failure. Protected Symja built-ins (e.g. `Area`) are detected via `Attributes[...]` and rejected with "'Area' is a protected Symja built-in and cannot be redefined".
- Save persists via SQLite, registers the definition on the live session (clearing stale patterns), and removes a renamed/deleted function's old pattern. Renames, updates, deletes and startup registration are covered by tests, including registration on a fresh engine via `setUserDefinitions`.
- Functions are re-registered automatically on every fresh Symja session (timeout/cancellation recovery).
- Max 8 parameters; names are case-insensitive in SQLite (unique NOCASE index); single-letter calls need the function name (the UI provides it; `Hypot`-style multi-letter names auto-detect).

### Persistence summary

- **SQLite** `%APPDATA%\CalcWin\calces.db` (fallback `~/.calcwin`), WAL:
  - migration 1: `history` (exact spec §3.6 columns: `id, created_at, mode, kind, input_json, output_json, input_text, output_text, category_code, source_unit_code, target_unit_code, source_value_json`), index on `created_at DESC`;
  - migration 2: `user_functions` + unique NOCASE name index; `variable_store(namespace, name, value_text, updated_at)`.
  - `schema_migrations` contains versions 1 and 2. History cap defaults to 1000, enforced on insert and via `updateLimit`; entries store the active mode label (`COMPUTE`, `MATRIX`, `TABLE`, …).
  - `variable_store` stores matrix/vector grids as JSON; `user_functions.params_json` is a JSON string array.
- **Settings**: `%APPDATA%\CalcWin\settings.json` (angle, FRAC/DEC, output format, dark/light, history limit 1–10000), atomic write, defaults on missing/corrupt files, unknown keys ignored.
- Migration from a Phase 1 database is additive: tables are created with `IF NOT EXISTS` and migration 2 is recorded; the existing Phase 1 DB was upgraded successfully in the GUI smoke test.

---

## Input syntax quick reference

| Category | Syntax |
|---|---|
| Numbers | `123`, `0.5`, `.5`, `2.5e-3`, `0b1010`, `0o17`, `0xFF` |
| Operators | `+ - * / ^` (`× ÷ − ·`, `**`), unary `-`, postfix `!`, `%`, `div`/`÷R`, polar `∠`, bitwise `AND OR XOR NAND NOR`, prefix `NOT` |
| Grouping | `( … )` |
| Equations | `lhs = rhs` (or `==`) |
| Calculus / analysis | `solve(expr, var)`, `d/dx(expr, var)` / `diff(expr, var)`, `integrate(expr, var[, a, b])`, `sum(expr, var, a, b)`, `product(expr, var, a, b)`, `limit(expr, var, target)`, `nthroot(n, x)` |
| Complex | `i`, `2 ∠ 30`, `re(z)`, `im(z)`, `conj(z)`, `arg(z)` |
| Matrix/vector | `MatA`…`MatD`, `VecA`…`VecD`; `det`, `inv`, `transpose`, `rank`, `rowreduce`, `eigenvalues`, `eigenvectors`, `trace`, `dimensions`, `dot`, `cross`, `norm`, `normalize` |
| Constants / special | `pi`/`π`, `e` (Euler), `i` (imaginary unit), `∞`/`inf`, `Ans`, `PreAns`, plus scientific constant symbols (`mp`, `c_0`, …) |
| Variables | single letters `a`–`z` (except `e` and `i`); `x`, `y`, `z` first-class; user-function names as registered |
| Functions (built-in) | `sin cos tan cot sec csc`, `asin/arcsin …`, `sinh cosh tanh`, `asinh acosh atanh`, `ln`, `log(x)`, `log(x, base)`, `exp`, `sqrt`, `cbrt`, `abs`, `sign`, `floor`, `ceil`, `round`, `factorial`, `ncr`, `npr`, `gcd`, `lcm`, `mod`, `min`, `max`, `atan2`, `arg`, `conj`, `re`, `im`, `vectorangle` (case-insensitive) |

**Implicit multiplication** binds like explicit multiplication (left-assoc): `1/2x = (1/2)*x`, `2x^2 = 2*(x^2)`, `-2^2 = -(2^2)`, `2^3^2 = 2^(3^2)`, `2^3! = 2^(3!)`. `∠` binds between `+ -` and `* /`: `2*3 ∠ 30` = `(2*3) ∠ 30`, `2 ∠ 30 + 1` = `(2 ∠ 30) + 1`, `2 ∠ pi/2` = `2 ∠ (pi/2)`.

**Percent** is lowered as `x/100`; the Percent output format multiplies by 100 (integral → integer, non-integral → decimal; `1/8 → 12.5%`). **DMS** assumes degrees; **div/mod** uses `Quotient`/`Mod`; **polar** uses `Abs` and unit-aware `Arg…` (numeric in DEC mode). **`e`/`i`** stay constants; Alpha exposes the other 24 letters.

---

## Keyboard & keypad

| Key | Action |
|---|---|
| `0-9` `.` `+ - * / ^ ( ) ! % , = ∠` and letters | typed directly into the editor |
| `Enter` / numpad Enter | evaluate |
| `Esc` | close an overlay if one is open; otherwise AC (clear input/result/error; Ans/history kept) |
| `Backspace`, `Delete`, `←/→` | edit / move cursor |
| `↑/↓` | recall older/newer history entry (draft restored) |
| `Ctrl+C/V/X/A/Z/Y` | native text-editor copy/paste/cut/select-all/undo/redo |
| `F2` | toggle history panel |
| `F3` | toggle dark/light theme |
| `F9` | open/toggle Expression Details (also closes other tool overlays) |

Keypad: 8 rows × 6 columns; SHIFT (amber) and ALPHA (cyan) secondary legends are shown above the main label; Shift resets after the next key, Alpha latches. Main-layer special keys: `,`, `=`, EXE, S⇌D; `e` key has `i` on Shift and `n` on Alpha; variables `a–d, f–h, j–z` are on Alpha (plus `x`, `y`, `z` on their own keys). The full 2D template canvas remains deferred to Phase 3.

---

## Project layout

```
windows_port/
├─ build.gradle.kts / settings.gradle.kts / gradle.properties
├─ gradlew / gradlew.bat / gradle/wrapper/           (Gradle 8.14.3 wrapper)
├─ PRE_BUILD_SPEC.md / README.md / THIRD_PARTY_NOTICES.md
├─ docs/screenshot-main.png                           (Phase 2 GUI capture)
└─ src/
   ├─ main/
   │  ├─ resources/
   │  │  ├─ symja_custom_definitions.txt              (97 APK statements; std-dev formulas port-patched)
   │  │  ├─ symja_stats_definitions.txt               (28 stats/regression helpers from the APK)
   │  │  ├─ metric_conversion.json                    (40 unit conversions)
   │  │  └─ scientific_constants.json                 (40 constants)
   │  └─ kotlin/calces/
   │     ├─ Main.kt                                   entry; repos; --headless-check
   │     ├─ math/
   │     │  ├─ AngleMode.kt / CalcType.kt / OutputFormat.kt / EvalConfig.kt / EvalResult.kt
   │     │  ├─ AstLowering.kt                         MathNode → Symja (angles, equations, calculus, matrix ops, bitwise, base literals, variables)
   │     │  ├─ SymjaEngine.kt                         worker, timeout/cancel, session recovery, definitions, user functions, Ans/PreAns, raw eval, BASE-N formatting
   │     │  ├─ BaseN.kt                               NumBase / BaseNConfig / BaseNFormatter
   │     │  ├─ ResultFormatter.kt / PlainTextPrinter.kt / SymjaInputPrinter.kt / LatexPrinter.kt / SymjaExt.kt
   │     │  ├─ StatService.kt                         STAT presets, $data injection, regressions
   │     │  └─ TableService.kt                        TABLE generation + CSV
   │     ├─ details/DetailsEngine.kt                  preset classification + section generation
   │     ├─ input/
   │     │  ├─ MathNode.kt (operators: ADD…DIVMOD, EQUAL, POLAR, AND/OR/XOR/NAND/NOR, unary NOT)
   │     │  ├─ AstJson.kt / Parser.kt / Keymap.kt
   │     ├─ platform/
   │     │  ├─ AppPaths.kt / LatexRenderer.kt
   │     │  └─ HeadlessCheck.kt                       152-check windowless verification
   │     ├─ data/
   │     │  ├─ Database.kt                            schema migrations 1 & 2
   │     │  ├─ Settings.kt / SettingsRepository.kt
   │     │  ├─ History.kt / HistoryRepository.kt
   │     │  ├─ UserFunctions.kt                       model, SQLite CRUD, validation/registration service
   │     │  ├─ VariableStore.kt                       matrix/vector JSON store + Symja variable map
   │     │  ├─ UnitConverter.kt                       Rational, FactorEvaluator, UnitConverter
   │     │  └─ ScientificConstants.kt                 clean units, safe symbols, value/symja forms
   │     └─ ui/
   │        ├─ Modes.kt                               CalculatorMode / ToolPanel
   │        ├─ CalculatorController.kt                state, eval, modes, details, stat, table, user functions, matrices
   │        ├─ CalcApp.kt                             main layout, top/mode bars, display card, keypad, history
   │        ├─ ModePanels.kt                          ModeBar, palettes, BASE-N controls, matrix/vector/stat/table panels
   │        ├─ Dialogs.kt                             Details, Units, Constants, Functions overlays
   │        └─ UiCommon.kt                            theme, chips, buttons, LatexView, OverlayDialog, clipboard
   └─ test/kotlin/calces/tests/                       JUnit 5 suite (22 classes + TestSupport)
```

---

## LaTeX & headless mode

`LatexRenderer` paints JLaTeXMath formulas into an offscreen `BufferedImage` on `Dispatchers.Default`, encodes PNG, decodes with Skia and exposes a Compose `ImageBitmap`; LRU cache (128 entries) keyed by `(latex, fontPx, color, density)`; failures and `ParseException` fall back to plain text. New Phase 2 LaTeX (integrals, sums, products, limits, derivatives, `\det`, matrices, `\mathtt` base strings, `\angle`, rules/equations) is covered by JLaTeXMath acceptance tests and by HeadlessCheck.

**Headless note:** tests, `gradlew headlessCheck` and `--headless-check` set `java.awt.headless=true` before AWT initializes. The interactive Compose window needs AWT's window layer, so the GUI process does not force global headless; LaTeX rendering remains offscreen. `HeadlessCheck` now verifies **152 checks** across Phase 1 and Phase 2: settings, SQLite/migrations, 125 definitions, all output formats, timeout/cancellation/recovery, equations, solve, `d/dx`, `integrate`, `sum`, `product`, `limit`, `nthroot`, `log`, polar, `re/im/arg`, BASE-N bases/widths/bitwise/literals, variable_store round-trip, all matrix/vector operations, STAT $data/1-Var/2-Var/regressions/frequency, TABLE rows/CSV/angle mode, Details sections for every preset, all 40 unit factors (spot + exact), 40 constants/clean units/symbol evaluation, user-function seed/validate/save/update/delete/protected builtin, and JLaTeXMath rendering of the Phase 2 formula surface, result LaTeX and all Details LaTeX.

---

## Dependency versions (pinned)

| Library | Coordinate | Version |
|---|---|---|
| Kotlin (JVM + serialization + Compose compiler plugins) | `org.jetbrains.kotlin.*` | **2.5.0** |
| Compose Multiplatform | `org.jetbrains.compose` plugin / runtime, UI, foundation | **1.13.0** (Material 3 **1.9.0**, Skiko **0.156.1**) |
| Gradle | wrapper | **8.14.3** |
| JDK toolchain | `jvmToolchain(21)` | **21** |
| Symja | `org.matheclipse:matheclipse-core` | **3.2.0** |
| JLaTeXMath | `org.scilab.forge:jlatexmath` | **1.0.7** |
| SQLite JDBC | `org.xerial:sqlite-jdbc` | **3.55.0.0** |
| kotlinx-coroutines | `kotlinx-coroutines-core` / `-swing` | **1.11.0** |
| kotlinx-serialization-json | `org.jetbrains.kotlinx:kotlinx-serialization-json` | **1.13.0** |
| log4j → SLF4J bridge | `org.apache.logging.log4j:log4j-to-slf4j` | **2.26.1** |
| SLF4J implementation | `org.slf4j:slf4j-simple` | **2.0.20** |
| JUnit Jupiter / Platform Launcher | `org.junit.jupiter:junit-jupiter` / launcher | **5.14.5** / **1.14.5** |

**No new dependencies were added in Phase 2** (JSON resources use the existing kotlinx-serialization; exact rationals use JDK `BigInteger`/`BigDecimal`). `compose.desktop.currentOs` / `compose.material3` deprecation warnings are benign.

---

## Tests

`gradlew test` runs JUnit 5 with `java.awt.headless=true`, 1.5 GB heap. **22 suites, 194 tests, 0 failures, 0 errors, 0 skipped** (XML suite time 35.3 s; wall time ~1 min including compile).

| Suite (tests) | Coverage |
|---|---|
| `ParserAndAstTest` (8) | Phase 1 precedence, implicit multiplication, constants/functions, postfix/divmod, Unicode, malformed input (incl. equation edge cases), JSON round-trip with equations, polar, bitwise |
| `ArithmeticAndImplicitTest` (5) | arithmetic, implicit multiplication, postfix, functions/constants, `div` |
| `AngleModesTest` (7) | DEG/RAD/GRAD trig, inverse trig, atan2, arg, hyperbolic, map names |
| `SymbolicDecimalTest` (5) | exact vs decimal, big integers, decimal prefixes |
| `ComplexAndPolarTest` (6) | complex arithmetic, LaTeX, polar in all units, decimal polar |
| `FormattingTest` (6) | DMS, mixed, percent, factorization, divmod, fallbacks, LaTeX |
| `AnsPreAnsTest` (6) | Ans/PreAns tracking, symbolic, errors, reset |
| `EngineTimeoutErrorTest` (8) | init/smoke, constants, syntax errors, timeout/cancel recovery, recursion/iteration limits, definition splitter |
| `LatexPrinterAndRendererTest` (6) | AST/result LaTeX, JLaTeXMath acceptance, cache/HiDPI/fallback |
| `KeymapAndKeypadTest` (8) | bindings (Enter, F9, `=` typed), direct chars incl. `=`, `∠`; keypad grid/layers, `=`/EXE/`,`/S⇌D, secondary legends, Alpha coverage, keypad sequences |
| `HistoryRepositoryTest` (7) | ordering, JSON, persistence, delete/clear, limit, schema/migrations |
| `SettingsRepositoryTest` (6) | defaults, atomic round-trip, corrupt/missing, clamping, paths |
| `CalculatorControllerTest` (12) | evaluation, history, settings, toggles, AC, reload, limits |
| **`Phase2SyntaxTest` (15)** | equations, `solve`, `d/dx`/`diff`, `integrate` (indefinite/definite, RAD + DEG pinned), `sum`/`product`/`limit`, `nthroot`/`log`, polar `∠` (DEG/GRAD/RAD and precedence), `re/im/conj/arg`, implicit mult with variables, 18 parser-error cases, LaTeX templates + rendering |
| **`BaseNTest` (13)** | formatter across bases/widths/negative/overflow/64-bit `BigInteger`, config validation, base literals, bitwise infix/function/precedence/64-bit, base switching/masking, non-integer/non-NORMAL fallback, malformed literals |
| **`MatrixVectorTest` (10)** | data models, `variable_store` schema/CRUD/`toVariablesMap`, symbols, all matrix/vector operations, eigenvalues/vectors, singular inverse error, stored-matrix flow, rational/expression cells |
| **`UserFunctionsTest` (15)** | repo seeding/upsert/sort/case-insensitive lookup/duplicate rejection/delete/params JSON/index, validation (valid + invalid + restore), save→update→rename→delete, seeded `Hypot`=5, `Rect`/built-ins, protected `Area` rejection, fresh-engine startup registration |
| **`UnitConverterTest` (14)** | all 40 entries against exact embedded rationals, 38 linear + 2 temperature formulas (terms 1/0/32/100/−40, round-trips), reciprocal pairs, factor evaluator, categories/search (`gallon`=4), malformed inputs |
| **`ScientificConstantsTest` (7)** | all 40 entries, clean units, safe-symbol mapping, value/symja forms, search, `toVariablesMap`, precision verification |
| **`StatServiceTest` (10)** | 1-Var stats, decimal/frequency expansion, 2-Var stats, linear/quadratic/log/exp/AB-exp/power/inverse regression recovery, model strings, `$data` injection (`Length[$data]`), invalid data/domain errors |
| **`TableServiceTest` (7)** | x² table + g + CSV, 2-column CSV, angle mode (sin(30)=1/2), negative/fractional steps, expression bounds, errors, LaTeX cells |
| **`DetailsEngineTest` (13)** | polynomial sections/values, equation, number theory (36, 2^10), decimal alternative, complex components/polar DEG/RAD, matrix properties, singular inverse omitted, vector, `solve(...)` result, trig RAD (TrigToExp/D/Integral/Limit/Solve), preset classification, LaTeX rendering of every item, non-crashing invalid input |

### Verification results (final Phase 2 build)

Environment: Windows 10 x86-64, JDK 21 (`Amazon Corretto 21.0.13.1.2`), Gradle 8.14.3 wrapper, Kotlin 2.5.0, Compose Multiplatform 1.13.0, 1920×1080 display at 125 % scaling. Built 2026-12-15.

| Check | Command | Result |
|---|---|---|
| Compile | `.\gradlew.bat compileKotlin` | **BUILD SUCCESSFUL**; warnings only (Compose deprecations, unused `runCatching` results, deprecated Symja `evalDouble`). |
| Tests | `.\gradlew.bat test` | **22 suites, 194 tests, 0 failures, 0 errors, 0 skipped** (35.3 s suite time; ~1 min wall incl. compile). |
| Headless runtime | `.\gradlew.bat headlessCheck` | **HEADLESS_CHECK_OK (152 checks)**, 125 definitions/0 failed, 152/152 PASS; no runtime errors. |
| Packaging | `.\gradlew.bat createDistributable` | **BUILD SUCCESSFUL**; image `build/compose/binaries/main/app/CalcWin` (173.9 MB, 275 files). |
| Packaged runtime | `CalcWin.exe --headless-check` | **Exit code 0**, 152/152 PASS; 125 definitions/0 failed (cold init 2.6 s in this run); only Symja/JAS INFO logs on stderr. |
| GUI main window | `CalcWin.exe` (packaged) | Window opens at 1360×800 dp (1700×1000 physical @ 125 %, DPI 120) on a 1920×1080 screen; **all 8 keypad rows**, both legend colors, mode/tools bar, display card and history panel visible in an offscreen capture (`docs/screenshot-main.png`); no exceptions on stderr. |
| GUI Details overlay | `F9` in running app | Modal opens centered and fits the window (final 1120×700 dp); empty input shows the "Enter an expression first" error state; **Esc closes it** and restores the main view (verified in the running app). |
| GUI keypad/template/eval flow | clicks in running app | Mouse clicks on the template/keypad buttons followed by EXE entered and evaluated expressions; the history panel recorded them (e.g. `integrate(5,x)` → `5*x`, definite `integrate(5,x,6,10)` → `20`, `integrate(x^2+2,x,6,10)` → `269.3333333333333`), confirming keypad, templates, evaluation, DB history and the history panel end-to-end. |
| GUI DB migration | running app + SQLite inspection | `%APPDATA%\CalcWin\calces.db`: tables `history, schema_migrations, user_functions, variable_store`; migrations `[1, 2]`; `Hypot` seeded (`["x","y"]`, `Sqrt(x^2 + y^2)`); controller logs "125 definitions, 0 failed, 1 user functions". |
| GUI interaction limits | — | Mouse automation on mode chips and the Units/Constants/Functions/STAT/TABLE/MATRIX/BASE-N panels was not reliably reproducible in the capture session, and expression text could not be pasted via synthetic keys. Those panels are verified by unit/headless suites and shared composables; the main window, Details open/close and keypad/template→EXE→history flow were verified in the running app. Composer-created test history/settings under `%APPDATA%\CalcWin` were deleted afterwards so the first user launch starts fresh. |

Engine startup: 5–12 s cold in this environment (JVM + 125 definitions + smoke check, load-dependent); fresh sessions after timeout/cancellation/poisoning re-initialize in ~65–250 ms.

### Issues encountered during Phase 2 (and resolutions)

- **Symja 3.2.0 iteration-limit bugs on real-valued data**: `StandardDeviation`, `PopulationStdDevX` (custom `Sum[...]`), and `TiLnReg` on decimal data hit `Iteration limit exceeded (100000)`, and after such an abort later evaluations in the same worker could spuriously fail (`sqrt(2)` in decimal mode). Fixes: (a) engine now **drops and rebuilds the worker session** after iteration/recursion aborts (like timeouts), so one poisoned evaluation cannot break the session; (b) `PopulationStdDev`/`SampleStdDevX`/`SampleStdDevY` were port-patched to equivalent vectorized `Total[Power[...]]` formulas (exact for integers/rationals, works for decimals); (c) `TiLnReg` was port-patched to rationalize/normalize `y` and use postfix `N` to avoid the looping form; (d) STAT standard deviation/variance and all regression fits are computed natively in Kotlin with the same formulas as the definitions; `$data` is still injected and the definitions are used for n/sums/mean/min/max/median/quartiles. The `Ti*` definitions remain available (linear/quadratic/exp/AB/power/inverse were verified too); (e) even successful statistics batches with long decimals could leave Symja's numeric state such that a later `N[Sqrt[2]]` looped, so `StatService.compute` resets the worker session at the end and re-injects `$data` into the fresh session (`Length[$data]` remains the expanded row count). Each STAT compute therefore costs one warm session re-init (~100–250 ms).
- **`Area(w, h)` cannot be a user function**: Symja protects the built-in `Area`; `SetDelayed` fails. Main now detects protected built-ins via `Attributes[...]` and reports a clear error; tests use `Rect(w, h)` for the multi-argument case. This is documented as a limitation.
- **Singular matrix inverse** returned the unevaluated `Inverse[...]` as a success. The engine now detects an unevaluated `Inverse` whose determinant is zero and returns `Matrix is singular: inverse does not exist`; Details omits the inverse for singular matrices. Symbolic (non-zero/non-numeric) unevaluated inverses are unchanged.
- **Polar precedence**: initially `2 ∠ pi/2` parsed as `(2 ∠ pi)/2`. `∠` now binds looser than `*`/`/` (`BP_POLAR = 15`) so `2 ∠ pi/2 = 2 ∠ (pi/2)` and `2*3 ∠ 30 = (2*3) ∠ 30`; `2 ∠ 30 + 1` remains `(2 ∠ 30) + 1`.
- **Equation `=` vs evaluate**: physical `=` and keypad `=` now insert `=`; Enter/EXE evaluate. `Keymap.resolve("Equals")` is intentionally null and `'='`/`'∠'` are direct-text characters. The keypad gained `EXE`, and History/Theme were replaced by `,`/S⇌D.
- **Parser identifiers**: uppercase/underscore identifiers are single symbols (`MatA`, `N_A`, `c_0`), while all-lowercase words with digits (`xy2`) still split to `x*y*2`; lowercase constant symbols (`mp`, `a0`) are recognized through the known-symbol set, and user functions are supplied to the parser by the controller.
- **Details `Eigenvectors`** could stay unevaluated for radical matrices; the matrix is now numericalized (`Eigenvectors[N[matrix]]`) so the section always shows direction vectors.
- **Expression Details `Limit`**: Symja returns `DirectedInfinity(1)`; both printers now render it as `∞` (and `i∞`, `-∞`).
- **Angle mode in calculus/Details**: trig is lowered through `SinDegree` in DEG, so `limit(sin(x)/x, x, 0)` is `pi/180` in DEG; tests pin both RAD (`1`, `cos(x)`, `-cos(x)`) and the DEG forms. This is mathematically consistent with the calculator's angle mode.
- **Unknown user-function calls are lower-cased by Symja** when unevaluated (`Rect(3)` → `rect(3)`), while built-ins/registered definitions keep behaviour; not user-visible when the function is registered.
- **Statistics `$data` and labels**: statistic labels intentionally keep the app's symbols (`Σx`, `σx`, `x̄`, `r²`); tests use those labels/prefixes.
- **Window/overlay sizing**: the initial 1380×1000 dp layout exceeded a 1080p screen at 125 % scaling; the window is now 1360×800 dp (physical 1700×1000) with a compact display card/keypad and overlays ≤1120×700 dp. Offscreen capture via a DPI-aware `PrintWindow` was required to validate the real physical size.
- **Compose Desktop headless capture caveat**: the full window is only visible on the interactive desktop; `PrintWindow` on a DPI-unaware bitmap crops/mis-scales the content. Screenshots in `docs/` were captured DPI-aware.

---

## Known limitations & notes

- **Phase 2 scope only**: no graphing, no programming/scripting editor, no full 2D template canvas (Phase 3), no help viewer, no Casio/TI emulation, no PhotoMath. No Casio/TI help XML, premium images, themes or app UI strings are bundled.
- **STAT numeric methods**: standard deviation/variance and regression fits are native (same formulas as the app definitions); the `Ti*` definitions are kept for parity. `r` for quadratic is omitted (as in the app); `r²` is shown. `Exponential` is `A·B^x`; `AB Exponential` is `A·e^(Bx)`.
- **`Area` and other Symja built-ins** (e.g. `Det`, `Norm`) cannot be redefined as user functions; the dialog reports a protected-name error. Up to 8 parameters; validation runs the definition plus one numeric test call; functions are not sandboxed (they run in the same Symja session).
- **Matrix multiplication**: `*` is element-wise/threaded in Symja; use `dot(...)` for matrix-vector/matrix-matrix products. `eigenvectors` is numeric (`N[matrix]`); symmetric/simple diagonal matrices give exact eigenvalues. Nullity uses the app's `Nullity` helper.
- **BASE-N inputs** are ordinary decimal numbers or explicit `0b`/`0o`/`0x` literals; the selected base controls **result formatting** (plus masking by width), not literal parsing. The bit width applies at formatting time; intermediate bitwise results are not masked (`NAND` raw −9, masked 247 at 8 bits). Non-integer results fall back to normal formatting.
- **TABLE** is capped at 200 rows; bounds are numeric/expression values evaluated in DECIMAL; results respect FRAC/DEC and angle mode; CSV exports plain-text values.
- **STAT** expansion is capped at 5000 rows; blank rows are ignored; frequency must be a whole number 1–10000; 2-Var median/quartiles are x-only (matching the app definitions); domain errors are reported before computing.
- **Details** skips individual commands that fail or time out; e.g. `Limit[Sin[x], x → ∞]` shows `Indeterminate`, and periodic Solve results appear as `ConditionalExpression`. Calculations respect the active angle mode.
- **`e`/`i`** remain constants; Alpha exposes the other 24 letters. Alpha/Shift legends are shown even in Shift/Alpha layers (the main label follows the active layer).
- **Implicit multiplication** binds with explicit multiplication (left-assoc); app toggles for implicit multiplication/rationalization are not surfaced.
- **Percent** uses standard arithmetic semantics (`50% = 1/2`, `1+50% = 3/2`), not RPN-style percent.
- **Decimal mode** uses Symja machine `N[...]` and formats ~16 significant digits; it is not the app's 30-digit mode. FRAC mode converts decimal literals to exact rationals.
- **Units** are exact rational conversions only (no unit-aware arithmetic or dimensional analysis); the converter inserts a numeric result (fraction or decimal), not a unit expression. Temperature entries evaluate their `{term}` formulas.
- **Constants** evaluate through safe ASCII symbols (`mp`, `c_0`, …), not the original Unicode symbols; they are substituted with numeric values during evaluation, so expressions show numeric results. Six of the 40 symbols are all-lowercase multi-letter names (`mp`, `mn`, `me`, `atm`, etc.) — those are only recognized as constants through the known-symbol list (typing `mp` in normal expressions resolves to the proton mass, not `m*p`).
- **UI**: default window 1360×800 dp; designed for ≥1920×1080 at 100–125 % scaling (not visually verified at 1366×768). Overlays are fixed-size modal panels. History is an inline side panel (not a drawer). Mouse-click automation for non-Details overlays/modes was not verified in this environment; all data/logic paths are covered by tests/headless.
- **App image** is 173.9 MB: Symja's dependency tree, Compose/Skiko (`skiko-awt-runtime-all`), SQLite native and a jlink runtime (`java.desktop`, `java.logging`, `java.prefs`, `java.sql`, `java.naming`, `java.xml`, `java.management`, `jdk.unsupported`).
- **Logging**: Symja/JAS emit occasional INFO lines on stderr in headless mode (`GroebnerBaseRational`, engine init); the GUI logs engine/controller info. No errors were observed. `gradle test` prints a benign SLF4J notice only if a test triggers engine init logging.
- **Custom definitions/provenance**: `symja_custom_definitions.txt` (97 statements, port-patched std-dev formulas) and `symja_stats_definitions.txt` (28 statements from the app's extra definitions) come from the target APK; the unit/constant JSONs come from the clean asset extraction. Review `THIRD_PARTY_NOTICES.md` before public distribution.
- **JLaTeXMath** is GPLv2 with Classpath Exception; legal review recommended before distribution. **Symja** is LGPL-3.0.

---

## Licensing / attribution

See `THIRD_PARTY_NOTICES.md`. Key points: Symja **LGPL-3.0**; JLaTeXMath **GPLv2 + Classpath Exception** (legal review recommended); SQLite JDBC Apache-2.0; Kotlin/Compose/kotlinx Apache-2.0; SLF4J MIT; Log4j Apache-2.0; JUnit EPL-2.0. Only four data/definition resources come from the target APK (`symja_custom_definitions.txt`, `symja_stats_definitions.txt`, `metric_conversion.json`, `scientific_constants.json`); no Casio/TI documentation, premium images, app themes, sounds or app UI copy are included. "CalcWin" is a placeholder name and is not affiliated with the original publisher.
