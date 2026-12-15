# PRE_BUILD_SPEC — CalcES Desktop (Windows / JVM)

**Status:** pre-build specification only. **No application source code, Gradle project, or build files have been created.**
**Target:** clean, standalone Windows desktop scientific calculator — **Kotlin + Compose Multiplatform Desktop**, JVM (JDK 21 toolchain), Gradle.
**Source of truth for this spec:** the reverse-engineered CalcES APK (`scientific-calculator-pus-991-99-4-4-229.apk`, SHA-256 `E6206FD8…8175`, package `advanced.scientific.calculator.calc991.plus`, v99.4.4.229) and the artifacts under `analysis/`.
**Companion notes (same repo):** `analysis/REPORT.md` (full RE report); `analysis/spec_notes/input_graph.md` (2D input + graphing, 44 KB, every claim cited); `analysis/spec_notes/data_assets.md` (persistence + assets, 55 KB, incl. full SQLite DDL); `analysis/spec_notes/details_presets_titles.txt`, `details_a_map.txt`, `prefs_keys.txt`, `manifest_counts.txt`, `clean_assets_detail.txt`, `symja_api_check.txt`; clean assets extracted at `analysis/logic/assets_clean/` (664 real files, 2,133 decoys logged in `DECOYS.tsv`); custom Symja definitions at `analysis/logic/symja_custom_definitions.txt`.

**Conventions:** `[VERIFIED]` = read directly from decompiled code/resources or from the upstream library source downloaded during this phase; `[INFERRED]` = strongly implied by code shape; `[UNCERTAIN]` = not proven, needs validation or a decision; `[DECISION]` = a human/product choice is required before coding. Paths are relative to `analysis/jadx-out/sources/` unless prefixed.

**Scope of the port (from the brief):** replicate the **math, graphing, unit conversion, and scripting** capabilities of CalcES — **without** Android dependencies, Firebase, AdMob/ads, Play Billing/premium walls, analytics/Crashlytics, remote config, anti-tamper, or any network/account/telemetry machinery.

---

## 0. Executive summary of verified facts & decisions

| Area | Verified conclusion | Evidence |
|---|---|---|
| App architecture | Native Android view app (no `.so`, no WebView in calculator/editor/graph). Custom Android `Canvas` 2D layout for the math editor and for the graph plotter. | §2, `spec_notes/input_graph.md` |
| Math engine | **Symja 3.x** (`n.i.*` obfuscated; `EvalEngine`, `Config`, `F`, `IExpr`, `OutputFormFactory`) + an app-owned token-tree layer (`f.c.g.e.*`) that converts the editor token AST to Symja and formats results. | §1.2–1.5 |
| Angle/output handling | Angle mode is implemented as **custom Symja functions** (`SinDegree`, `SinGradian`, `ArcSinDegree`, `ArgDegree`, `VectorAngleDegree`, 2-arg `ArcTanDegree`, …) registered at startup and selected by name at AST→Symja conversion; results are post-converted back to the selected unit. Output type/format is a `EvaluateConfig` enum pipeline (DMS, polar, complex, mixed fraction, percent, factor-integer, div-mod, symbolic/decimal). | §1.3, `f/c/g/e/a/o/d/b.java`, `o/d/c.java`, `a/r/{a,b,c,d}.java`, `symja_custom_definitions.txt` |
| 2D input | Structured **token-tree buffer** (`f.c.g.d.a.b` = `ArrayList<Token>`; tokens carry type/precedence/associativity/display attrs/nested children) rendered by a custom `Canvas` view; **not** LaTeX/WebView. JLaTeXMath is used only for read-only LaTeX (steps/results/docs/export). | §2.1, `input_graph.md` §A |
| LaTeX rendering | `org.scilab.forge:jlatexmath` (desktop `jlatexmath:1.0.7`) — app ships the `ru.noties.jlatexmath` Android port + its fonts. | §1.6, `view/class_uVdp…`, `f/c/i/j/h.java` |
| Graphing | Native Canvas plotter (`class_TWAzq… extends View`) with items: Cartesian, polar, parametric, implicit (marching-squares bitmap), point, points/line, histogram, boxplot, line, viewport bounds, analysis settings; workspaces saved as DOM XML under `filesDir/graph/<name>.xml`; evaluation via Symja + numeric root finder. | `input_graph.md` §B, `e/o/*` |
| Persistence | **No Room/SQLite/prefs for user content.** History = one JSON file per entry (`filesDir/history/h_<ms>.json`); user functions = `filesDir/userFunction.json`; graph workspaces = XML; settings = SharedPreferences; variables/matrices = `filesDir/vars/*`; license = local files derived from `INSTALLATION` UUID. | §3.5, `data_assets.md` §A |
| Clean assets | 2,797 asset files = **664 real** (≈4.32 MB) + **2,133 decoys** (≈1.13 MB, random-word noise; 1,771 of them fake `help/functions*` trees). Clean extraction + manifest ready. | §3.1–3.4, `MANIFEST.tsv`, `DECOYS.tsv` |
| Custom Symja definitions | 88 assignments / 245 lines / 9,390 chars: degree/gradian trig, statistics (`$data`-based), regression, integration/sum/product/limit helpers, `Permutation`, `MatrixTimes`, `CasioMatrixPower`, `AbsVector`, `Nullity`, `ISurd`, `Percent`, `RandomInt`, `MixedFraction`, `Diagonalization`, `Approx`. | Appendix B, `analysis/logic/symja_custom_definitions.txt` |
| Explicit non-goals | All Android-only, monetization, ad, remote-config, telemetry, anti-tamper, photo-math, and network-account code (see §4.4). | `analysis/REPORT.md` §7–§10 |

**Top decisions required before coding** (full list §5.3): (D1) content licensing policy for help/themes/sounds/fonts/premium images; (D2) Symja 3.2.0 vs a narrower numeric/CAS engine; (D3) 2D editor fidelity for Phase 1 (custom Canvas layout vs text/LaTeX-first MVP); (D4) product scope (which CalcES modes/TI-84 features are in scope for a “clean desktop” product); (D5) licensing model replacement (all features free vs own license) — this spec assumes **all features free, no ads, no telemetry** unless told otherwise.

---

## 1. Verified Symja & JLaTeXMath Integration Spec

### 1.1 Target stack & exact dependency coordinates

**Toolchain (pin at project creation; re-verify patch levels then):**

| Component | Coordinate / version | Notes |
|---|---|---|
| JDK | **21 (LTS)** — `jvmToolchain(21)` | Compose Desktop supports JDK 11+, but `jpackage` native packaging needs JDK 17+. Symja 3.2.0 is compiled for Java 11 (`maven.compiler.release=11`). |
| Kotlin | `org.jetbrains.kotlin.jvm` **2.4.21** (latest 2.4.x line; 2.5.0 exists — **verify pairing**) | Compose compiler plugin version must equal Kotlin version. CMP 1.13.0 requires Kotlin ≥ 2.1.0; docs say latest CMP is compatible with latest Kotlin. `[VERIFY]` when scaffolding. |
| Compose Multiplatform | `org.jetbrains.compose` **1.13.0** (latest stable on Maven Central, released 2026-11-30; supports Windows 10 x86-64/arm64) | Use `compose.desktop.currentOs`; Material 3 via `compose.material3`. Compose compiler plugin: `org.jetbrains.kotlin.plugin.compose` (same version as Kotlin). |
| Gradle | Latest 8.x/9.x compatible with the pinned Kotlin plugin (`[VERIFY]` via Kotlin compatibility guide) | Wrapper pinned; JDK 21 runs the daemon. |
| Serialization | `org.jetbrains.kotlin.plugin.serialization` (Kotlin version) + `org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0` | History token trees, settings, import/export. |
| SQLite | `org.xerial:sqlite-jdbc:3.55.0.0` (Maven metadata 2026-12-09) | Raw JDBC, no ORM (see §3.6). Bundles native Windows x64 DLL. |
| Coroutines | `org.jetbrains.kotlinx:kotlinx-coroutines-core` + `kotlinx-coroutines-swing` (latest 1.x; `[VERIFY]`) | Background evaluation / LaTeX rendering. |
| Logging | `org.apache.logging.log4j:log4j-to-slf4j` + `org.slf4j:slf4j-simple` (or `log4j-core`) | Symja pulls `log4j-api`; without a provider you get warnings (`[VERIFY]` provider combo). |
| Tests | `org.junit.jupiter:junit-jupiter` (5.x/6.x current — `[VERIFY]`) + `kotlin-test-junit5` | Characterization corpus (§5.5). |

**Core math dependencies (exact):**

| Library | Coordinate | Version | License (verified from POM/repo) | Notes |
|---|---|---|---|---|
| **Symja core** | `org.matheclipse:matheclipse-core` | **3.2.0** (latest on Maven Central; released ~2026-04) | **LGPL-3.0** | Transitively pulls `matheclipse-parser`, `matheclipse-external`, `apfloat`, the `hipparchus-*` family, `guava`, `commons-lang3/text/csv/codec/io`, `logicng`, `fastutil-core`, `janino`, `univocity-parsers`, `Paguro`, `choco-solver`, `kryo`, `ascii-table`, `AdaptiveQuadrature`, `mfl-core`, `log4j-api`, `j2html`, `javapoet`. Heavy tree → measure distribution size; consider `jlink`/app-image. Core depends on `matheclipse-parser` (so `EvalEngine.parse/evaluate(String)` works); you may declare `matheclipse-parser:3.2.0` explicitly.
| **JLaTeXMath** | `org.scilab.forge:jlatexmath` | **1.0.7** (latest; 2018) | **GPLv2 with Classpath Exception** | Pulls `jlatexmath-font-greek:1.0.7`, `jlatexmath-font-cyrillic:1.0.7` (per POM). `jlatexmath-1.0.7.jar` is 654 KB and **already contains base fonts** (`org/scilab/forge/jlatexmath/fonts/**` XML+TTF, 300 jar entries). Only needed for read-only LaTeX display/export. **GPLv2 + CPE = legal review required** (§5.2).

**Upstream facts verified against the actual downloaded sources** (`tools/maven/core-src`, `tools/maven/parser-src`, `tools/maven/jlatexmath-1.0.7.jar`):
- `EvalEngine`: `EvalEngine()`, `EvalEngine(boolean relaxedSyntax)`, `…(String sessionID, int recursionLimit, int iterationLimit, PrintStream out, …)`; `IExpr evaluate(String)`, `IExpr evaluate(IExpr)`, `IExpr parse(String)`, `IExpr parse(String, boolean explicitTimes)`, `setRecursionLimit(int)`, `setIterationLimit(int)`, `setRelaxedSyntax(boolean)`.
- `F` (org.matheclipse.core.expression.F): `F.eval(IExpr)`, `F.eval(String)`, static function constants (`Sin`, `Cos`, `D`, `Integrate`, `Sum`, `Product`, `Limit`, `Solve`, `NSolve`, `Factor`, `FactorInteger`, `FactorSquareFree`, `Simplify`, `FullSimplify`, `Expand`, `ExpandAll`, `Apart`, `Together`, `TrigToExp`, `TrigExpand`, `Maximize`, `Minimize`, `N`, `Divisors`, `IntegerLength`, `PrimeQ`, `MatrixQ`, `VectorQ`, `Eigenvalues`, `Eigenvectors`, `Det`, `Tr`, `Inverse`, `RowReduce`, `MatrixRank`, `PseudoInverse`, `Transpose`, `CharacteristicPolynomial`, `Dimensions`, `Normalize`, `Norm`, `Cross`, `Dot`, `VectorAngle`, `ContinuedFraction`, `RomanNumeral`, `Coefficient`, `Discriminant`, `Variables`, `FreeQ`, `PolynomialQ`, `SquareMatrixQ`, `DiagonalMatrix`, `Factorial`, …).
- `OutputFormFactory`: `get(boolean relaxedSyntax)`, `get(…)`, `toString(IExpr)`, `print…` (the app uses `n.i.b.h.f.f.R(true, b)` / `S(true, b, width, height)` which map to these; `R(true, …)`/`S(true, …)` = `OutputFormFactory.get(relaxed, …)` variants — `[VERIFY]` exact overloads in 3.2.0).
- `TeXFormFactory` / `MathMLFormFactory` exist in `org.matheclipse.core.form.tex` / `.mathml` — available as a fallback/alternative to the app’s custom LaTeX printer (`[VERIFY]` output parity).
- `Config`: `DEFAULT_RECURSION_LIMIT = 512`, `DEFAULT_ITERATION_LIMIT = 1000`, `MAX_AST_SIZE`, `MAX_OUTPUT_SIZE`, `MAX_BIT_LENGTH`, `MAX_PRECISION_APFLOAT = 512`, `USE_EXTENDED_PRECISION_IN_N`, `MATRIX_TEXFORM`, … (see §1.3 for app limits).

> **APK Symja version:** `[UNCERTAIN]` exact patch. Class/field layout (`n.i.b.f.e` EvalEngine, `n.i.b.f.c` Config, `n.i.b.g.e0` = F, `n.i.b.m.c0` = IExpr, `n.i.b.h.f.f` = OutputFormFactory) matches the Symja 3.x family (3.0.0 era). Target **3.2.0** (Java 11, latest) and re-verify the handful of APIs above when wiring; differences to check: `EvalEngine` constructor shape (`new EvalEngine(new Config(z), true, 0)` in app vs 3.2.0 public constructors), `Config` static vs instance API, `OutputFormFactory` `R/S` overloads, and any renamed `F` symbols.

### 1.2 The app’s evaluation model (what must be replicated)

**Central config object (`EvaluateConfig`, `f/c/g/e/a/r/c.java`) — `[VERIFIED]` from its `toString()` at line 382 and setters in `e/h/b/k/a.java`:**

| Field (app name) | Getter/Setter | Values / source | Port model |
|---|---|---|---|
| `variablesToBeKept` | `x2`, `T2(…)/A()` | `Set<String>` of variables preserved across evaluations (state vars/matrices) | `EvalConfig.variablesToKeep` |
| `angleUnit` | `y2`, `D3()/c()` | `a {DEGREE("DEG"), RADIAN("RAD"), GRADIAN("GRA")}` | `AngleMode` |
| `calculateType` | `z2`, `a4()/i()` | `b {DECIMAL("DECI"), SYMBOLIC("FRAC")}` | `CalcType` |
| `outputFormatType` | `A2`, `R7()/k()` | `d {NORMAL, POLAR_COORDINATES, COMPLEX, DMS, POLAR_TO_RECT, RECT_TO_POLAR, DIV_MOD, FACTOR_INTEGER, MIXED_FRACTION, PERCENT}` | `OutputFormat` |
| `complexOutputType` | `B2`, `r5()` | `d` (`COMPLEX` default, or `POLAR_COORDINATES`) | `ComplexOutput` |
| `complexMode` | `C2` | bool | complex mode on/off |
| `keepAllVariable` | `D2`, `q7()` | bool | keep session variables |
| `bitSize` | `E2`, `T3()/v()` | `p.b.q {BIT_8, BIT_16, BIT_32, BIT_64}` | base-n width (default 32) |
| `useGxFunction` | `F2`, `oa()` | bool (`pref_key_table_use_gx` default true) | table mode uses g(x) |
| `statisticsType` | `G2`, `M8()` | `f.c.g.i.a.d` (1-VAR, LINEAR_REG, QUADRATIC_REG, LOGARITHMIC_REG, E_EXPONENTIAL_REG, AB_EXPONENTIAL_REG, POWER_REG, INVERSE_REG) | statistic model enum |
| `useFrequencyColumnInStatMode` | `H2`, `ea()` | bool (`key_pref_stat_frequency` default true) | stat freq column |
| `engine` | `I2`, `G5()` | `c.a {SYMJA, JCM, JSX}`; **settings builder always selects `SYMJA`** (`e/h/b/k/a.java:38`) | port: `SYMJA` only (JCM/JSX are legacy; JSX only affects text/HTML rendering — `input_graph.md` B.1) |
| `autoDetectDms` | `J2`, `G3()` | bool (`pref_key_auto_detect_dms`, default true) | DMS auto-detection |
| `implicitMultiplication` | `K2`, `j7()` | bool (`pref_key_implicit_multiplication`, XML default true; getter fallback false) | implied multiplication |
| `exactlyExponentiation` | `L2`, `R5()` | always `true` in settings builder (`k/a.java:43`) | `pref_key_calculate_exp_exactly` |
| `percentType` | `M2`, `Z7()` | int 0/1 (`pref_key_percent_calculate_type`; default `percent_calculate_type_rpn_value` → 1) | percent semantics (RPN-style vs add-on) |
| `highPrecisionMode` | `N2`, `T6()` | bool (`e.t.a.v()` returns `false` in this build) | arbitrary-precision switch (`[UNCERTAIN]` product intent) |
| `precision` | `O2`, `r8()` | default 30 in config; settings path passes `e.t.a.n()` (100, graph-interface method?) — `[UNCERTAIN]`; treat as configurable digits (default 30, validate 20–100) | precision digits |
| `ti84Model` | `P2`, `W9()` | bool from `e.d.q.i.g(...)` (TI-84 model settings) for TI-84 mode | out of scope unless TI-84 mode included |

Defaults in `EvaluateConfig` constructor: `angleUnit=RADIAN`, `calculateType=SYMBOLIC`, `outputFormatType=NORMAL`, `complexOutputType=COMPLEX`, `useGxFunction=true`, `statisticsType=SINGLE_VAR`, `autoDetectDms=true`, `implicitMultiplication=true`, `exactlyExponentiation=true`, `precision=30`, `ti84Model=false`. **User settings defaults** (from `res/xml` preference screens; override the above): angle **DEGREE**, fraction/symbolic output **“fraction”** (`pref_key_fraction` default = `output_fraction_value`, per `e.t.a.w0()`), complex output **COMPLEX**, CAS **on**, implicit multiplication **true** (XML), auto-detect DMS **true**, auto-add-multiply-before-fraction **true**, bit size **32**, history sort **newest first**, traditional form **false**. See §3.5 for the full settings table.

**Evaluation entry points (`f.c.g.e.a.g` = `MathEvaluator`, singleton `F()`):**

- Static facade: `A(ast, cfg)` = `B(ast, cfg, true)`; `B` = `C(ast, cfg, z, true)`; `C(...)` is the core pipeline (`f.c.g.e.a.g.C`):
  1. clone token AST, normalize (`n.b`, `f.c.g.e.d.e.c`), apply config tweaks (`K(ast, cfg)` — infers symbolic/decimal in some cases),
  2. choose output format `G(ast, cfg)` and result post-processors `I(ast, cfg)` (complex/DMS/div-mod/polar/…),
  3. convert tokens → Symja tree via `f.c.g.e.a.o.a.x(ast, cfg)` and render canonical string `.c(cfg)`,
  4. evaluate (or take pre-built Symja string) → format result (`p/l/j/m/n/k` paths) → result handle `f.c.g.e.a.u.h`,
  5. catch `s.f.c` (unsupported/inexact?) → retry once with a cloned config: `R5(false)` (not exact), `T6(true)` (high precision), `s8(true)` (numeric fallback); raise/convert errors (`s.a`, `s.b`, `s.c`, `s.d`, `s.e`, `s.g.*`).
- String/engine helpers: `F().a(String)`, `.b(String)`, `.c(String)`, `.d(String)`, `.f(IExpr)`, `.g(IExpr)`; `g.eval` guarded by a thread pool + timeout (`f25028o = 60000 ms`), interrupt/abort hooks (`n.i.b.a.b.j(false/true)`), and a lock (`Semaphore(1)` around initialization/eval entry) — port should use a dedicated evaluation worker with cooperative cancellation/timeout.
- Limits configured in `MathEvaluator` ctor: `EvalEngine.setRecursionLimit(512)`, `setIterationLimit(100000)`; static config fields `n.i.b.a.b.f29656b = 4096`, `n.i.b.a.a.f29645f = 3276800` (Symja `Config` limits — `[UNCERTAIN]` which fields; 3.2.0 equivalents are `Config.MAX_*`). Timeout 60 s (`f25028o`). App runs with `largeHeap=true`.
- **Recommendation:** port a `MathEngine` facade with one dedicated `EvalEngine` per worker (or a single serialized engine protected by a mutex), same limits (recursion 512, iteration 100000, precision ≤ 512, 60 s timeout), and a cancel-on-timeout strategy (interrupt worker + create a fresh engine; Symja `EvalEngine` and the global `F`/`Config` state are not safe for uncontrolled concurrency — `[VERIFY]` behavior with 3.2.0).

### 1.3 Angle modes, symbolic/decimal output, and output formats (wrapping Symja)

**Angle modes — exact app mechanism `[VERIFIED]`:**

1. **Startup definitions:** the app evaluates a block of custom Symja definitions (`f.c.g.e.a.q.b.a.f25120a`; extracted verbatim to `analysis/logic/symja_custom_definitions.txt`, 88 `:=` assignments). The degree/gradian block is:

   ```
   SinDegree[x_] := Sin[x * Pi / 180];      SinGradian[x_] := Sin[x * Pi / 200];
   CosDegree[x_] := Cos[x * Pi / 180];      CosGradian[x_] := Cos[x * Pi / 200];
   TanDegree[x_] := Tan[x * Pi / 180];      TanGradian[x_] := Tan[x * Pi / 200];
   CotDegree[x_] := Cot[x * Pi / 180];      CotGradian[x_] := Cot[x * Pi / 200];
   SecDegree[x_] := Sec[x * Pi / 180];      SecGradian[x_] := Sec[x * Pi / 200];
   CscDegree[x_] := Csc[x * Pi / 180];      CscGradian[x_] := Csc[x * Pi / 200];
   ArcSinDegree[x_] := ArcSin[x] * 180 / Pi;   ArcSinGradian[x_] := ArcSin[x] * 200 / Pi;
   ArcCosDegree[x_] := ArcCos[x] * 180 / Pi;   ArcCosGradian[x_] := ArcCos[x] * 200 / Pi;
   ArcTanDegree[x_] := ArcTan[x] * 180 / Pi;   ArcTanGradian[x_] := ArcTan[x] * 200 / Pi;
   ArcCotDegree[x_] := ArcCot[x] * 180 / Pi;   ArcCotGradian[x_] := ArcCot[x] * 200 / Pi;
   ArcSecDegree[x_] := ArcSec[x] * 180 / Pi;   ArcSecGradian[x_] := ArcSec[x] * 200 / Pi;
   ArcCscDegree[x_] := ArcCsc[x] * 180 / Pi;   ArcCscGradian[x_] := ArcCsc[x] * 200 / Pi;
   ArcTanDegree[x_, y_] := ArcTan[x, y] * 180 / Pi;  ArcTanGradian[x_, y_] := ArcTan[x, y] * 200 / Pi;
   ArgDegree[x_] := Arg[x] * 180 / Pi;      ArgGradian[x_] := Arg[x] * 200 / Pi;
   VectorAngleDegree[x_, y_] := VectorAngle[x, y] * 180 / Pi;
   VectorAngleGradian[x_, y_] := VectorAngle[x, y] * 200 / Pi;
   ```
   (All are in `symja_custom_definitions.txt` — use that file as the source of truth; copy it as a resource in the port rather than retyping.)
2. **Verification at startup** (`g.s()`): evaluate `SinDegree(x)` and `SinGradian(x)` and compare with `Sin(Pi x/180)` / `Sin(Pi x/200)`; if mismatch, re-register all definitions (`u()`), then re-check. Port should do the same smoke check once at init (log a warning and fail fast if the definitions did not register).
3. **AST→Symja rewrite** (`f.c.g.e.a.o.d.c` + `o.d.b.E4/T1/T()`): for angle-sensitive functions (`sin, cos, tan, cot, csc, sec, arcsin, arccos, arctan, arccot, arcsec, arccsc, arg, vectorangle` and the app’s Pol/Rec helpers), the converter emits the `…Degree` / `…Gradian` symbol when `angleUnit != RADIAN`; other functions whose name is in the angle-handling map get a `Degree`/`Gradian` suffix when the config says so. Inverse functions return the selected unit directly. In `o.d.b.E4` the computed string is e.g. `SinDegree(arg)` / `ArcSinDegree(arg)`; the default branch rewrites non-trig angle functions (`T()` check) and otherwise uses RADIAN for the inner call.
4. **Result post-conversion** (`g.java:359`): if `angleUnit != RADIAN` and `f.c.g.e.a.u.w.e(result)` (result still contains a Degree/Gradian form), the result is re-converted to internal tokens rather than printed raw (`bVar` vs `n(c0Var)`); `e.h.b.p`/`u.w` also handle converting numeric results for display. `[INFERRED]` details of `u.w.e`; port must test `sin(30)` → `1/2` in DEG, `arcsin(1/2)` → `30`, `atan2`/`Arg`/`VectorAngle` in DEG/GRAD, and mixed expressions (`sin(30)+cos(60)`), complex polar.
5. **Port wrapper design:**
   - Register the full `symja_custom_definitions.txt` (or at minimum the angle block + any functions you keep) at engine init by evaluating each definition (split on top-level `;`/newlines; `EvalEngine.evaluate(defString)`); `[UNCERTAIN]` whether `:=` lines with blocks/conditions require statement splitting — test with 3.2.0; the app evaluates the whole list entry-by-entry (`g.v(list)` → `this.r.a(it.next())`).
   - Keep an explicit `ANGLE_FUNCTION_MAP`: `canonicalTag -> (baseSymjaName, inverse: Boolean, arity)`; when lowering tokens to Symja names, emit `base + DEG/GRAD` suffix if configured; keep `RADIAN` → plain names. Do **not** multiply arguments by `Degree`/`Pi/180` in a generic wrapper (that breaks `Sin` vs `ArcSin` and 2-arg/`Arg`/`VectorAngle` forms).
   - For result-to-UI, run the configured output pipeline; for numeric display, if `angleUnit != RADIAN` and output is a unit-sensitive expression, prefer converting to the unit form via the same definitions (`result = result * 180/Pi` style, or keep symbolic definitions and let `N`/format handle it) — verify parity on a golden corpus.

**CAS on/off + symbolic vs decimal (`g.q`):** if `CAS enabled` (`pref_key_cas`, default true) **and** `calculateType == DECIMAL` → evaluate `N(expr)` (app uses `e0.R5(c0)` before further processing — `R5` maps to Symja’s `N`; `[UNCERTAIN]` symbol-name mapping; validated by context `g.q`: `(cVar.H0() && cVar.i() == b.DECIMAL) ? e0.R5(c0) : c0`). If `SYMBOLIC` → keep exact form. When CAS is **off**: numeric evaluation only (`e.h.b.k.a` still sets `engine=SYMJA`; `H0()=false` disables the CAS branch). Port: implement `symbolic: Boolean` (from `pref_key_cas` + output fraction/decimal) and `numericN: Boolean` mirroring this branch; add the fallback retry (numeric/high precision) on failure, like `g.C`’s catch.

**Output formats (`d` enum) — selection & post-processing (`f.c.g.e.a.g` + `e.h.b.p` + `f/c/g/e/d`):**

| Format | Trigger (app) | Symja/port implementation | Evidence |
|---|---|---|---|
| `NORMAL` | default | result as formatted (symbolic or numeric) | `g.G` default |
| `COMPLEX` | complex output (default), or `cVar.f0()` complex mode | `a+bi` (complex output type); complex mode; `e0` complex forms | `a/r/c`, `g.G` |
| `POLAR_COORDINATES` | `complexOutputType == POLAR` or `FUN_POL` | modulus/argument; `g.j`/`l` helpers; `e.h.b.p` labels | `e/t/a.E()`, `g.G` |
| `POLAR_TO_RECT` / `RECT_TO_POLAR` | `FUN_POL` / `FUN_REC` tokens | convert polar/rect forms (`g.m`/`g.n`) | `a.g.java` cases 8–9 |
| `DMS` | output-format key / auto-detect DMS | degrees-minutes-seconds decomposition (`f.c.g.e.d.b.c` DMS normalization; `u.w` DMS helpers; label `output_format_dms`) | `e/t/a`, `e/d/n/a` |
| `DIV_MOD` | `OPERATOR_QUOTIENT` | `Quotient` + `Mod` (app builds both: `g.j`: `Mod(a,b)`, `Quotient(a,b)`, result `u.c`) | `g.j` |
| `FACTOR_INTEGER` | output-format key (prime factor) | `FactorInteger`; `e.h.b.p` label `prime_factor` | `u.v` + `e.h.b.p` |
| `MIXED_FRACTION` | output-format key / mixed-fraction token | `MixedFraction` definition (custom) + `u.b0.c` post-processor | `symja_custom_definitions.txt`, `g.C` case 6, `u.v` |
| `PERCENT` | output-format key / percent operator | `Percent` definition (`expr/100`) + `u.b0.d` post-processor | `symja_custom_definitions.txt`, `g.C` |
| `SYMBOLIC`/fraction vs decimal (not a `d` enum; `b` enum + result kinds) | `calculateType` + output type tokens (`→a+bi`, `≈`, etc.) | result kinds `f.c.g.e.a.u.v`: `FRACTION`, `DECIMAL`/`NUMERIC`, `COMPLEX_NUMERIC`, `REPEATED_DECIMAL`, `MIXED_FRACTION`, `DMS`, `POLAR`, `SYMBOLIC_ROOTS`, `NUMERIC_ROOTS`, `OCTAL/BINARY/HEXADECIMAL` (base-n), `PRIME_FACTOR`…; labels in `e.h.b.p` | `f/c/g/e/a/u/v.java`, `e/h/b/p/*` |

**Port recommendation:** model result formatting as an explicit ordered pipeline in Kotlin:

```
tokens --lower--> canonical Symja expression string
       --Symja eval (CAS on/off, N/ symbolic)--> IExpr result
       --convert back--> EvalResult { symjaExpr, tokens, plainText, latex, numericValue? }
       --format selection--> apply at most one of: DMS | polar/rect | complex | mixedFraction | percent | factorInteger | divMod | base-n
       --render--> LaTeX (custom printer) + plain text (OutputFormFactory / MICROSOFT-like)
```
Keep the format enum values identical to the app (they are also user settings values) and add tests per format; do not overfit to the app’s private helper classes.

**Reported error handling (`f.c.g.e.a.s.*`, `e.h.b.p`, `f.c.g.e.d.c.r/s`):** distinguish syntax errors, unsupported functions, data-type errors, non-square matrices, “ResultIsTooLong” (text formatter returns that sentinel when output exceeds width/height), memory/iteration limits, and timeouts; surface localized messages (the app has many `R.string.error_*` / `message_*` strings — reuse wording only after checking licensing; see §3.4).

### 1.4 AST ↔ Symja bridge (what the port must reproduce)

**Verified pipeline** (paths relative to sources):
1. **Editor state** = token list `f.c.g.d.a.b` (`ArrayList<f.c.g.e.f.k.g>`); each token has `f.c.g.e.f.c` type enum, `f.c.g.e.f.a` associativity, precedence, display attrs, nested child token list (`input_graph.md` A.1).
2. **Normalization before eval:** `f.c.g.e.d.c.b(ast, cfg, z)` → `f.c.g.e.d.b.c` (DMS), `f.c.g.e.d.c.d/i` (matrix/vector/list flattening into `f.c.g.e.f.g.*`/`f.c.g.e.f.m.*`), `f.c.g.e.a.n.*` (algebraic normalization), optional `n.c` (when `cfg.l0()`).
3. **Token AST → Symja:** `f.c.g.e.a.o.a` (`AstParser`) converts the flat/nested token stream into Symja node wrappers (`f.c.g.e.a.o.d.*`: `d.a` numbers?, `d.b` functions/operators, `d.c` constants/format, `d.e` matrix/list, `d.g` numbers, `d.h`/`d.i`/`d.k` special forms), handling matrices, vectors, sums/products/integrals/limits/derivatives, complex/polar, base-n, DMS, etc. Then:
   - `.c(cfg)` → **canonical Symja expression string** (with angle rewrites) — used for evaluation and for details (`f.c.g.e.d.c.w`).
   - `.e(f.c.g.e.a.o.b)` → **display string** in `DEFAULT` or `MICROSOFT` form (`f.c.g.e.d.j.d.c(fmt)` chooses printer: `j.a` = LaTeX printer (21 KB, `\frac`, `\sqrt`, `\int`, `\sum`, `\prod`, `\lim`, `\begin{matrix}`, `\left(…\right)`, `\textnormal`, maps for `OPERATOR_MUL → \times`, `B_PARENTHESES → \left(`, `CONST_PI → \pi`, …); `j.e` = text-ish printer with word replacements like `gcd → " gcf "`); `f.c.g.e.d.j.c` = printer interface; `j.b` = escape map.
   - `.c(cfg)` returns a Symja *input* string; `.e(fmt)` returns a *rendered* string (so the same Symja node tree can produce both evaluation input and output text; the app uses `e(DEFAULT)` for LaTeX-like output and `e(MICROSOFT)` for “Office”/plain notation — `[UNCERTAIN]` exact target format; treat as two named printers and keep both if copying the pipeline).
4. **Symja → tokens (reverse):** `f.c.g.e.a.o.e.a` converts Symja result nodes to internal tokens (used for structured results / plot / conversions); `f.c.g.e.a.u.w.*` converts results to tokens/strings; `f.c.g.e.d.c.n(IExpr)` = `l(r(c0), DECIMAL)` where `r(c0)` prints via `OutputFormFactory` (`n.i.b.h.f.f.R(true, b).d(sb, c0)`), then the internal text parser (`f.c.g.e.d.k.c` / `f.c.g.e.d.d.a`) re-parses; `f.c.g.e.d.c.s(c0, w, h)` = bounded formatter (`S(true, b, w, h)`, returns `"ResultIsTooLong"` when it overflows).
5. **Text ↔ tokens:** text→tokens `f.c.g.e.d.c.k/l/m(str[, base])` → `f.c.g.e.d.d.a(str, p.a)` → parser `f.c.g.e.d.k.c` (numbers: regex in `k/c.java`; operators/identifiers/functions); LaTeX→tokens parser `f.c.g.e.d.k.f` (“LaTeXConverter”) / `d.i.*` (`i.b` etc. implement `f.c.g.e.d.k.d`); token→text `f.c.g.e.d.c.e/f` using per-token `M8()` and number format (`h.c.ee(p.a)`), matrix/list `{…}` via `c.o`, `c.x` debug type names.
6. **AST JSON round-trip:** `f.c.g.e.c.c.b(ast, jsonObject)` → `{"tokens":[…],"version":"1.0"}`; reader `f.c.g.e.c.a.f(json)` rebuilds tokens by type enum + token factory (`e` in `c/a.java` dispatches to `f.c.g.e.f.d.b.c`, `f.c.g.e.f.g.c.b`, `f.c.g.e.f.j.a.a`, `f.c.g.e.f.f.a.a`, `f.c.g.e.f.e.a.d`, `f.c.g.e.f.h.a.d`, `f.c.g.e.f.i.*`, `f.c.g.e.f.l.*`, `f.c.g.e.f.k.*`, etc.). Number token keys: `displayRadix`, `bitSize`, `value`, `rationalize`, optional `highPrecision`; base token keys: `type`, `precedence`, `associative`, `symbol`, `attrs`, `indexInList`, `dependenceIndexes` (`data_assets.md` A.1.2). **Port:** treat the token tree as an opaque versioned JSON blob in history; design your own stable AST schema (canonical JSON) and keep a migration path for v1.
7. **Derivative/integral/sum/limit builders:** details and editor create these tokens directly (`f.c.g.e.d.g.h/m/n/f`, `e.d.q.h.h1/k1/l1/j4`; `e/j/g/a.java` derivative/integral/limit/min/max) — `input_graph.md` A.3 tabulates tokens/factories. For the port, build these nodes in the AST + a `lowerToSymja` mapping using `D`, `Integrate`, `Sum`, `Product`, `Limit` with proper variable/bounds (see §2.2).
8. **TeX parser `f.b.*`:** app includes a separate TeX parser (`f.b.a.k.c`; “Expected TeXSubscript but found”) — caller not traced `[UNCERTAIN]`; likely for LaTeX/MathML import or MathSteps interop. **Port:** defer; use a LaTeX parser only if importing LaTeX is in scope (Phase 2/3 optional; `f.c.g.e.d.k.f` is the app’s own LaTeX→tokens parser).
9. **LaTeX output for read-only display:** app converts Symja result → tokens → `j.a` printer → LaTeX → `ru.noties.jlatexmath` view; or `e.d.c` passes `f.c.g.e.d.c.q(tokens, MICROSOFT)` as `"latex"` extra to an external MathSteps-style activity `[UNCERTAIN]`; the `MathJaxFragment` (`e.d.l.c`) renders steps/results with `view/class_uVdp…` (`setLatex(String)`). Port: same shape, but with desktop `jlatexmath` and a real math renderer (§1.6).

**Port recommendation:** keep the app’s proven layering but simplify the engine internals:
- `TokenType` enum (port the subset needed, names close to `f.c.g.e.f.c`), `Token` sealed data classes (operators, functions, constants/variables, digits/numbers, brackets, format tokens, matrix/vector, placeholders), `TokenTree` = ordered token list with nested child lists; canonical JSON serializer; text parser; LaTeX printer; Symja lowering + reverse converter.
- **Do not** try to port `f.c.g.e.a.o.d.*` class-for-class; instead define a clean lowering table (`TokenType -> Symja expression`), angle rewrite hook, and a reverse mapping for the result token tree.
- **Keep** the app’s canonical expression string as an internal debug/eval format (useful for tests and details commands), and use `EvalEngine.evaluate`/`F.eval` with that string — this matches the app and avoids fighting Symja’s `IExpr` constructors.

### 1.5 Symja core facts to pin down at wiring time

- `EvalEngine.evaluate(String)` / `F.eval(String)` parse+evaluate; `EvalEngine.parse(String)` returns `IExpr` for inspection; `OutputFormFactory.get(relaxed).toString(expr)` prints plain text; use `F.*` constants to build `D`, `Integrate`, `Solve`, etc. programmatically where you do not want string round-trips.
- Symja 3.2.0 requires Java 11; **LGPL-3.0** — include license/notice; keep the library as an unmodified JAR (dynamic linking is compatible with LGPL; do not statically inline). Legal review recommended (§5.2).
- Heavy transitive deps (Hipparchus, Guava, Choco solver, Kryo, Janino, LogicNG, …) inflate the distribution; measure before choosing packaging (jlink/app-image or fat JAR). Consider pruning unused modules only if there is a supported way; do **not** fork Symja casually.
- Global/static Symja state (`Config.*`, `F`, `EvalEngine.get()`): app serializes evaluation and resets state; on desktop keep engine(s) per worker, initialize once, and avoid concurrent evaluation on the same engine.
- Random functions (`RandomInt`, `RandomInteger`) and `SeedRandom`: `[UNCERTAIN]` whether the app seeds; port should allow deterministic tests (seed via `SeedRandom[42]` in test mode).
- `$data`-based statistics: definitions reference `$data` global (2D list of `{x,y}` pairs) + throw `ErrorCasioStatDataEmpty`; port should inject `$data` (via `Set`/`F.Set` or `EvalEngine.evaluate("$data = …")`) before evaluating stat results; map throws to user errors.
- Timeouts/limits: mirror app limits; test with adversarial expressions (`Factorial[1000000]`, deep recursion, huge `Expand`, `Integrate` timeout) and ensure cancellation frees the worker.
- Output formatting parity risk: app’s decimal formatting/rounding (`f.c.g.e.d.k.*`, `OutputFormFactory` settings, `p.a` number formats, `highPrecision` apfloat) is rich; budget tests for 1/3, 0.1+0.2, large powers, DMS, repeating decimals, base-n, complex polar.

### 1.6 JLaTeXMath integration spec

**Use:** read-only rendering of **LaTeX strings** for results, expression-details sections, help/document content with math, and image export — **not** for the editable input (the input is the custom 2D canvas; §2).

**Verified app usage:** `view/class_uVdp_OAzMzQn_UAwXmxMhNmGPGdKWM extends View` wraps `ru.noties.jlatexmath.b` (a `Drawable`): `setLatex(String)`, `getDrawable()`, `setTextSize`, colour, align; used by `e.d.l.c` (MathJaxFragment/steps), `e.d.n.a` (document), `e.r.f.f` (formula), `f.c.i.j.h` (share/export bitmap). App LaTeX generation: `f.c.g.e.d.j.a` (Symja→LaTeX) and `f.c.g.e.d.c.q/p`; JLaTeXMath fonts in `assets/org/scilab/forge/jlatexmath/fonts/**` (extracted to `assets_clean/latex_fonts/`, 117 files — reference only; desktop JAR already bundles them).

**Port recipe (desktop `org.scilab.forge:jlatexmath:1.0.7`):**
1. Add `org.scilab.forge:jlatexmath:1.0.7` (Maven Central; brings `jlatexmath-font-greek` & `jlatexmath-font-cyrillic`).
2. Create a `LatexRenderer` (background dispatcher, LRU cache keyed by `(latex, fontSizePx, color, style, density)`):
   - `TeXFormula formula = new TeXFormula(latex);`
   - `TeXIcon icon = formula.createTeXIcon(TeXConstants.STYLE_DISPLAY, sizePx);`
   - `icon.setForeground(color);` render into `BufferedImage(w, h, TYPE_INT_ARGB)` with `Graphics2D` (antialiasing on; `icon.paintIcon(null, g, pad, pad)`), convert to Compose `ImageBitmap` (e.g. via `org.jetbrains.skia.Image.makeFromEncoded` / `toComposeImageBitmap()` — `[VERIFY]` available helper in the pinned Compose/Skiko version).
   - Handle `ParseException` → fall back to plain text (`IExpr.toString`/OutputFormFactory text) and log.
3. **Headless/AWT:** JLaTeXMath rendering is AWT/Graphics2D. Set `java.awt.headless=true` in the packaged app or run all rendering off the UI thread (`Dispatchers.Default`), never touch AWT windows on Compose threads. Render at `density * fontPx` and display at logical size for HiDPI; test Windows scaling 100/125/150/200%.
4. **Inputs to renderer:** LaTeX from the custom printer (port `f.c.g.e.d.j.a` for parity with app outputs: fractions, roots, integrals, sums, products, limits, matrices, `\textnormal{…}`, custom function names) or Symja `TeXFormFactory` for simpler expressions; the printer must escape/map the app’s display strings (e.g., `DIntegrate` → `\int`, `Limit` → `\lim`, `MixedFraction` → mixed). Decide one owner (§5.3, D6).
5. **Fonts:** rely on JAR-bundled fonts for desktop; do not ship the APK’s `assets/org/scilab/...` fonts (licensing/duplication). If a missing glyph appears, audit the LaTeX output rather than adding fonts.
6. **License:** GPLv2 + Classpath Exception. Include the JLaTeXMath source/notice per GPL; CPE allows linking from the app. **Legal review required**; if GPLv2+CPE is unacceptable, alternatives: (a) render math natively in Compose Canvas (extra work; needed anyway for input), (b) KaTeX/MathJax in an embedded browser (contradicts “no WebView” preference; security/complexity), (c) jlatexmath only in an optional plugin (still GPL). `[DECISION]`.
7. **Caching/UX:** render asynchronously; show plain text immediately then LaTeX swap; cap cache (e.g., 256 entries / 32 MB); avoid rendering huge expressions synchronously (bounded by `MAX_OUTPUT_*` / app’s `ResultIsTooLong` behavior).

### 1.7 Proposed module layout for the port (no code yet)

```
app/
  ui/            Compose screens: calculator, details, history, graph, settings, help, programming, unit-converter, dialogs
  input/         Token AST, token types, templates, parser (text/LaTeX), cursor/selection, keyboard model, 2D layout+drawing
  math/          SymjaEngine (init/defs/config/limits), lowering (tokens→Symja), formula builders, result formatting, LaTeX printer, numeric helpers
  graph/         plot model, evaluator adapter, viewport/transform, sampling, implicit raster, analysis (roots/extrema/intersections), workspace IO
  data/          SQLite schema/migrations, repositories (history, user functions, graph, settings, variables), legacy importers
  script/        programming language/runtime (Phase 3), limits, console
  assets/        bundled clean data/help/themes/sounds/fonts (see §3)
  platform/      Windows integration: app data dir, single instance, file dialogs, clipboard, export/share, font/image import, DPI
tests/           characterization corpus, engine tests, formatting tests, storage tests, graph tests, UI smoke tests
```
Threading: UI (Compose Main) / evaluation worker (single-thread executor, cancellable) / LaTeX-render pool / IO dispatcher. No network in the core product.

---

## 2. 2D Input AST & Keyboard Mapping Plan

### 2.1 Verified app model (summary; full evidence in `analysis/spec_notes/input_graph.md` §A)

- **State:** mutable ordered token list `f.c.g.d.a.b extends ArrayList<f.c.g.e.f.k.g>`; tokens carry **type** (`f.c.g.e.f.c` enum: `OPERATOR_*`, `B_*` bracket pairs, `FUN_*`, `CONST_*`, `VAR_*`, `DIGIT_*`, format tokens, …), precedence/associativity, display attrs, and **nested child token lists**; matrices carry `f.c.g.d.a.a` (`b[][]` of token lists). Custom JSON serialization (`f.c.g.e.c.c` / `c.a`).
- **2D rendering:** custom `View` (`view/display/class_FjVqSUG… extends View implements e.x.j.e`, `onDraw` with `Path`/`Paint`/`TextPaint`), layout model `e.h.c.d.k.*`, cursor `e.x.j.a`/`e.x.j.c`, hit-test/touch/zoom `view/display/class_AcRLqn…`, display fragment `e.d.m.a`. **No LaTeX string/WebView in the editor.**
- **Controller:** `e.d.q.h` (`BasicListener`) holds live token list + cursor; inserts tokens (`add(index, token)` / `Y(...)` / `r(...)`), builds templates, runs evaluation via `f.c.g.e.d.c` + `e.h.b.q.*`, pushes result tokens back; presenter `e.d.d`; activity `ScienceCalculatorActivity` dispatches physical keys (`dispatchKeyEvent` → presenter `d0/B0`).
- **Templates:** bracket factory tokens (`f.c.g.e.f.e.a.*`): fraction `B_FRACTION_OPEN/CLOSE`, sqrt `B_SQRT_OPEN/CLOSE`, power `B_SUPERSCRIPT_*`, abs, parentheses, list `{}`, int `[]`, term blocks `B_TERM_*`; functions `f.c.g.e.f.f.a.*` (`FUN_SQRT`, `FUN_I_SURD`, `FUN_DEFINED_INTEGRATE`, `FUN_UNDEFINED_INTEGRATE`, `FUN_SUM`, `FUN_PRODUCT`, `FUN_LIMIT`, `FUN_DERIVATIVE`, `FUN_NUMERIC_DERIVATIVE`, `FUN_MATRIX`, `FUN_VECTOR`, `FUN_SOLVE`, `FUN_MIXED_FRACTION`, …); placeholders `EMPTY_BLOCK` (`□`); builders in `e.d.q.h` (`j4(...)`, `h1/k1/l1`, `B1/K0`, `K3`, mixed-fraction builder, `L()`, `b3()`…). All structures + key labels mapped in `input_graph.md` §A.3.
- **Keyboard:** on-screen model `e.x.e.*` (ButtonDescriptor; modes `NORMAL/SHIFT/ALPHA/STORE`; categories; 1–3 labels per key), labels provider `e.d.q.t.k.c` (R.id → `keyboard_*` strings/drawables), action binder `e.d.q.t.k.b` (R.id → controller method), layouts/pages `e.d.q.t.l.*`/`i.*`; physical: shortcut map `e.d.q.t.k.a` (keyCode+Shift/Alt/Ctrl → R.id list) + direct token map `e.d.q.c` (keyCode → token factories); `ScienceCalculatorActivity.dispatchKeyEvent` → presenter.
- **Text input / paste:** `f.c.g.e.d.c.k(str)` parser (numbers/operators/functions/letters), used for paste/history/table/demo; display view re-parses strings (`i1(f.c.g.e.d.c.k(str))`).
- **Read-only LaTeX:** `class_uVdp…` (JLaTeXMath) used by steps/document/formula/export only; `f.c.g.e.d.j.a` printer.
- **Matrix editor:** separate grid `view/matrix/class_u_v_MscdLZ…` (TableLayout) for matrix mode.

### 2.2 Proposed AST & editor model for the port

**Design goal:** replicate the 2D feel (fractions/radicals/integrals stacked, matrices as grids, visible cursor) without porting Android classes.

**AST (Kotlin, to be defined in `input/`):**
- `sealed interface MathNode` (or `Token` + children) with node kinds:
  - `Number(raw: String, radix: Int = 10, bitSize: Int? = null)`; `Symbol(name, kind: Var|Const|Ans|PreAns|UserVar)`; `Operator(op: OpType, args: List<MathNode>, implicit: Boolean = false)`; `FunctionCall(name: FnType, args: List<MathNode>, display: FnDisplay)` (display style tells layout: prefix `sin(…)`, superscript `x²`, `∫_{a}^{b} f dx`, `∑_{…}^{…}`, `d/dx(…)`, `Limit(…)`, `[ ]⁻¹`, etc.); `Bracket(kind: Paren|Abs|List|Int|Fraction|Sqrt|Superscript|Term, children: List<MathNode>)`; `Matrix(rows: List<List<MathNode>>, kind: Matrix|Vector)`; `Placeholder`; `FormatToken(kind)` (≈, fraction/decimal, DMS, mixed-fraction convert, etc.); `Postfix/Infix` for `%`, `!`, `°`, `'`, `∠`, `→`.
- **Alternative (closer to app):** flat `List<Token>` with nested `children: MutableList<Token>` on bracket/function nodes and a cursor `(flatIndex, nesting)`/path. **Recommendation:** use a **recursive tree** with explicit bracket nodes for layout & serialization, plus a cursor path (`List<Int>` + offset) for editing; flattening to the app-style token list is a pure function for lowering/serialization. `[DECISION]`; tree is easier to keep invariants (paired brackets) and to render; either is viable.
- Each node carries: unique stable id (for undo/cursor/animation), optional source span (for text-edit/paste diagnostics), `attrs` (enabled, color, style), error marker for validation (unclosed bracket, empty block).
- **Invariants:** bracket pairs always inserted/deleted together; placeholder blocks always exist inside templates; function nodes have exact arity or variadic rules; cursor may sit in any child list at an offset; delete at boundary removes an empty placeholder or merges across a template following app semantics (`[VERIFY]` app’s DEL behavior in templates; implement sensible rules: delete node, delete empty template as a whole, unwrap on inner deletion).
- **Templates:** insertion functions create a new subtree at cursor with placeholders + set cursor to the first placeholder; e.g. fraction → `Fraction(num=Placeholder, den=Placeholder)`; sqrt → `Sqrt(child=Placeholder)`; nth root → `Sqrt(index=Placeholder, child=Placeholder)`; power → attach `Superscript` child to previous token/symbol or create `x^□`; integral → `Integral(lower=Placeholder, upper=Placeholder, body=Placeholder, var=Placeholder)` (definite) or `Integral(body, var)` (indefinite); sum/product similarly; limit → `Limit(expr, var, target)`; derivative → `Derivative(expr, var, order?)` / numeric derivative; matrix → `Matrix(2×2 placeholder grid)` with grid editor + inline insertion; abs/paren/list → bracket nodes; mixed fraction → mixed node `{int; num; den}`; subscript (log base, vector/matrix indices) as `Subscript`; DMS tokens as suffix nodes; `¬` etc.
- **Cursor & selection:** cursor path + blink; click hit-test maps point → node/child/offset via layout boxes; drag selection optional (Phase 2); arrow keys move between placeholders/nodes; Tab/Enter moves to next placeholder; Backspace at start of node deletes node/merges; long-press/context menu → cut/copy/paste; `□` placeholders auto-skip; auto-close brackets setting; auto-add multiply before fraction setting; implicit multiplication handled at lowering (see §1.3) — decide AST marks (`implicit=true`) or parser rule.
- **Undo/redo:** snapshot-based (immutable tree) or command stack; cap ~100 steps; group typing; undo history per calculator mode; survives mode switch? `[DECISION]`.
- **Serialization:** canonical JSON (versioned) for history/undo/session restore; e.g. `{"v":2,"tokens":[…],"cursor":[…]}`; provide importers for app v1 token JSON (`f.c.g.e.c.c`) for migration/characterization tests.
- **Text parser (paste/type):** grammar covering numbers, identifiers (Unicode letters + subscripts), functions `name(args)`/implicit calls, operators with app precedence/associativity, `!`, `%`, `°`, `'`, `∠`, `→`, `{}` lists/matrices, `;` term separators, implicit multiplication rules; whitespace-insensitive; base-n literals; error recovery with caret diagnostics. Port from app’s operator table (`f.c.g.e.f.c`, `f.c.g.e.f.i.d`, `f.c.g.e.f.a`, `f.c.g.e.f.f.a`) — use a Pratt parser in Kotlin.
- **Lowering:** `MathNode -> CanonicalExpr` (Symja string) using function-name map (`Sqrt`→`Sqrt`, `DIntegrate`→`DIntegrate` or direct `Integrate[expr,{x,a,b}]`, `DSum`→`Sum[…]`, `DProduct`→`Product[…]`, `Derivative`→`D[expr,x]`, `Limit`→`Limit[…]`, `Solve`→`Solve[…]`, matrix → `{{…},{…}}`, vector → `{…}`, `MixedFraction`→custom function, `Percent`→`Percent[expr]`, polar `∠`→`Complex`/`Polar` convention, `°` → degree unit, base-n → integer with base conversion, …). Every mapping needs a unit test; keep a table in code with the app source token/enum name.
- **Reverse:** `IExpr -> MathNode` for displaying results/editing (via string → parser first; fallback tokens).

### 2.3 2D structures to support (priority from app evidence)

| Structure | App tokens/classes | Phase | Notes for port |
|---|---|---|---|
| Fraction, division | `B_FRACTION_*` + `OPERATOR_FRACTION` `/` | P1/P2 | template + `/` operator; mixed fractions P2 |
| Powers / exponents (x², 10^, e^), square/cube shortcuts | `B_SUPERSCRIPT_*`, `OPERATOR_POWER`, `OPERATOR_EXP` | P1 | `^` + superscript layout; x²/x³ keys |
| Square root / nth root (surd) | `FUN_SQRT`, `FUN_I_SURD`, `B_SQRT_*`, `B_SUPERSCRIPT_*` | P1/P2 | √ key; nth-root with index |
| Parentheses / abs / list braces / brackets | `B_PARENTHESES_*`, `B_ABS_*`, `B_LIST_*`, `B_INT_*`, `B_TERM_*` | P1 | auto-pairing; scalable delimiters |
| Integrals (definite/indefinite), `d/dx`, sums, products, limits | `FUN_DEFINED_INTEGRATE`/`FUN_UNDEFINED_INTEGRATE`/`FUN_DERIVATIVE`/`FUN_NUMERIC_DERIVATIVE`/`FUN_SUM`/`FUN_PRODUCT`/`FUN_LIMIT` | P2 | stacked layout + bounds; `d/dx(…)`, `∫dx`, `∑`, `∏`, `Limit` keys |
| Matrices / vectors | `FUN_MATRIX`, `FUN_VECTOR`, `f.c.g.e.f.g.a`, `f.c.g.d.a.a`, grid editor | P2 | inline matrix entry + grid editor; `[ ]⁻¹`, `[ ]ᵀ`, det, rank, etc. |
| Complex (a+bi, ∠ polar), base-n digits, DMS | `CONST_I`, `OPERATOR_POLAR`, `DIGIT_A..F`, `DEGREE/MINUTE/SECOND` | P2 | modes COMPLEX/BASE_N; output formats |
| Subscripts (log base, matrix/vector indices) | `SUBSCRIPT` token; `[UNCERTAIN]` exact factory | P2 | log base key; variable subscripts |
| Equations/inequalities/solve, user functions, conversions, `%`, `!`, `nPr/nCr`, `mod`, `GCD/LCM`, calculus ops | `OPERATOR_EQUAL/…`, `FUN_SOLVE`, `f.c.g.e.f.f.a.*`, `f.c.g.e.f.i.*` | P1/P2 | operator/function palette; solve key |
| Table / STAT modes, unit converter, programming editor | `e.d.v.a` modes; graph/programming notes | P2/P3 | see §4 |

Full key→structure mapping is in `spec_notes/input_graph.md` §A.3 (table of 20+ structures with exact token factories and `keyboard_*` labels).

### 2.4 On-screen keyboard model (port plan)

**App model to replicate conceptually:** every key has up to **3 legends** (main / SHIFT(2nd) / ALPHA), a category (shift, alpha, secondary, main, operator, direction, clear), and an action bound to a controller command; toggle keys switch `SHIFT`/`ALPHA` layers (`e.x.e.b`), long-press cycles commands; layout pages exist per mode (main Compute, complex, stat, matrix, base-n, conversion, programming, etc. — pages in `e.d.q.t.l.*`/`i.*`; labels in `e.d.q.t.k.c`; actions in `e.d.q.t.k.b`; controller commands in `e.d.q.f`/`e.d.q.h`).

**Port layout (Phase 1–2):**
- Compose keypad grid (e.g., 5–6 columns × 8–10 rows) with 3-line legends; `SHIFT`/`2nd` latch-once, `ALPHA` latch, `MODE`/`OPTN` popovers, `AC`/`DEL`/arrows/`=`/`ENTER`; key labels localized.
- Layer/legend assignment: port from the app’s keyboard strings (`keyboard_*` in `analysis/logic/res_default_strings.tsv`; §A.4 lists examples). Keep labels compatible with the app where they exist (Fraction, Mixed, Quotient, x², x³, √, ³√□, □√□, ∫dx, ∑, ∏, Limit, d/dx, Abs, Log, Ln, Sin/Cos/Tan, π/e/i/∞, DMS `°'"`, S⇌D, `[ ]⁻¹`, `[ ]ᵀ`, etc.) but **do not copy** any app artwork/drawables; create own vector icons or text labels (licensing: assets of the app are copyrighted).
- **Physical mapping layer:** abstract `KeyBinding` = `(key, ctrl, shift, alt) -> Action` where `Action = InsertToken(template) | Command(controllerCmd) | LayerToggle`. Implement a keymap table + editable settings overrides; avoid scattering key codes in UI code.
- **A11y/IME:** Compose text input for simple expression mode optional; 2D canvas handles keys via `onPreviewKeyEvent`/`onKeyEvent` (focusable canvas). Clipboard image/text paste; drag-drop `.txt/.md/.tex` (optional).

### 2.5 Physical Windows keyboard mapping plan (proposed; derive from app where sensible)

App reference: Android `keyCode` maps in `e.d.q.t.k.a` (shortcuts → R.id) and `e.d.q.c` (direct tokens): e.g., 7–16 → digits 0–9; 29–54 → a–z (with special cases 37→`i`, 42→`n`, 44→`π`, 48→`t`, 52/53/54→x/y/z); 66→Enter/`=`, 67→DEL, 112→DEL, 67+Ctrl→AC, 66+Ctrl→ANS; 69→`-`, 70→`=`(or Shift→`+`?); 76→`÷`, 76+Shift→fraction, 15+Shift→`×`, 55→`,`/`)`, 56→`.`/decimal; numpad 7–16 → digits, 144→0, 158→`.`, 161→`=`; arrows 19–22; special combos (Ctrl/Alt/Shift) → on-screen keys (e.g., Ctrl+67→AC, Ctrl+66→ANS, Alt+34→mixed fraction, Shift+8→reciprocal, Ctrl+44→exp). Exact Android intent for several combos is `[UNCERTAIN]` (`input_graph.md` A.4).

**Proposed Windows mapping (Phase 1 baseline; all editable in Settings → Keyboard):**

| Input | Action |
|---|---|
| `0–9`, `.` / numpad, `+ - * / ^` | digits, decimal, operators (insert at cursor; `*`→×, `/`→÷) |
| `(` `)` `[` `]` `{` `}` | brackets (auto-pairing optional; Ctrl/Shift variants for abs `|…|` per keymap) |
| `Enter` / `=` / numpad `=` | Evaluate (`=` also literal equals in equation mode? use Enter for evaluate, `=` inserts `=`; configurable) |
| `Backspace`, `Delete` | delete char/node; Delete forward; `Esc` → AC; `Ctrl+Backspace` → clear entry |
| `←` `→` `↑` `↓` | cursor move / history navigate (when not editing) |
| `Tab` / `Shift+Tab` | next/previous placeholder |
| `Shift`+digit/operator shortcuts | App-equivalent layer (e.g., Shift+`/` fraction template, Shift+`^` nth-root, Shift+`|` abs, Shift+`6`/`8` etc. — finalize table in Phase 1 user test) |
| `Ctrl+C/V/X/A/Z/Y` | copy/paste/cut/select-all/undo/redo (token tree or plain text on clipboard) |
| `Ctrl+Enter` | evaluate & keep focus; `Ctrl+Shift+Enter` insert result |
| `F1` help, `F2` history, `F3` graph, `F5` mode switch, `F9` details/step view, `Ctrl+,` settings | app commands |
| `Alt+M` etc. mode menu; `Shift+Mode`? | `[DECISION]` |
| Letter keys `a–z` | Literal variable names in ALPHA mode; in normal mode letters map to variables as in app (`a..z` typed directly, special `i`, `n`, `t`, `x`, `y`, `z`, `π` on `p`; `e` constant via `Shift+e` — app: keycode 33 (E) → variable e; Shift+E → constant e; keycode 44 (P) → π). Mirror this in ALPHA/Shift layers; document in keymap table. |
| Numpad | full numeric entry (`/` `*` `-` `+` `.` digits, Enter); `NumLock` on. |

Also provide a **command palette** (`Ctrl+Shift+P` or `F1`) listing all functions/templates (the app has `catalog`/`OPTN`; port lists by category: math, trig, statistics, matrices/vectors, calculus, number theory, combinatorics, logic, units, programming), searchable — this scales better than solely keyboard pages. `[DECISION]` how much of the app’s mode-specific keypads to replicate vs a unified keypad + mode tabs.

### 2.6 2D layout & rendering plan (custom Canvas, Compose)

- **Layout engine** (port concept from `e.h.c.d.k.*`, which is `[UNCERTAIN]` internals/unreversed): immutable `LayoutBox` tree with metrics (`width`, `height`, `baseline`, `ascent/descent`) from typeface metrics; node layout rules:
  - horizontal run: sum widths, common baseline; spacing around binary operators/relations; `=`, `+`, `−`, `×`, `÷`, `,`, `;`;
  - fraction/mixed: numerator/denominator centered, fraction bar with padding; mixed-number integer + fraction composition;
  - sqrt/nth root: radical glyph path + overline + index superscript;
  - superscript/subscript: smaller font (e.g., 0.7×), shifted up/down; limits above/below `∑`/`∏`/`lim`, `∫` bounds at right with sub/sup;
  - delimiters: scalable parentheses/brackets/abs via path or stacked glyphs (parentheses scale with content height);
  - functions: `sin` upright name + argument parentheses (or 2D template); `d/dx` stacked; matrices: row/column grid with bracket paths; DMS as suffixes; placeholders as dashed square;
  - cursor: vertical bar at current insertion point with blink; selection highlight (Phase 2).
- **Drawing:** Compose `Canvas` with `TextMeasurer`/`drawText` for glyph runs or Skia `Paragraph`/text shapes for full control; paths for fraction bars/radicals/brackets/cursor; theme colours from a `MathTheme` (reuse app’s themes? app uses separate editor themes for programming; calculator uses theme/font settings — §3.5). Hit-testing: reverse-map point → node/offset using stored boxes; scrolling/zooming (pinch/wheel) for long expressions; auto-scroll to cursor.
- **Validation:** unclosed templates/placeholders → block evaluation with inline error or accept per app semantics (app shows messages like empty placeholder? `[UNCERTAIN]`; check `e.d.q.h` error paths; implement sane rules: empty placeholders treated as missing/error with message, `EMPTY_BLOCK` skipped).
- **Alternative for Phase-1 speed:** render a **linear text expression** with a math font + live LaTeX preview (JLaTeXMath) and no 2D layout; then add 2D canvas. This is a scope/effort tradeoff — `[DECISION]` D3. The spec’s parity matrix assumes the custom 2D canvas is delivered in Phase 2 for full templates, while Phase 1 supports basic 2D (fractions/powers/sqrt) or text entry with LaTeX preview.

---

## 3. Clean Asset & Data Inventory (usable vs. decoys) + SQLite schema

### 3.1 Encoding & totals `[VERIFIED]`

- Asset **names**: `Base64("fx570" + logicalName + "fx570")`; **contents**: `Base64Decode(XOR(rawBytes, "fx570"))`; some assets are plain (fonts, HTML, jLaTeXMath fonts, random `.md` decoys). Loader in app: `e.v.l.a.e/f`; key `"fx570"` (`e/v/l/a.java:14,42,59`). Verified decryptions: help XML/MD, `about.html`, JSON data, themes, sounds, fonts, themes etc.
- APK assets: **2,797 files** = 2,635 name-encoded + 162 plain. Classification by content: **664 real** (4,321,275 bytes) vs **2,133 decoys** (~1.13 MB).
- **Clean extraction (already done):** `analysis/logic/assets_clean/` — 664 real files in usable layout; `MANIFEST.tsv` (group, clean_path, status, bytes, source zip path, sha256-16) and `DECOYS.tsv` (all decoys); re-runnable extractor in `analysis/logic/assets_clean/_scripts/`; narrative in `analysis/spec_notes/data_assets.md` §B. Full per-file lists are in the TSVs — the tables below are the summary.

### 3.2 Clean inventory (664 files, 4.32 MB)

| Group | Clean path (`analysis/logic/assets_clean/…`) | Files | Bytes | Port usage |
|---|---|---|---|---|
| Root data/HTML | `root/` (`metric_conversion.json`, `scientific_constants.json`, `about.html`, `xmode.dtd`) | 4 | 19,794 | **Use**: copy/parse JSON; rewrite About; DTD optional |
| fx-991 help XML | `help/fx991/*.xml` (39 docs: Basic Calculations, Base-n, Calculus, Complex Numbers, Equation Calculations, Matrix, Vector, Graph, Metric Conversion, Scientific Constants, Using SOLVE, SymbolicIntegral/Derivative, Statistics, Distribution, Table, Trig, Power/Log, DMS… ) | 39 | 95,716 | **Use (content licence review)**: parse into help viewer; bind per mode (`help/<Mode>.xml`) |
| fx-991 help index | `help/help_index.json` | 1 | 4,675 | Parse TOC (`{"version":"2.0.1","data":[{fileName,title,desc?}]}`) |
| Symja docs | `help/functions_md/<NN>-*.md` + `index.md` + `help/functions_md_index.json` | 16 | 160,185 | **Use (Symja licence review)**: markdown doc viewer + function reference (`99-function-reference.md`, 30.8 KB); tree index 93.7 KB |
| TI help | `help/tihelp/{statistics 47, math 27, list 8, finance 6, matrix 2}/*.md` | 90 | 50,105 | **Use (content licence review)**: markdown docs |
| Casio help snippets | `help/casiohelp/casio_{arg,complex_abs,conju}.xml` | 3 | 1,683 | Parse XML hints (note: task brief said 4; APK has 3 XML + 1 decoy) |
| User function help | `help/UserFunctionDefinition.md` | 1 | 538 | Copy |
| Help image | `help/images/casio_pqr_normal_distribution.png` | 1 | 9,056 | Copy (if help XML used) |
| Editor themes | `themes/vscode/*.json.properties` | 326 | 365,411 | **Adapt**: key=value legacy editor theme format (110 base, 108 `-light`, 108 `-contrast`; 218 dark/108 light) → port `EditorTheme` model; **licence audit** per theme |
| Sounds | `sounds/multimedia_button_click_001..030.mp3` | 30 | 96,608 | **Use with licence check**: 29 MP3 + `_030.mp3` actually RIFF/WAVE (sniff content) |
| Premium images | `premium_images/*.jpg|png` (23) | 23 | 581,348 | Optional (feature/upsell or showcase); replace with own art if no premium UI |
| Base fonts | `fonts/{Courier Prime Code,RobotoMono-Regular,RobotoSlab-Regular}.ttf` + `fonts.properties` | 4 | 358,701 | **Use** 3 TTF; `fonts.properties` = 55 premium font names only (TTFs not in APK; fetched remotely) |
| LaTeX fonts/config | `latex_fonts/jlatexmath/**` (TTF/XML/maps) | 117 | 2,137,959 | **Reference only**; desktop JLaTeXMath JAR bundles its own fonts (don’t ship APK fonts) |
| HTML preview bundle | `html/{preview.html, js/{jquery-2.1.4.min.js, marked.js, highlight.pack.js, preview.js}, css/{bootstrap.css, github.css, github-gist.css}}` | 8 | 433,243 | **Use or replace**: old versions (jQuery 2.1.4, Bootstrap 3.3.6, marked ~0.3.x, highlight.js 2015); for desktop prefer modern marked + highlight/KaTeX; keep contract `preview(md) → #preview` only if reusing |
| Syntax definition | `syntax/mathematica.xml` | 1 | 6,253 | Parse for editor highlighting (Mathematica/Symja) |
| **Total real** | | **664** | **4,321,275** | |

### 3.3 Data formats (exact)

**`metric_conversion.json`** (6,929 B; `{"data":[…]}`; 40 entries, `order` `"01".."40"`):
```json
{"order":"01","symbol":"in►cm","desc":"inch (in) ► centimeter (cm)","factor":"2.54","category":"English Metric conversion"}
```
- `symbol` always contains `►` (U+25BA); `factor` is a **string expression**, not always numeric (24/40 are fractions/ratios: `"1/2.54"`, `"5/18"`, `"196133/2"`, `"1/3.085678E13"`); fields optional/inconsistent (23/40 have all 5 keys; 8 no `category`; 6 no `desc`; 2 extra `code`); categories: English Metric 20, Speed and length 2, Pressure 4, Power and energy 4, Temperature 2, none 8.
- **Port:** normalize to `metric_conversions(order_idx, from_symbol, to_symbol, symbol, desc, factor_expr, factor_value REAL, category)`; evaluate `factor` with a small rational parser (or precompute + keep expression); derive from/to by `symbol.split('►')`; preserve `order`; `[UNCERTAIN]` whether `code` is used.

**`scientific_constants.json`** (5,757 B; 40 entries; uniform `symbol,name,value,unit`):
```json
{"symbol":"mp","name":"Proton mass","value":1.67262189821e-27,"unit":"kg"}
```
- 38 float + 2 int values; symbols use Unicode subscripts/Greek (`a₀`, `µ`, `c₀`, …); **20/40 units contain HTML** like `"Cmol<sup><small>-1</small></sup>"`, `"Wm<sup><small>-2</small></sup>K<sup><small>-4</small></sup>"` → store `unit_raw` + `unit_plain` (or render superscript); values `-9.28476462057e-24 .. 6.02214085774e+23`. `[UNCERTAIN]` app’s symbol-collision rules (`h`, `c`, `e`…); port: lookup by name/symbol map with explicit precedence.
- **Port DDL suggestion:** `scientific_constants(symbol TEXT PRIMARY KEY, name TEXT, value REAL, unit_raw TEXT, unit_plain TEXT, sort_order INTEGER)`; `metric_conversions(id INTEGER PRIMARY KEY, order_idx INTEGER, from_symbol TEXT, to_symbol TEXT, symbol TEXT, desc TEXT, factor_expr TEXT, factor_value REAL, category TEXT)`.

**Help indexes:** `help/help_index.json`: `{"version":"2.0.1","data":[{"fileName":"Basic Calculations.xml","title":"Basic Calculations","desc":"…"}]}`; `help/functions_md_index.json` (93.7 KB): nested `{"children":[{"name":"functions_md","children":[{"name":"01-getting-started.md"},…,{"name":"functions","children":[{"name":"…md","desc":"…"}]}]}]}` — note the tree lists function entries that in the APK are **decoys**; for the port, rebuild the function docs tree from `99-function-reference.md` + `98-function-by-category.md` (or Symja docstrings) rather than trusting the decoy filenames. `[DECISION]`.
**Themes:** legacy Jecelyin/Android editor theme `*.json.properties` (not JSON/tmTheme): `theme.name`, `theme.type=dark|light`, `view.bgColor/fgColor/caretColor/selectionColor`, `view.gutter.*`, `view.style.<token>=color:#rrggbb` (36 lines ≈ 1.1 KB); 110 base names (github, darcula-like? no — names: Morass, absent, allure, arstotzka, …; full list in `data_assets.md` §B.3) → map to port’s syntax token classes; licence audit.
**Fonts:** 3 TTF directly usable (Roboto Slab/Mono Apache 2.0; Courier Prime OFL — verify notices in `analysis/logic/assets_clean` / upstream); 55 premium names in `fonts.properties` (not shipped).
**Sounds:** 30 files, 29 MP3 (`FF FB`), `multimedia_button_click_030.mp3` is **RIFF/WAVE** content (2,952 B) with wrong extension → sniff/rename or decode.
**HTML:** preview.html + jQuery 2.1.4 (MIT), marked (MIT), highlight.pack.js (BSD-3), Bootstrap 3.3.6 (MIT), github/gist CSS; `preview.js` glue: `marked.setOptions({langPrefix:''}); preview(md) → marked() → $('#preview').html() → hljs.highlightBlock`. `about.html` (3,012 B) = app About page, copyright header “Copyright (c) 2017 by Tran Le Duy”, Apache-2.0 header; **do not reuse app branding/about copy**; write own.

### 3.4 Decoys — explicitly discard (2,133 files, ~1.13 MB)

| Group | Source | Count |
|---|---|---|
| Bogus function docs (markdown tree) | `assets/help/functions_md/functions/*` | 1,112 |
| Bogus function docs | `assets/help/functions/*` | 659 |
| Random-word `.md` (help root/tihelp/casiohelp/functions_md; premium; themes; sounds; root; jlatexmath fonts) | various | 362 |
| **Total** | | **2,133** |

They decrypt to random English word lists (e.g., `"dhu'l-hijja nontractability sahiwal hogshead …"`), contain no math; the real per-function reference is `assets/help/functions_md/99-function-reference.md` + Symja’s runtime docstrings (`e.d.q.u.f.*` annotations in app). Discard with no functional loss; never ship them.

### 3.5 Licensing / “usable-technically ≠ usable-legally” — `[DECISION]`

| Asset group | Technical status | Licence/provenance concern | Recommendation |
|---|---|---|---|
| `metric_conversion.json`, `scientific_constants.json` | clean data | app-owned data; constants values are public facts | **Keep** (own format; verify no copied UI text) |
| Symja docs (`88–99`, etc.) | real markdown | Symja project licence (LGPL-3.0/source docs; `[VERIFY]` doc licence) | Keep **if** Symja chosen; include notices; else rewrite |
| fx-991 XML help (40 docs), TI help (90 docs), Casio help (3), help image | real docs derived from Casio/TI manuals, **including `PDFtoJPG.me-*.jpg` TI manual scan image names** (`help/tihelp` list) | **Manual text/images are copyrighted by Casio/TI**; not safe to redistribute verbatim in a clean product | **Do not ship verbatim** without permission; rewrite concise original help from verified app behavior or omit; keep extracted copies only as internal reference (`analysis/`) |
| Editor themes (326) | real `.properties` | VS Code theme ecosystem: each theme carries its own licence (many MIT/Apache; some unlicensed); requires per-theme audit/attribution | Audit or replace with a few own/OSS themes + attribution file; keep the property-format adapter |
| Sounds (30) | real audio; unknown origin | no licence metadata found in APK | Replace with own/generated click sounds or CC0; or confirm source licence |
| Premium images (23) | real JPEG/PNG | app-owner marketing art | Replace or omit (no upsell screen in clean port) |
| Fonts: Roboto Slab/Mono; Courier Prime | real TTF | Apache-2.0 / OFL (verify files/notices) | Keep with licence notices; verify |
| HTML libs (jQuery/marked/highlight/Bootstrap) | real | MIT/BSD; old versions | Prefer replace with current OSS (marked/highlight/KaTeX) + notices; or keep offline bundle validly licensed |
| JLaTeXMath fonts (117) | real | GPLv2+CPE + font-specific licences | Use desktop JAR fonts instead; don’t ship duplicates |
| `about.html`/`xmode.dtd`/`syntax/mathematica.xml` | real | app-owner/Tran Le Duy / Jecelyin provenance | Write own About; keep syntax def only if licence clear |
| App UI strings (`res_default_strings.tsv`) | 7,972 default strings | app copy; also contains decoy/obfuscated strings | Reuse only generic labels (numbers/functions/standard terms); author new UI copy (localizable) |

**Rule for the port:** only `analysis/` holds extracted app content; the shipped product should bundle a **clean asset set** (`windows_port/assets/` at build time) assembled after legal/owner decisions, not the whole `assets_clean/` tree blindly.

### 3.6 App persistence map + proposed SQLite schema (replacing Room — note: app never used Room for user data)

**Verified app storage (no SQLite/Room for user data; `data_assets.md` §A):**

| Data | App location/format | Notes |
|---|---|---|
| History | `filesDir/history/h_<epochMillis>.json`; `{"mode":"COMPUTE","time":<ms>,"input":{"tokens":[…],"version":"1.0"},"output":{…}}`; unit-converter entries add `categoryCode, sourceUnitCode, targetUnitCode, sourceValue` (subclass `e.g.j.f`) | one file/entry; newest first; dedupe vs last; **free 15 / premium 1000**; sort pref `key_pref_history_sort` (default newest first); clear = delete files; entries carry `e.d.v.f` mode |
| User functions | `filesDir/userFunction.json`; `{"functions":[{"id","name","parameters":[…],"expression","description"}]}` | free limit **3**; seeded default `Hypot(x,y)=Sqrt(x^2+y^2)`; validation via Symja; declarative form `Name(p1_,p2_):=expr`; reorder/edit/delete |
| Graph workspaces | `filesDir/graph/<Name>.xml`; DOM `<document>` with `bounds, cartesian, polar, parametric, implicit, point, points, histogram, boxplot, line, settings` elements & attributes (full table in `data_assets.md` A.3; note reader tolerates legacy `starT` typo) | built-ins `Graph1..3.xml`, `Regression.xml`, `Solve.xml`, `Ti84.xml`, `Demo.xml`; clear-all deletes only `Graph1-3/Regression/Solve`; save on pause |
| Settings | Default SharedPreferences (`<pkg>_preferences`), plus `keyboard` and `ThemeHelper` prefs; stored keys are **resource values** of `pref_key_*` (≈15 differ from resource names; mapping in `data_assets.md` A.4.2); defaults per XML (A.4.3) | port: typed settings model + JSON file or `settings` table; see §3.7 for key defaults |
| Variables / matrices / vectors / stat data | `filesDir/vars/var_<name>.class|.json`, `mat_*.ncalc`, `vec_*.ncalc`, `stat_*.class` via `e.i.e` (`JavaSerialDatabase`); token-tree text for most, Java-serialized for `stat_*`; 1 s delayed autosave (`e.i.j.b`) | runtime state; port: `variable_store` table or session JSON |
| License/installation | `filesDir/INSTALLATION` (UUID), `filesDir/license` (obfuscated UUID check), prefs `hashcode` (15-min ad unlock) | **excluded** from clean port (no billing/ads) |
| Clipboard/history helpers | `clipboard.json`; vars store; `doc_ver` pref (help index version) | port equivalents: system clipboard + DB |

**Proposed SQLite schema (new design; SQLite JDBC; `PRAGMA user_version` migrations; WAL):** (full DDL in `data_assets.md` §A.6; canonical copy below)

```sql
PRAGMA foreign_keys = ON;
PRAGMA journal_mode = WAL;
CREATE TABLE IF NOT EXISTS schema_migrations (version INTEGER PRIMARY KEY, applied_at INTEGER NOT NULL);

CREATE TABLE IF NOT EXISTS history (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  created_at INTEGER NOT NULL,                 -- epoch ms
  mode TEXT NOT NULL DEFAULT 'COMPUTE',        -- COMPUTE|COMPLEX|STAT|BASE_N|TABLE|MATRIX|VECTOR|UnitConverter|...
  kind TEXT NOT NULL DEFAULT 'expression' CHECK (kind IN ('expression','unit_conversion')),
  input_json TEXT NOT NULL,                    -- token tree {"tokens":[...],"version":"1.0"}
  output_json TEXT NOT NULL,
  input_text TEXT, output_text TEXT,           -- denormalized for search/copy
  category_code TEXT, source_unit_code TEXT, target_unit_code TEXT, source_value_json TEXT
);
CREATE INDEX IF NOT EXISTS idx_history_created_desc ON history(created_at DESC);

CREATE TABLE IF NOT EXISTS user_functions (
  id TEXT PRIMARY KEY, name TEXT NOT NULL, params_json TEXT NOT NULL,
  expression TEXT NOT NULL, description TEXT,
  sort_order INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL DEFAULT (unixepoch('now')*1000),
  updated_at INTEGER NOT NULL DEFAULT (unixepoch('now')*1000)
);
CREATE UNIQUE INDEX IF NOT EXISTS ux_user_functions_name ON user_functions(name COLLATE NOCASE);

CREATE TABLE IF NOT EXISTS graph_workspaces (
  id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL UNIQUE,
  is_builtin INTEGER NOT NULL DEFAULT 0, updated_at INTEGER NOT NULL,
  view_json TEXT, raw_xml TEXT
);
CREATE TABLE IF NOT EXISTS graph_items (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  workspace_id INTEGER NOT NULL REFERENCES graph_workspaces(id) ON DELETE CASCADE,
  position INTEGER NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('cartesian','polar','parametric','implicit','point','points','histogram','boxplot','line','settings')),
  name TEXT, active INTEGER NOT NULL DEFAULT 1, color INTEGER,
  payload_json TEXT NOT NULL,
  UNIQUE(workspace_id, position)
);
CREATE INDEX IF NOT EXISTS idx_graph_items_ws ON graph_items(workspace_id, position);

CREATE TABLE IF NOT EXISTS settings (
  key TEXT PRIMARY KEY, value_json TEXT NOT NULL, updated_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS app_state (
  key TEXT PRIMARY KEY, value TEXT NOT NULL, updated_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS variable_store (
  namespace TEXT NOT NULL, name TEXT NOT NULL, value_text TEXT NOT NULL, updated_at INTEGER NOT NULL,
  PRIMARY KEY (namespace, name)
);
```

- **Migration/import:** optional one-time importer for legacy files (`history/*.json`, `userFunction.json`, `graph/*.xml`, exported prefs) → rows (`INSERT OR IGNORE`, keep hashes for idempotence); store token JSON verbatim (`v1`) so evaluator serialization stays compatible; keep `raw_xml` for round-trip fidelity.
- **Limits/triggers:** enforce in service layer inside the transaction: trim history to configured limit (default e.g. 1000, or 15 if you keep the app’s free cap — `[DECISION]`; clean port likely unlimited or generous cap), user functions cap (app 3; clean port likely unlimited — `[DECISION]`), graph `position` renumbering, dedupe-vs-last behavior optional.
- **Settings model (typed defaults from app; `data_assets.md` §A.4.3):** calculation: angle `degree` (DEG/RAD/GRAD), output fraction/decimal (`pref_key_fraction` = `fraction` default per `e.t.a.w0()`; XML varies), implicit multiplication `true`, auto-detect DMS `true`, CAS `true`, auto-multiply-before-fraction `true`, percent type RPN (1), complex output `COMPLEX`, bit size 32, exactly-exp `true`, history sort newest-first; display: text size 16, blink cursor true, keep screen on true, theme/font, status/nav bars, multi-line display; keyboard: sound off, vibrate n/a on desktop, keyboard style, auto-close bracket false, scroll feature false; graph: Cartesian coordinate, grid/axes/labels true, independent zoom true, light theme true, param/polar ranges default (`-20..20`, `0..2π`), steps 0.1; programming: relaxed syntax true, recursion limit 512, loop limit 10000 (clamp 100..100000), editor prefs (font, wrap, line numbers, auto-indent/pair); unit converter: category/unit sorting. Full table with keys in `data_assets.md` §A.4.3.
- **Port data model notes:** keep `settings` as a typed Kotlin model persisted to JSON (simpler) or the SQLite table; the DDL above is the single-file database option. Avoid storing app-local obfuscated keys; use clean names (`angle_unit`, `output_fraction`, …) in the port — the app key list is for import/parity only.

---

## 4. Feature Parity Matrix

Phases are proposed; “P1” = MVP usable daily calculator, “P2” = scientific modes + details, “P3” = graphing + scripting (full parity). Every row lists the app evidence so acceptance can be checked against `analysis/spec_notes/*`.

### 4.1 Phase 1 — MVP (clean calculator core)

| # | Feature | App evidence | Port target | Size/Risk |
|---|---|---|---|---|
| 1.1 | Expression entry, linear + basic 2D (fractions, powers, √, parens, abs) | `e.d.q.h`, `view/display/*`, `f.c.g.e.f.*` | Token tree + custom 2D canvas (or text+preview fallback per D3); cursor, DEL/AC, arrows, Enter | L–XL |
| 1.2 | Evaluate with Symja (CAS symbolic + decimal) | `f.c.g.e.a.g`, `e.h.b.k.a`, `e.h.b.q.*` | `MathEngine` + `EvalEngine` + custom definitions; numeric/symbolic toggle; timeout/limits | L |
| 1.3 | Angle modes DEG/RAD/GRAD + trig/inverse/Arg/VectorAngle | `a/r/a`, `o/d/b`, `o/d/c`, definitions file | Definitions + lowering rewrite + result post-conversion; golden tests | M |
| 1.4 | Output formats: NORMAL, fraction↔decimal, complex (a+bi), polar, DMS, mixed fraction, percent, factor integer, div-mod + base-n display | `a/r/d`, `u/v`, `g.G`, `e.h.b.p`, `e.d.n.a` | Formatter pipeline + tests per format | M–L |
| 1.5 | Basic functions/constants/variables: arithmetic, powers/logs/roots, trig/hyperbolic, factorial, combinatorics, memory vars a–z/Ans/PreAns, π/e/i, user symbols | `f.c.g.e.f.f.a.*`, `f.c.g.e.f.l.*`, `e.i.e` | Lowering table + variable store + display formatting | L |
| 1.6 | History (record, list, recall, delete, clear, sort) | `e.i.m.*`, `e.d.o.*` | SQLite history + UI; mode+timestamps; dedupe option; configurable cap | S–M |
| 1.7 | Settings (calculation/display basics) | `e.t.a`, `res/xml`, `data_assets.md` A.4 | Typed settings screen; persistence; apply live | M |
| 1.8 | On-screen keypad (main layer + shift/alpha) + physical keyboard map | `e.x.e.*`, `e.d.q.t.*`, `e.d.q.c`, `k/a` | Compose keypad grid + keymap engine + keymap editor (basic) | M |
| 1.9 | LaTeX result rendering (JLaTeXMath) | `view/class_uVdp…`, `f.c.g.e.d.j.a`, `e.d.l.c` | Offscreen render → Compose Image; cache; fallback text | M |
| 1.10 | Clean app shell: Windows packaging, data dir, About, help viewer (basic TOC), localization scaffolding, error dialogs | manifest/resources; `e.d.n.a`; `e.d.q.u.f` | Compose desktop package (MSI/EXE), About/help, localization (English + Arabic/other later) | M |
| 1.11 | Clean asset bundle (data JSONs, fonts, help text per §3.5 decision, own UI strings/icons) | `analysis/logic/assets_clean/` | Build-time asset set; licence notices | S–M |

**Phase 1 acceptance:** paste/type expressions covering arithmetic, trig in DEG/RAD/GRAD, logs, roots, complex, fractions/decimals, base-n, percent, DMS; results formatted correctly and LaTeX-rendered; history persists across restart; keypad/PC entry covers all basic functions; evaluation of adversarial inputs times out or errors gracefully; no network calls.

### 4.2 Phase 2 — Scientific modes & expression details

| # | Feature | App evidence | Port target | Size/Risk |
|---|---|---|---|---|
| 2.1 | Full 2D templates: mixed numbers, nth roots, sub/superscripts, integrals (definite/indefinite), sums/products, limits, derivatives (symbolic/numeric), DMS, log-base | `input_graph.md` §A.3; `e.d.q.h` builders; `f.c.g.e.f.e.a` | Templates + layout + lowering + tests | L |
| 2.2 | Modes: COMPUTE, COMPLEX, STAT, BASE_N, TABLE, MATRIX, VECTOR (+ mode-specific keypads, defaults, help links) | `e.d.v.a/b`, `e.d.*`, `res/xml`; `f.c.g.e.f.j`/`m` | Mode state machine + stat editor/regressions + matrix grid editor + table | XL |
| 2.3 | Expression Details (presets + section tasks) | `details/ytivitcAsliateDnoisserpxE_…`, `e.j.*`, `e.j.g.a` + presets | Details screen + 10 presets + task list (below) | L–XL |
| 2.4 | Details tasks: Calculate result (FullSimplify), Alternative forms (FullSimplify, Simplify, ExpandAll, Factor, Apart, Together, [TrigToExp, TrigExpand if trig]), Derivative (per variable, `D`), Integral (indefinite `Integrate`), Limit (`Limit` → ∞; app uses `var -> Infinity`), Global min/max (`Minimize`/`Maximize`), Solve equation (roots / system), Factor forms (FactorSquareFree), Polynomial discriminant, Number theory (base conversion binary/oct/hex, divisors, integer digits, prime factorization, roman numerals), Decimal forms (first 100 digits, notation/engineering/scientific, continued fraction, percentage), Complex/polar (polar coordinates, position in complex plane), Matrix (dimensions, trace, determinant, rank, nullity, inverse, characteristic polynomial, row reduce, pseudo-inverse, transpose, eigenvalues, eigenvectors, diagonalization), Vector (length/norm, normalize, polar/spherical, visual), Statistics (one-variable stats, cumulative sums, box-and-whisker, graph), Graph launch | `e.j.g.b` (preset selector), `e.j.g.a` (base tasks), `e.j.g.k/l/m/n.*`; `e.j.e` (config: symbolic, complex, high-precision/ti84 flags) | Implement as ordered task list selected by result type, mirroring app predicates; each task = command → Symja → formatted section | XL |
| 2.5 | Expression details UI: sections, LaTeX rendering, angle/symbolic toggles, step button (`feature_enable_step`), rate prompt (drop), save/scroll, result-type-specific presets | `details/...java`, `e.d.l.c` (MathJaxFragment), `e.d.c.d` | Compose details screen with LaTeX sections + copy; no ads/rate | M |
| 2.6 | Unit converter: 40 metric conversions + categories/order/favorites/search; unit categories (app modes data in `e.g.*`; `metric_conversion.json`; currency via floatrates) | `e.g.*`, `e.g.f.r.f.b`, `e.d.v.b`, `res/xml` unit sort, `metric_conversion.json` | Converter UI + factor evaluator; **currency:** use bundled/offline or a configurable HTTPS source (not the app’s HTTP floatrates) — `[DECISION]` | M–L |
| 2.7 | Scientific constants list (40) + insert; formulas/documents; chemistry/periodic data (Symja chemistry; `ChemistryActivity`) | `scientific_constants.json`, `e.d.k.*`, `e.d.v.b`, `e.d.q...`, Symja | Constants picker; formulas/docs (formula editor is a larger app subsystem — decide scope), chemistry optional | M–L |
| 2.8 | User functions (create/edit/delete/reorder, validation, insert `f(x)`; free cap removed or configurable) | `f.c.g.j.a`, `e.d.z.*`, `uservariable/*`, definitions `Name(p_):=expr` | SQLite user functions + Symja registration + editor + tests | M |
| 2.9 | Table mode (function table, ranges, g(x) column, max entries), `Ans`/`PreAns`, variable store, clipboard, share/export result image/LaTeX/MathML (no ads) | `e.d.x.i.d`, `e.d.q.u.f`, `e.t.a`; `e.d.*` | Table UI + CSV/LaTeX copy + PNG export | M–L |
| 2.10 | Help center: real help docs (fx-991 39 + Symja docs 16 + TI 90 + Casio 3) with TOC/search; content licence decision | `analysis/logic/assets_clean/help/`, `help_index.json`, `e.d.n.a`, `e.d.l.c` | Markdown/XML viewer (LaTeX-aware) + index; **rewrite if licence not OK** | M |

**Phase 2 acceptance:** all modes listed operate; details preset selector matches the app’s decision table (documented; add unit tests for each preset mapping from expression → preset → sections); 2D templates round-trip through lowering and evaluation; unit converter reproduces all 40 metric factors (exact fraction evaluation) and categories; LaTeX outputs render without parse errors.

### 4.3 Phase 3 — Graphing & scripting (full parity)

| # | Feature | App evidence | Port target | Size/Risk |
|---|---|---|---|---|
| 3.1 | Graph engine: model items + viewport; Cartesian (multiple, trace range), polar, parametric, implicit (marching squares bitmap), point, points/line, histogram, boxplot, line; analysis overlays: roots, extrema, intersections, inflection, derivative (dashed), trace marker/tangent, parameter sliders | `input_graph.md` §B; `e.o.t.*`, `view class_TWAzq…`, `e.o.i`, `e.o.f/r`, `e.o.t.b0.*` | Compose Canvas plotter; sampling with NaN/∞ splitting; adaptive viewport/tick labels; intersection/root/extrema search (numeric solver) | XL |
| 3.2 | Graph interaction: pan (drag), zoom (wheel/pinch, anchored), axis-locked zoom toggle, reset/fit, trace readout, color/enable per item, add/edit/remove items, light/dark theme, grid/axes/labels/legend settings, export PNG/share | `e.o.i`, `class_TWAzq…`, `e.o.d`, `e.o.r.b`, prefs | Pointer/wheel/keyboard accessibility; export PNG; settings | L–XL |
| 3.3 | Graph workspaces: list/new/rename/delete/clear, built-in `Graph1..3.xml` etc., XML schema & legacy tolerance, help doc | `e.o.k`, `e.o.g/h`, `data_assets.md` A.3 | SQLite workspaces + import/export XML; built-ins (own templates) | M–L |
| 3.4 | Scripting / Programming: Mathematica-like/Symja language editor (syntax highlighting `syntax/mathematica.xml` + 326 themes), console, run/stop, execution limits (loop 10000 clamps 100–100000; recursion 512; timeout), user function integration, relaxed syntax setting, import/export text, markdown/web view tabs | `programming/*`, `e.h.b.*`, `class_...markdown`, `view/class_DtTw…` (HTML), `res/xml` programming prefs, `e.h.b.o.*` console, `f.b.*` | Code editor in Compose (own or OSS library), run via Symja with limits, console output LaTeX/text; **scope decision**: full Mathematica-language parity is effectively “embed Symja”; define a documented subset & limits | XL |
| 3.5 | Document/table/formula editors: formula documents, markdown document preview, table configuration, chemistry formulas | `document/*`, `formulas/*`, `photo/*` (absent), `e.d.*` | Choose which are in scope (`[DECISION]`); markdown preview via modern renderer; formulas as data records | L–XL |
| 3.6 | Advanced calculator machinery: TI-84/TI-36/MathSteps modes, polynomial/equation solvers (`h.b.*`), exact CAS behaviors, formula/LaTeX/MathML export, table-of-values, `e.d.q.u.f` function catalog/help | family modes (`e.d.v.b`), `h.b.*`, `f.c.g.e.a.*`, `e.d.q.u.f` | Out of scope unless product wants TI emulation; document as unsupported (`[DECISION]`); formula export should be included (copy LaTeX/MathML) | XL / optional |

**Phase 3 acceptance:** graph of `sin(x)`, `x^2`, `1/x` (asymptotes), polar rose, parametric circle, implicit circle render with correct axes/ticks/labels; pan/zoom/fit/trace work; workspace save/reload round-trips; PNG export; programming runs a non-trivial Symja program with loop/recursion limits and user functions; timeouts cancel cleanly.

### 4.4 Explicitly out of scope (do not port)

Ads (AdMob/AdX/FB), Play Billing/premium gating/`calc570_premium`, license/`INSTALLATION`, Firebase (Auth/Analytics/Crashlytics/RemoteConfig/Storage/Installations/ABT), Settings/RemoteConfig feature switches, expression logging (`/api/expression*`), Photo Math (not present in APK anyway), Android `WebView` (unless a product decision for docs/KaTeX), anti-tamper (`DecompileChecker`/hidden `a.a.a` fields/tamper degradation), emulator detection, rate-app prompts, share-intent Android code, Android notification/tile services, app-family package gates (`e.d.a.*` package-name whitelists), obfuscation/string-encryption layers, asset decoys, debug certificate/repackaging artifacts.

---

## 5. Blockers / Ambiguities (must be resolved or accepted)

### 5.1 Decompilation & behavior gaps (`[UNCERTAIN]`/`[NOT DECOMPILED]`)

| # | Gap | Impact | Evidence / detail |
|---|---|---|---|
| B1 | JADX finished with **35 errors / 7,909 top-level classes** (`JADX_EXIT:3`); some methods are partial (`Can't rename…`, duplicated code, `UnsupportedOperationException` stubs). | Some edge behaviors (error paths, unusual tokens, exact formatting) cannot be proven statically. | `JADX` log; `f/c/g/e/a/g.java` `C()` has duplicated-code warnings; `input_graph.md` gaps. |
| B2 | **2D layout engine internals** (`e.h.c.d.k.*`) not reverse-engineered (only observed interfaces & call sites). | Port must design its own layout metrics/rules; visual parity with the app cannot be verified without running it. | `input_graph.md` A.1/A.6. |
| B3 | Exact **subscript factory**, **limit key action**, some physical keycode intents (`e.d.q.t.k.a` raw Android keycodes), TeX parser (`f.b.*`) caller, matrix-editor internals. | Keyboard map & some templates are “design decisions”, not exact ports. | `input_graph.md` A.3/A.4 gaps. |
| B4 | **Exact Symja version** in APK (`3.x` family), `R5`≡`N` mapping, some `e0.*` symbol mappings, `OutputFormFactory` overload mapping, `Config` mapping of app static limits (`4096`, `3276800`). | Must re-verify against 3.2.0 at wiring; risk of subtle output differences. | `f/c/g/e/a/g.java`, `e.h.b.k.a`, `f/c/g/e/a/a/q.b.a`; `symja_api_check.txt`. |
| B5 | **Which paths use the custom engine `f.c` vs Symja**: settings always select `engine=SYMJA` (`e.h.b.k.a:38`), but `f.c` has its own numeric evaluator and `JCM`/`JSX` engines; not every caller path traced. | Port may rely on Symja for all evaluation; numeric formatting/exactness differences possible (fractions, repeating decimals, DMS, base-n, `highPrecision`). | `f/c/g/e/a/r/c`, `e.h.b.k.a`, `f/c/g/e/a/{a..g}`, `e.h.b.k.a`; `[UNCERTAIN]`. |
| B6 | **Details predicate mapping** (`e.j.g.b`: `e0.E0`, `Q3`, `f6`, `O6`, `Eigen…` checks; `c(c0Var)` result-type detection; `d()` non-real/undefined check) — some Symja head names guessed from context. | Preset selection table must be re-verified with 3.2.0; add tests against the documented table. | `e/j/g/b.java:84-185`; `details_presets_titles.txt`. |
| B7 | **Statistics definitions** depend on `$data` global injection and `Throw[ErrorCasioStatDataEmpty]`; exact injection/reset sequence in app not fully traced. | Stat/regression outputs may differ; must implement/verify data injection. | `symja_custom_definitions.txt`; `e.h.b.k.a`, `e.h.b.q.*`, `e.d.*` stat UI. |
| B8 | **Graph numeric algorithms** (root/intersection/extrema refinement, implicit raster grid/quality, sampling density) not fully reversed; `n.i.a.a.a.a.c` = Symja numeric solver (exact algorithm `[UNCERTAIN]`). | Port defines its own; visual/numeric parity approximate. | `input_graph.md` B.3/B.6. |
| B9 | **Programming language surface** (`e.h.b.o.*` console, `e.h.b.*` evaluator, `f.b.*` TeX, `f.c.g.e.a.o.d.b` JSX path, `MathSteps`/`JCM` engines) — full Mathematica-language behavior is Symja-dependent and app-specific rewrites are partially traced. | Scripting parity is best-effort; define supported subset. | `input_graph.md` A.5; `e.h.b.*` junk-heavy top-level files. |
| B10 | Graphics/text assets not reusable: app fonts/themes/images/sounds/help content have licensing/provenance issues (§3.5). | Cannot copy the app’s visual/content assets blindly; need clean replacements or permissions. | `data_assets.md` §B; `analysis/REPORT.md` §6. |
| B11 | **No dynamic reference**: APK never run (no emulator/device), so no golden outputs/screenshots/perf numbers. | Tests must be built from Symja behavior + app code reading; “parity” is code-level, not empirically A/B-tested. | `analysis/REPORT.md` §13. |
| B12 | `e.t.a.n()`/precision mapping and `highPrecisionMode` (`v()` always false) ambiguous; `pref_key_fraction` default differs between XML pages and `w0()` fallback. | Settings defaults in §3.6 need final pinning; document or choose port defaults. | `e/t/a.java:872,1003`, `e/t/a.w0()`, XML defaults. |

### 5.2 Licensing/legal blockers (`[DECISION]`)

1. **Symja LGPL-3.0** — acceptable for a desktop app if distributed as unmodified library with notices & source offer; confirm legal posture (no static relinking requirement issues; LGPL §4/§6 compliance).
2. **JLaTeXMath GPLv2 + Classpath Exception** — linking allowed; redistribution obligations for the library; confirm whether shipping GPLv2+CPE code in a proprietary product is acceptable. If not: native math renderer or alternative (KaTeX via webview, MathJax; or a permissive renderer) — impacts §1.6.
3. **App content** — TI/Casio help text & manual images, VS Code themes, sounds, premium images, UI strings, About page: **do not redistribute** without rights; produce clean or licensed content. Decide whether to (a) rewrite help, (b) obtain permission, (c) omit.
4. **Fonts** — verify Roboto/Courier Prime licence files & include notices; do not ship `fonts_premium` names as fonts (not present).
5. **Symja docs** (`functions_md`) — confirm doc licence (Symja project) before bundling; else link/rewrite.

### 5.3 Architectural/product decisions needed before code (`[DECISION]`)

| ID | Decision | Options / recommendation |
|---|---|---|
| D1 | Content licensing policy | (a) clean-room rewrite of help/UI/art (recommended) vs (b) seek permissions vs (c) omit help/themes/sounds/premium images. |
| D2 | Math engine | Symja 3.2.0 (recommended: matches app, CAS/graphing/stat/calculus out of the box; heavy deps, LGPL) vs custom engine (huge effort) vs Symja + custom numeric fast-path (optional later). |
| D3 | 2D editor fidelity in P1 | (a) custom 2D Canvas with basic templates in P1 (recommended for parity; effort XL) vs (b) linear text entry + live LaTeX preview in P1, 2D in P2 (faster MVP; UX gap). |
| D4 | Product scope | Clean CalcES-like: include COMPUTE/COMPLEX/STAT/BASE_N/TABLE/MATRIX/VECTOR + details + unit converter + constants + user functions + graphing + scripting (spec’s plan). Exclude TI-84/TI-36/MathSteps emulation & PhotoMath (recommended) unless you want multi-brand parity. |
| D5 | Monetization model | Clean port: **all features free, no ads, no telemetry, no accounts** (assumed). If you want a paid app: choose a simple offline licence key (not copied from app) — separate spec. |
| D6 | LaTeX printer ownership | Port `f.c.g.e.d.j.a` semantics (custom, parity with app 2D/LaTeX; more work) vs Symja `TeXFormFactory` (less work, output differences). Recommend custom printer for display parity; use Symja TeX only for fallback. |
| D7 | Persistence choice | SQLite (schema in §3.6; good for history/search/graph) vs JSON files (app-like, simpler). Recommend SQLite for history/user functions/graph with JSON columns; settings as JSON file. |
| D8 | Currency rates | App fetches `http://floatrates.com/daily/usd.json` over HTTP. Clean port: offline only / bundled snapshot / HTTPS API with user opt-in; **no silent network** (recommended: bundle a static snapshot + optional manual refresh with explicit consent). |
| D9 | Scripting language scope | “Mathematica/Symja subset” with documented limits (loop 10000, recursion 512, 60 s, safe functions) vs full Symja language (powerful but broad, security/perf concerns). Recommend documented subset + limits in P3. |
| D10 | UI/UX & localization | Compose Material 3 desktop; app’s visual identity cannot be copied; design own dark/light themes + fonts; languages: English + Arabic (RTL) at least? Need product choice for locale list. |
| D11 | Help scope | Reuse app’s TOC/mode links (structure) with new/own content; include Symja docs only if licence OK. |
| D12 | Verification target | No app runtime reference: define a characterization corpus & accept Symja 3.2.0 behavior as canonical (recommended). |

### 5.4 Risks & mitigations

| Risk | Mitigation |
|---|---|
| Symja cold start & dependency bloat (many jars, initial symbol loading) | Measure startup; warm engine on splash/background; consider `jlink`/app-image; avoid loading all docs/assets at startup; profile memory. |
| Symja evaluation timeouts/heavy expressions freeze UI | Single evaluation worker + timeout (60 s) + cancel; disable inputs while evaluating; test adversarial expressions; hard limits (recursion/iteration/precision). |
| JLaTeXMath AWT on Windows (headless, HiDPI, font rendering) | Headless flag; offscreen BufferedImage; render on background thread; cache; test at 100–200% scaling; fallback plain text on parse error. |
| 2D editor complexity/schedule | Phase it: token AST + text entry + LaTeX preview first; add templates/layout incrementally with tests; keep an escape hatch (linear mode). |
| Output/format parity gaps (fractions, DMS, base-n, complex, repeating decimals) | Golden test suite; implement formatter as explicit units; compare with Symja 3.2.0 documented outputs; allow user-visible formatting settings. |
| Custom definitions breakage on Symja upgrade / missing `$data` | Register definitions resource; startup smoke test; keep Symja version pinned; tests for stat/regression/angle/calculus functions. |
| Asset licensing/legal | Decide D1 before bundling; keep `analysis/` separate; ship only vetted files + NOTICE file. |
| No dynamic reference → false confidence | Treat app code as spec, Symja as oracle; write characterization tests; document unimplemented app quirks. |
| Windows packaging (jpackage, AV, file associations, data dir) | Use Compose `nativeDistributions`; app data in `%APPDATA%`/`%LOCALAPPDATA%`; test installer; sign/release later. |

### 5.5 Test & verification plan (recommended before coding starts)

- **Engine corpus:** arithmetic/precedence/implicit mult, exact fractions & decimals, powers/logs, trig DEG/RAD/GRAD (incl. inverse, Arg, VectorAngle, `sin(30)`, `arcsin(1/2)`), hyperbolic, complex, matrices/vectors, calculus (D/Integrate/Sum/Product/Limit), Solve, factor/expand/simplify, number theory, stats/regression with `$data`, user functions, random (seeded), errors/timeouts, unit factors (all 40 metric entries), constants (40).
- **Details:** for each preset (general, polynomial, equation, system/ineq, number, complex/non-real, matrix, vector, statistics, number-theory, notation) test the expression → preset → section list mapping + every task command result.
- **Storage:** CRUD + limits + ordering + dedupe + import/export round-trip (history, user functions, graph workspaces, settings).
- **Input:** token AST JSON round-trip, text parser, template insertion/deletion/cursor invariants, lowering↔reverse round-trip.
- **Graph:** sampling correctness (known functions), asymptotes/NaNs, viewport transforms, pan/zoom/fit math, root/intersection/extrema against analytic values, implicit raster, workspace XML/DB round-trip, export PNG.
- **UI smoke:** keyboard shortcuts, focus, copy/paste, undo/redo, window resize/DPI, localization/RTL.

---

## Appendix A — Evidence map (key classes → role → where to read)

| Role | App classes (paths relative to sources) |
|---|---|
| Evaluation config | `f/c/g/e/a/r/c.java` (`EvaluateConfig`); `a/r/a` (angle), `a/r/b` (decimal/symbolic), `a/r/d` (output formats), `a/p/a` (bases), `a/p/b/q` (bit size) |
| Math evaluator | `f/c/g/e/a/g.java` (`MathEvaluator`), `f/c/g/e/a/a.java` (init definitions), `f/c/g/e/a/q/b/a.java` (88 custom definitions), `f/c/g/e/a/o/*` (Symja bridge), `e/h/b/k/a.java` (settings→config), `e/h/b/q/*` (async eval orchestration), `e/h/b/p/*`, `f/c/g/e/a/u/v.java` (result kinds) |
| Output formatting | `f/c/g/e/d/c.java` (AST↔text/Symja/LaTeX/JSON facade), `f/c/g/e/d/j/a.java` (Symja→LaTeX), `j/e.java`/`j/d.java` (printers/factory), `f/c/g/e/d/b..k/*` (DMS, numbers, parsers), `f/c/g/e/d/k/f.java` (LaTeXConverter), `f/c/g/e/d/i/*` (token parsers) |
| Token AST & types | `f/c/g/d/a/b.java` (token list), `f/c/g/e/f/k/g.java` (token base), `f/c/g/e/f/c.java` (type enum), `f/c/g/e/f/{e,f,h,i,k,l,m,g,j}/*` (bracket/function/operator/variable/matrix tokens), `f/c/g/d/a/a.java` (matrix), `f/c/g/e/c/*` (JSON AST), `f/c/g/e/d/c.java` |
| 2D editor/display | `view/display/class_FjVqSUGdeBGwZykQHmxkzzAfYaIeeL` (View), `class_EeBPrqSDEQDmuhAlCznqGWWFoNuKce` (cursor), `class_AcRLqnCNBRIggysGuQSyWIEmWsZgAY` (touch), `e/d/m/a.java` (display fragment), `e/d/q/h.java` (controller), `e/d/d.java` (presenter), `view/matrix/class_u_v_MscdLZ…` (matrix grid) |
| Keyboard | `e/d/q/t/k/a.java` (shortcuts), `e/d/q/t/k/b.java` (actions), `e/d/q/t/k/c.java` (labels), `e/d/q/c.java` (direct key→token), `e/x/e/*` (button model), `e/d/q/t/l/*`, `i/*` (pages) |
| Details | `details/ytivitcAsliateDnoisserpxE_…java`, `e/j/e.java` (AsyncTask), `e/j/g/b.java` (preset selector), `e/j/g/a.java` (base tasks), `e/j/g/k/l/m/n/*` (presets), `e/j/g/d.java` (section collector), `e/j/g/i/f` (interfaces) |
| Graphing | `graph/ytivitcAhparG_…java`, `…ecapskroWhparG_…java`, `e/o/i.java` (fragment), `view/display?` no — `graph/class_TWAzqELOqCLiZBUbtoNtbhGcwisbxz` (View), `e/o/t/*` (items), `e/o/f/g/h/k/o/r/*` (IO, fit, solvers), `e/o/t/b0/*` (analysis overlays) |
| Persistence | `e/i/m/{b,c,e,g}.java` (history), `e/d/z/b.java` (user functions), `f/c/g/j/a.java` (UserFunction), `e/o/{g,h,k}.java` (graph XML), `e/i/e.java` (vars store), `e/t/a.java` + `e/t/e.java` (settings), `e/d/z` + `e/d/o` (UI) |
| Assets/decryption | `e/v/l/a.java` (`fx570` asset loader), `f/c/h/a/*` (Base64/XOR helpers), `e/v/l/*`; extracted clean assets in `analysis/logic/assets_clean/` |
| Custom definitions | `f/c/g/e/a/q/b/a.java` → `analysis/logic/symja_custom_definitions.txt` |

**Companion artifacts:** `analysis/REPORT.md`; `analysis/spec_notes/input_graph.md`; `analysis/spec_notes/data_assets.md`; `analysis/spec_notes/{details_presets_titles.txt, details_a_map.txt, prefs_keys.txt, manifest_counts.txt, clean_assets_detail.txt, symja_api_check.txt}`; `analysis/logic/{string_refs.tsv, decrypted_strings.tsv, res_default_strings.tsv, res_xml/*.xml, app_class_names.txt, all_classes.tsv, symja_custom_definitions.txt, assets_clean/}`; `analysis/recon/{apk_info.json, manifest_facts.json, manifest_components.json, signature.rea.json, AndroidManifest.pretty.xml}`; `analysis/jadx-out/sources/` (12,447 Java files); `analysis/jadx-res/resources/`; `tools/maven/` (Symja 3.2.0 sources + JLaTeXMath 1.0.7 jar/POM downloaded for API verification).

## Appendix B — Custom Symja definitions (source: `analysis/logic/symja_custom_definitions.txt`)

- 9,390 chars, 245 lines, **88 `:=` assignments**; registered at engine init (`f.c.g.e.a.g.u`), verified (`s`), re-registered on failure.
- Groups: **12** degree/gradian trig + inverse + 2-arg ArcTan + Arg + VectorAngle (quoted in §1.3); **Matrix/vector helpers**: `Multiply`, `Permutation`, `MatrixTimes`, `CasioMatrixPower`, `AbsVector`, `Nullity`, `ISurd`; **Statistics/regression**: `SumX/SumX2/SumY/SumY2/SumXY/SumX3/SumX2Y/SumX4/NumberOfItems/MeanX/MeanY/PopulationStdDev/PopulationVarianceX/SampleStdDevX/SampleVarianceX/…/MinX/MaxX/StatMedian/FirstQuartile/ThirdQuartile/…/NormalizeVariate/RegressionFunc/RegressionEq/CoefficientA/B/C/RegressionExpression/CasioCorrelationCoefficient/CasioCoefficientOfDetermination/EstimateX/EstimateX2/EstimateY/CDFNormalDistP/Q/R` (use the `$data` global; throw `ErrorCasioStatDataEmpty`); **Calculus/series helpers**: `UndefinedIntegrate`, `DIntegrate`, `DNIntegrate`, `DSum`, `DProduct`, `DLimit`, `DLimitNegative`, `DLimitPositive`, `NumericDerivative`; **inline app defs** (`f/c/g/e/a/a.java`): `RandomInt`, `Percent`, `MixedFraction`, `Diagonalization`, `Approx`; **TI/stat helper names** in `f.c.g.e.a.q.a.C0297a` (e.g., `TiLinReg`, `ti…reg`, quartiles, `MatrixTimes`, `CasioMatrixPower`, `DIntegrate`, …) — `f/c/g/e/e/b/c/d.a` registers additional constant/function names at init (`[UNCERTAIN]` exact list).
- Port: ship the file as a resource; register in order; add stat `$data` injection/reset; test each group. Some definitions reference app constants/names registered elsewhere — if a definition fails to register, log and isolate (startup smoke test).

## Appendix C — Decisions checklist (for approval before any code)

1. Approve scope: clean CalcES-like desktop app per §4 (P1→P2→P3), **all features free, no ads/accounts/telemetry**, no TI-84/TI-36/PhotoMath emulation unless requested.
2. Approve engine: **Symja 3.2.0** (LGPL-3.0) + **JLaTeXMath 1.0.7** (GPLv2+CPE) — or choose alternatives.
3. Approve content/licensing approach: clean-room UI/help/art, or permissions; confirm which asset groups (if any) may be reused.
4. Choose D3 (2D editor in P1 vs P2), D7 (SQLite vs JSON), D8 (currency source), D9 (scripting subset), D10 (locales/UI direction), D11 (help).
5. Confirm the verification strategy (Symja 3.2.0 as oracle; no APK runtime A/B) and the test corpus ownership.
6. Confirm target environment baseline: Windows 10 x86-64 (min), JDK 21 runtime bundled via jpackage; no network requirement; installer format (MSI/EXE/zip).

*Prepared from static inspection only; no application code or build project has been created. Next action after approval: scaffold the Gradle/Kotlin/Compose project and implement Phase 1 in the order of §4.1.*
