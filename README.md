# CalcWin

**A local scientific, graphing, and computer algebra calculator for Windows.**

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-blue.svg)](LICENSE)

CalcWin brings a scientific calculator, symbolic math engine, graphing workspace,
statistics tools, and a small CAS scripting environment together in one desktop
application. It is built with Kotlin and Compose Desktop and runs locally:
no account, cloud service, advertising, billing, or telemetry is required.

## Screenshots

The following captures are from the packaged Windows application at 1360×800 dp.

| Calculator | Graphing |
|---|---|
| ![CalcWin calculator](docs/screenshot-main.png) | ![CalcWin graphing workspace](docs/screenshot-graph.png) |

| CAS script console | Structured 2D math input |
|---|---|
| ![CalcWin script workspace](docs/screenshot-script.png) | ![CalcWin 2D editor](docs/screenshot-2d.png) |

## Features

### Calculate and explore

- Nine calculator modes, including COMPUTE, COMPLEX, MATRIX, VECTOR, STAT,
  BASE-N, TABLE, GRAPH, and SCRIPT.
- Symbolic and decimal evaluation, configurable angle/output modes, history,
  keyboard shortcuts, and a visual keypad with SHIFT and ALPHA functions.
- Equation solving, derivatives, integrals, sums, products, limits, roots,
  matrices, vectors, complex/polar values, and user-defined functions.
- Expression Details, unit conversion, scientific constants, and table/CSV
  workflows. Reference data follows NIST SI guidance and 2022 CODATA values.

### Graph

Plot Cartesian, polar, parametric, implicit, point, scatter, line, histogram,
and box-plot data. Pan, zoom, fit, trace, adjust a graph parameter, and show
roots, extrema, inflections, and intersections. Export a graph to PNG or copy
it to the clipboard. Workspaces persist locally and support XML import/export.

### Script

Write and run Symja/Mathematica-style `.wl` or `.txt` scripts in a line-numbered
editor with syntax highlighting and Light, Dark, or Monokai palettes. Run/Stop,
iteration limits, a 512-level recursion limit, a 60-second default timeout,
captured `Print` output, and rendered results are available in the workspace.

### Structured math input

The optional 2D editor provides visual templates and editing for fractions,
roots, powers, absolute values, integrals, sums, products, limits, and inline
matrices. Text input remains available, and both input modes share the parser
and evaluation engine.

## Download

- **Current published build:** [CalcWin v1.0.2](https://github.com/abdallahao/CalcWin/releases/tag/v1.0.2).
- Download `CalcWin-Windows-x64.zip` from the release assets (approximately
  109 MB). Extract the archive and run `CalcWin\CalcWin.exe`.
- Keep `CalcWin.exe`, the sibling `app` folder, and the `runtime` folder
  together. The standalone app includes its Java runtime; a separate JDK is
  not required to run it.
- **SHA-256:** `300D404CA8A94C603DE82C7870D94A11AF087A68B27A2BD38F92E5181A9F8047`
- The executable is unsigned, so Windows SmartScreen may show a warning.
- User data is stored in `%APPDATA%\CalcWin` (`calcwin.db` and `settings.json`).
- Close older copies before upgrading. If only `calces.db` exists, CalcWin
  takes a SQLite snapshot into `calcwin.db` and keeps the original. If both
  exist, it uses `calcwin.db` without merging or replacing either database.
- Script edits prompt for Save, Discard or Cancel before replacing the draft or
  closing the app. Graph edits are saved before switching workspaces or leaving
  Graph. If a save fails, the draft stays available for another attempt.

## Quickstart from source

### Requirements

- Windows 10 or 11, x64.
- JDK 21. The project includes the Gradle wrapper (Gradle 8.14.3).
- Internet access is needed for the initial dependency download; runtime
  calculation and stored data are local.

### Build and run

From the repository root in PowerShell:

```powershell
$env:JAVA_HOME = 'C:\path\to\jdk-21'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

.\gradlew.bat test
.\gradlew.bat headlessCheck
.\gradlew.bat run
```

To package the standalone application:

```powershell
.\gradlew.bat createDistributable
```

The app image is created at
`build\compose\binaries\main\app\CalcWin\CalcWin.exe`. Keep its `app` and
`runtime` directories beside the executable when running it in place.

## Project layout

```text
src/
├─ main/kotlin/calcwin/
│  ├─ data/       SQLite repositories, settings, units, constants
│  ├─ details/    Expression Details evaluation
│  ├─ graph/      GraphSampler, GraphImplicit, GraphViewport, rendering and XML
│  ├─ input/      Parser, AST, structured 2D editor and TwoDTemplates
│  ├─ math/       Symja integration, formatters, statistics and tables
│  ├─ platform/   App paths, LaTeX rendering and headless checks
│  ├─ script/     Script parsing, execution and samples
│  └─ ui/         Calculator panels plus ui/graph and ui/script components
└─ test/kotlin/calcwin/tests/
   └─ JUnit 5 tests for math, persistence, graphing, scripting and UI logic
```

`src/main/resources/` contains the NIST-aligned conversion data, scientific
constants, and `calcwin_definitions.wl` helper definitions.

## Persistence and privacy

CalcWin stores its SQLite database and settings under `%APPDATA%\CalcWin`.
The database is named `calcwin.db`; schema migrations are applied
automatically. On systems without `APPDATA`, the app uses `~/.calcwin`.
History, settings, and graph workspaces stay on the local machine. Script files
are opened and saved by the user and are not uploaded or automatically logged.

## Verification

Run `.\gradlew.bat test` for the JUnit suite and
`.\gradlew.bat headlessCheck` for a headless runtime smoke test covering engine
initialization, arithmetic, trigonometry, calculus, BASE-N, matrices,
statistics, SQLite, offscreen JLaTeXMath, graph PNG rendering, and script
execution.

## Dependencies and licensing

CalcWin is distributed under the GNU General Public License, version 3.0
([LICENSE](LICENSE)). Key runtime components include Symja 3.2.0 (LGPL-3.0),
JLaTeXMath 1.0.7 (GPLv2 with Classpath Exception), Kotlin 2.5.0, and Compose
Multiplatform 1.13.0. Third-party components retain their own licenses.
See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for dependency notices,
data sources, and redistribution guidance.

## Authors

- Sami Abuhwaidia
- [Abdallah Obeid](https://github.com/abdallahao)
- [Ywigseiheiwiwhej](https://github.com/Ywigseiheiwiwhej)

## Links

- [Source repository](https://github.com/abdallahao/CalcWin)
- [Releases](https://github.com/abdallahao/CalcWin/releases)
- [License](LICENSE)
- [Third-party notices](THIRD_PARTY_NOTICES.md)
