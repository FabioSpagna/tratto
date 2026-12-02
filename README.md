<p align="center"><img src="docs/store/feature-graphic-1024x500.png" alt="Tratto – handwritten notes" width="640"></p>

# Tratto

**Handwritten notes for Android tablets with an active stylus.** Pages that feel like paper, low-latency ink, and
handwriting that becomes searchable text – offline, with no account and no ads.

Works on any Android 12+ tablet with an active stylus (Samsung S Pen, Lenovo Tab Pen, Xiaomi, OnePlus, …) using
standard Android APIs only, including multi-window and Samsung DeX. Languages: English and Italian.

> **Beta.** Tratto is young: back up your notebooks and report problems in
> [Issues](https://github.com/FabioSpagna/tratto/issues).

## Features

| | |
|---|---|
| ✍️ **Writing** | Low-latency front-buffered ink with pressure and tilt · fineliner, ballpoint, marker, highlighter, eraser, lasso · color palette and picker · pressure curve · configurable pen buttons · A4 pages blank, lined or squared, white or black paper |
| 🔤 **Handwriting → text** | Offline recognition (Google ML Kit, model downloaded on confirmation) · lasso convert or auto-convert per line · bundled dictionaries that learn your corrections · optional local AI (Gemma, isolated process, no internet) · gestures: scribble to delete, hold to select, write over to correct |
| 🔎 **Find and export** | Full-text search across notebooks including handwriting · vector PDF and plain-text export · share |
| 🔒 **Your data** | Offline-first, no analytics · verified backup/restore to a file you choose · sync (beta) through your own cloud or NAS in an open format (SVG + Markdown) |

Privacy: [PRIVACY.md](PRIVACY.md) · published policy for all Spagnasoft apps: <https://www.spagnasoft.net/?page_id=745>.

## Install

- **Google Play:** coming soon.
- **APK:** every push builds a debug APK, downloadable from the
  [Actions](https://github.com/FabioSpagna/tratto/actions/workflows/build.yml) tab (artifact `tratto-debug-apk`).

## Build

Requirements: JDK 17, Android SDK (compile SDK 37), NDK `30.0.16248370` (for the local AI).

```powershell
./gradlew assembleDebug                 # build
./gradlew testDebugUnitTest             # JVM unit tests
./gradlew lint                          # Android lint
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Without `signing/debug.keystore` the build uses your computer's own debug key.

## Architecture

Kotlin, Jetpack Compose (Material 3), `androidx.ink`, Room, Hilt, Coroutines/Flow. MVVM with feature modules:
`feature:* → core:data → core:database / core:model`; pure-JVM modules (`core:model`, `core:ink-codec`,
`core:notebook-format`) are tested on the JVM.

| Module | Content |
|---|---|
| `app` | Activity, navigation |
| `feature:editor` / `library` / `search` / `settings` | Screens |
| `core:ink-codec` | Compact stroke codec, lasso/eraser geometry |
| `core:database`, `core:data` | Room (sync-ready: UUID v7, HLC, tombstones), repositories |
| `core:recognition`, `core:ai` | ML Kit recognition, dictionaries, local LLM (llama.cpp) |
| `core:export`, `core:notebook-format`, `core:sync` | PDF/text, open format, sync |

More: [CLAUDE.md](CLAUDE.md) (conventions and decisions), [docs/DESIGN.md](docs/DESIGN.md),
[docs/SYNC.md](docs/SYNC.md), [docs/ROADMAP.md](docs/ROADMAP.md).

## Contributing

Contributions are welcome. Before your first pull request is merged you sign the
[Contributor License Agreement](CLA.md) (a comment on the pull request is enough; a bot asks for it).
See [CONTRIBUTING.md](CONTRIBUTING.md).

## License

Copyright © 2026 Fabio Spagnuolo.

Tratto is free software: you can redistribute it and/or modify it under the terms of the
[GNU General Public License version 3](LICENSE) as published by the Free Software Foundation.
It is distributed WITHOUT ANY WARRANTY; see the license for details.

**Additional permission (GPL-3.0 section 7).** As a special exception, the copyright holder gives permission to
link and distribute Tratto with Google ML Kit, Google Play services and the Android/Jetpack libraries it uses,
under their own terms, even though they are not licensed under the GPL. This permission does not extend to other
non-free code.

Third-party components keep their own licenses: fonts Inter and Source Serif 4 (SIL OFL 1.1,
`core/designsystem/src/main/assets/licenses`), llama.cpp (MIT, `core/ai/src/main/cpp/llama.cpp`), word lists from
FrequencyWords (code MIT, data CC BY-SA 4.0).

## Name and logo

"Tratto" and its logo are not covered by the GPL: see [TRADEMARKS.md](TRADEMARKS.md). Forks are welcome under a
different name and icon.
