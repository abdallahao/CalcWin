# Third-party notices & attribution

## Project license

CalcWin is released under the **GNU General Public License v3.0** — the full text is in [`LICENSE`](LICENSE). The source repository and the standalone Windows ZIP are distributed under GPL-3.0.

Third-party components remain under their own licenses (details below). Symja is **LGPL-3.0**, which permits use in a GPL-3.0 combined work provided its notice and source/relinking terms are met; JLaTeXMath is **GPLv2 with the Classpath Exception**, and GPLv2-or-later terms allow combination with GPLv3 while the Classpath Exception covers linking; the Apache-2.0, MIT and EPL dependencies are compatible with GPL-3.0. When redistributing, keep this file, [`LICENSE`](LICENSE), the third-party license texts and the corresponding source-availability information.

## APK-derived data resources

CalcWin (Phase 1 + Phase 2 + Phase 3) is a clean desktop re-implementation. It does **not** bundle the Android app's Casio/TI help documentation, premium images, editor themes, sounds, fonts, HTML bundle, UI strings, decoys or other app assets. Four data/definition resources are taken from the target APK analysis:

| Resource | Source (APK analysis) | Contents / modifications |
|---|---|---|
| `src/main/resources/symja_custom_definitions.txt` | `f.c.g.e.a.q.b.a` (`analysis/logic/symja_custom_definitions.txt`) | 97 Mathematica-style statements for angle wrappers (`SinDegree`, `SinGradian`, `ArgDegree`, 2-arg `ArcTanDegree`, `VectorAngle…`), statistics (`SumX`, `MeanX`, `StatMedian`, `FirstQuartile`, `ThirdQuartile`, `PopulationStdDev`, `SampleStdDevX/Y`, `CoefficientA/B/C`, …) and calculus helpers. **Port patches**: `PopulationStdDev` and `SampleStdDevX/Y` use the equivalent vectorized `Total[Power[…]]` formulas instead of `Sum[...]`/`StandardDeviation`, because Symja 3.2.0 hits its iteration limit on real-valued data; results are identical for exact data and numeric for decimals. Comments were not kept in the resource (the statement splitter is comment-unaware). |
| `src/main/resources/symja_stats_definitions.txt` | `f.c.g.e.e.b.c.f.c` (extra Symja definitions string embedded in the APK) | 28 helper/regression statements: `NumericListQ`, `ExpandList`, `GetRegDataError`, `IsRegDataValid`, `CheckDimAtLeast`, `TiLinReg`, `TiQuadReg`, `TiLnReg`, `TiExpReg`, `TiEulerExpReg`, `TiPwrReg`, `TiInverseReg` (including their 3/4-argument overloads). **Port patches**: the debug `Print["MeanX: ", …]` line was removed from `TiQuadReg`; `TiLnReg` rationalizes/normalizes `y` and uses postfix `N` to avoid a Symja 3.2.0 iteration-limit loop on decimals. These definitions are registered for parity/reference; STAT regressions are computed natively in Kotlin with the same formulas (see README). |
| `src/main/resources/metric_conversion.json` | `analysis/logic/assets_clean/root/metric_conversion.json` | The 40 unit-conversion entries (symbol, description, factor expression, category). Evaluated as exact rationals by `UnitConverter`/`FactorEvaluator`; temperature entries use the app's `{term}` formulas. Unmodified JSON. |
| `src/main/resources/scientific_constants.json` | `analysis/logic/assets_clean/root/scientific_constants.json` | The 40 scientific constants (symbol, name, value, unit). Units are cleaned to Unicode superscripts and symbols mapped to parser-safe ASCII identifiers at load time; the JSON itself is unmodified. |

These four short mathematical definitions/data tables are included in the GPL-3.0 source release; their provenance is the target APK analysis. No other APK files (help XML/MD, images, themes, sounds, UI copy, decoys) are included in `windows_port/`.

**Phase 3 (graphing, scripting editor/runtime, 2D math editor, matrix literals)** was implemented as original Kotlin code from the clean behaviour/spec notes; it adds **no** APK-derived resources, assets, code, manual XMLs, premium images or theme files. The graph palette, Script editor Light/Dark/Monokai-inspired palettes and 2D layout/drawing are original colour/layout choices written for this port. The graph `<document>` XML reader/writer follows the public behavioural description in `analysis/spec_notes/input_graph.md` §B.5; script execution uses the already-bundled Symja engine and the script sample is original. No new runtime or test dependencies were added.

## Runtime dependencies

| Component | Version | License | Notes |
|---|---|---|---|
| **Symja** (`org.matheclipse:matheclipse-core` and transitive modules: `matheclipse-parser`, `matheclipse-external`, apfloat, Hipparchus, Guava, commons-*, LogicNG, fastutil, Janino, choco-solver, Kryo, log4j-api, JAS, …) | 3.2.0 | **LGPL-3.0** | Dynamic linking; ship unmodified jars with LGPL notice and source offer/URL. Review LGPL §4/§6 obligations before distribution. |
| **JLaTeXMath** (`org.scilab.forge:jlatexmath` + `jlatexmath-font-greek`, `jlatexmath-font-cyrillic`) | 1.0.7 | **GPLv2 with Classpath Exception** | Used for read-only LaTeX rendering. The Classpath Exception allows linking, but JLaTeXMath itself remains GPLv2; include source/notice as required. **Legal review recommended**; alternatives: native math renderer or KaTeX/MathJax. |
| **SQLite JDBC** (`org.xerial:sqlite-jdbc`) | 3.55.0.0 | Apache-2.0 (bundles SQLite, public domain) | Native SQLite library for Windows x64 included in the jar. |
| **Kotlin stdlib / Kotlin Gradle plugin** | 2.5.0 | Apache-2.0 | |
| **Compose Multiplatform** (`org.jetbrains.compose.*`, Skiko, Compose runtime/UI/foundation/material3) | 1.13.0 | Apache-2.0 | Skiko includes native binaries; see JetBrains notices. |
| **kotlinx-coroutines** (`core`, `swing`) | 1.11.0 | Apache-2.0 | |
| **kotlinx-serialization-json** | 1.13.0 | Apache-2.0 | Also used for the unit/constant JSON resources, user-function params, matrix/vector storage and Phase 3 graph payload/view JSON. |
| **SLF4J** (`slf4j-simple`) | 2.0.20 | MIT | |
| **Apache Log4j** (`log4j-to-slf4j`, `log4j-api`) | 2.26.1 | Apache-2.0 | Bridge routes Symja's log4j-api calls to SLF4J. |
| **JUnit Jupiter / JUnit Platform** (test only) | 5.14.5 / 1.14.5 | EPL-2.0 | Test-scope only; not redistributed with the app. |

No new third-party dependencies were added in Phase 2 or Phase 3; all libraries are resolved from Maven Central and pinned in `build.gradle.kts`.

## Bundled assets

No image/audio/theme/help/HTML assets are bundled. The UI uses Compose Material 3 defaults and system fonts; JLaTeXMath supplies its own math fonts. `docs/screenshot-main.png`, `docs/screenshot-graph.png`, `docs/screenshot-script.png` and `docs/screenshot-2d.png` are project screenshots (not shipped in the app image). The app icon/titlebar icon is the Compose runtime default, not the original app's artwork.

## Application name

"CalcWin" is a placeholder working name for this port; it is not affiliated with the original app's publisher. The original app's name/branding/artwork are not used.
