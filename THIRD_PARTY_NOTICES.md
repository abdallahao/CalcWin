# Third-party notices and data sources

## Project identity and license

CalcWin is an independent open-source scientific, graphing, and computer algebra system (CAS) calculator built with Kotlin and Compose Desktop. CalcWin source code is released under the **GNU General Public License v3.0**; the complete license is in [`LICENSE`](LICENSE). The same project license and third-party notices accompany the standalone Windows distribution.

## Runtime and build dependencies

| Component | Version | License | Use |
|---|---:|---|---|
| Symja (`org.matheclipse:matheclipse-core`) | 3.2.0 | **LGPL-3.0** | Symbolic and numerical computation |
| JLaTeXMath (`org.scilab.forge:jlatexmath`) | 1.0.7 | **GPLv2 with Classpath Exception** | Formula rendering |
| SQLite JDBC (`org.xerial:sqlite-jdbc`) | 3.55.0.0 | Apache-2.0 | Local persistence |
| Kotlin / Kotlin Gradle plugins | 2.5.0 | Apache-2.0 | Language and build |
| Compose Multiplatform | 1.13.0 | Apache-2.0 | Desktop UI and rendering |
| kotlinx-coroutines | 1.11.0 | Apache-2.0 | Asynchronous work |
| kotlinx-serialization-json | 1.13.0 | Apache-2.0 | JSON serialization |
| Log4j API / Log4j-to-SLF4J | 2.26.1 | Apache-2.0 | Symja logging bridge |
| SLF4J (`slf4j-simple`) | 2.0.20 | MIT | Logging backend |
| JUnit Jupiter / Platform | 5.14.5 / 1.14.5 | EPL-2.0 | Tests only; not included in the application runtime |

Third-party components remain under their respective licenses. The release includes the project and third-party notices; when redistributing, comply with the applicable license terms, including Symja's LGPL source/relinking requirements and the source and notice requirements for JLaTeXMath.

## Standards-based data

- [`metric_conversion.json`](src/main/resources/metric_conversion.json) contains 40 bidirectional conversion entries. Its existing `data` array and record fields (`id`, `group`, `fromUnit`, `toUnit`, `label`, `factorExpr`) are preserved; factors use SI definitions and reference values from the [NIST Guide to the SI, Appendix B.8](https://www.nist.gov/pml/special-publication-811/nist-guide-si-appendix-b-conversion-factors/nist-guide-si-appendix-b8). Exact defining relationships are represented as exact rational expressions where applicable.
- [`scientific_constants.json`](src/main/resources/scientific_constants.json) contains 40 constants using values from the [NIST 2022 CODATA recommended values](https://physics.nist.gov/cuu/Constants/Table/allascii.txt), represented to their published precision.
- [`calcwin_definitions.wl`](src/main/resources/calcwin_definitions.wl) contains CalcWin's degree/gradian angle wrappers, permutation helper and matrix-nullity helper. Statistical summaries and regression fits are implemented in Kotlin.

No third-party manuals, media, fonts, or theme files are bundled. Compose supplies the interface resources and JLaTeXMath supplies the math-rendering fonts.
