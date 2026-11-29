# Tratto – handwritten notes for Android tablets

Native Android app for handwritten notes with stylus, offline handwriting recognition, voice notes with local
transcription and optional sync to the user's own cloud/NAS. **Multilingual** app: UI, handwriting recognition and
transcription (Italian and English first, more languages by adding resources/models).
**Device-agnostic**: must work on any Android 12+ tablet with an active stylus (Samsung Galaxy Tab + S Pen, Lenovo,
Xiaomi, OnePlus, …) using only standard Android APIs — no vendor SDKs. Reference test device: Lenovo Yoga Tab Plus
**TB710FU** (Android 16, Snapdragon 8 Gen 3, 8 GB) + Lenovo Tab Pen Pro (pressure, tilt, side buttons).
Portability rules: tilt/orientation optional per stylus; eraser reachable without an eraser tip (button, toolbar);
pressure normalized + user curve; no fixed frame-rate assumptions (60–144 Hz); resizable windows, multi-window and
Samsung DeX supported (no locked orientation, state survives resize); low-latency front-buffer with automatic fallback.
Package: `it.tratto.notes`. Developed in VS Code; build and install from the command line (PowerShell on Windows).

## Stack (stable versions only — pinned in `gradle/libs.versions.toml`)
- Kotlin 2.4.21, KSP 2.3.14, AGP 9.5.1 (built-in Kotlin), Gradle wrapper
- Jetpack Compose (BOM 2026.09.00), Material 3, tablet-first layouts (landscape + portrait)
- Ink: `androidx.ink` 1.0.0 (InProgressStrokesView, front-buffered rendering via `androidx.graphics` 1.0.4),
  `androidx.input:input-motionprediction` 1.0.1
- Recognition: Google ML Kit Digital Ink Recognition 19.0.0, one model per language (`it`, `en`, …) downloaded on
  user confirmation
- Voice (phase 7): whisper.cpp (MIT) via NDK/JNI, multilingual quantized model downloaded on confirmation — `docs/VOICE-NOTES.md`
- Sync (phase 6): own file-based sync engine over SAF folders (Google Drive, OneDrive, Dropbox, Synology Drive apps)
  and WebDAV (Synology NAS, Nextcloud, …) — `docs/SYNC.md`
- Persistence: Room 2.8.5 with exported schema; strokes stored with our own compact binary codec; **sync-ready model**
  (UUID v7 ids, HLC timestamps, tombstones, outbox) from phase 2
- DI: Hilt 2.60.1 · Async: Coroutines/Flow 1.11.0
- Tests: JUnit 4, Turbine, Robolectric, androidx.test instrumented tests for Room
- minSdk 31, compile/target SDK = latest stable

## Architecture
MVVM + repositories, feature modules, convention plugins in `build-logic/`.
Dependency rule: `feature:* → core:data → core:database / core:model`. Features never depend on each other.
`core:model` and `core:ink-codec` are pure JVM (no Android) so their tests run on the JVM.

| Module | Content | Phase |
|---|---|---|
| `app` | MainActivity, NavHost, `@HiltAndroidApp` | 0 |
| `build-logic/convention` | Gradle convention plugins | 0 |
| `core:designsystem` | M3 theme, brand colors, shared components | 0 |
| `core:model` | Domain models (pure Kotlin) | 1 |
| `core:ink-codec` | Stroke binary codec, lasso/eraser geometry (pure Kotlin) | 1 |
| `feature:editor` | Canvas, pen toolbar, undo/redo | 1 |
| `core:database`, `core:data` | Room, repositories, autosave | 2 |
| `feature:library` | Notebook library, trash | 2 |
| `core:recognition` | `HandwritingRecognizer` + ML Kit implementation | 3 |
| `feature:search`, `core:export` | FTS search, PDF/text export | 4 |
| `feature:settings` | Settings, pen buttons, language, backup, onboarding | 5 |
| `core:sync` | Sync engine (outbox → per-device logs, merge), SAF + WebDAV transports | 6 |
| `core:transcription`, `feature:voice` | whisper.cpp JNI, `SpeechTranscriber`, recording UI | 7 |

Modules are created only in the phase that uses them (no empty modules).

## Design
Visual style is defined in **`docs/DESIGN.md`** — mandatory for every screen and component.
In short: minimal "digital paper" look inspired by e-paper tablets (reMarkable-like), monochrome UI on warm
paper (`#F7F5F0`), no shadows or gradients, thin line icons, slim collapsible side toolbar; **color only in the
ink** (curated palette + picker) and notebook covers; pressure/tilt-driven tools (fineliner, ballpoint, marker,
brush, pencil, calligraphy, highlighter). Bundled fonts (serif titles, sans UI), no dynamic color.

## Commands (PowerShell, from repo root)
```powershell
./gradlew assembleDebug                      # build
./gradlew testDebugUnitTest                  # JVM unit tests (all modules)
./gradlew connectedDebugAndroidTest          # instrumented tests (tablet connected)
./gradlew lint                               # Android lint
adb devices -l                               # check tablet
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n it.tratto.notes/.MainActivity
adb logcat --pid=$(adb shell pidof it.tratto.notes)
```
Skills wrap these: `android-build`, `device-check`, `ink-performance`, `phase-complete`.

## Conventions
- Code, identifiers and comments in **English**.
- **Multilingual UI**: no hardcoded user-visible strings. `res/values/strings.xml` = **English** (fallback),
  `res/values-it/strings.xml` = **Italian**; every new string goes in **both** (lint `MissingTranslation` must stay clean).
  Plurals via `<plurals>`, dates/numbers formatted with the current locale, no string concatenation for sentences.
  Per-app language via `generateLocaleConfig` (Android 13+ app language setting).
- Recognition and transcription are per-language too: the user chooses languages; models download on confirmation.
- Small functions, no dead code, no deprecated APIs when a stable alternative exists.
- No heavy work on the main thread (I/O, recognition, serialization). StrictMode on in debug.
- Survive rotation and process death without data loss; user-visible errors localized and understandable.
- **Offline-first**: everything works without network. Network only for (a) model downloads after user confirmation
  (ML Kit, Whisper) and (b) sync to destinations the user configures. No analytics, no own servers,
  free and maintained libraries only.
- **Sync-ready data**: UUID v7 ids, HLC `createdAt/updatedAt`, `deletedAt` tombstones, outbox written in the same
  transaction, strokes immutable (insert + soft delete only). See `docs/SYNC.md`.
- **Device**: never wake the tablet from standby or change its settings (rotation, night mode, uninstall) without
  asking the user first. Check `adb shell dumpsys power` (`mWakefulness=Awake`) before device steps.
- Room: every schema change → version bump + exported schema + migration + migration test
  (skill `room-migration`). Never `fallbackToDestructiveMigration`.
- Git: one branch per phase (`phase/<n>-<name>`), small descriptive commits, merge to `main` only after
  the user's OK.

## Subagents (`.claude/agents/`)
android-architect (read-only planning), ink-engineer, recognition-engineer (handwriting + speech transcription),
data-engineer, sync-engineer, ui-designer, qa-reviewer (tests only; reports production issues with file:line).
Rules: parallel work only for research/analysis/review; code is written one module at a time; two agents
never touch the same files; every phase goes through qa-reviewer before the user's approval.

## Phase status
| Phase | Scope | Status |
|---|---|---|
| 0 | Environment, skeleton, CLAUDE.md, agents, skills | ✅ done |
| 1 | Writing canvas | ✅ done |
| 2 | Notebooks and saving | ✅ done |
| 3 | Handwriting recognition (lasso convert, auto-convert mode, system spell checker, text boxes, indexing) | ✅ done |
| 4 | Search and export (FTS + typed text, highlight, vector PDF, text, share) | ✅ done |
| 5 | Polish (pen buttons, pressure curve, paper white/black, languages, backup/restore, onboarding, color picker, library previews, gestures) | ✅ done |
| 6 | Sync: open format, one sync file (Drive, Synology Drive…) + Synology/WebDAV; Play Store release setup | ✅ done (sync beta) |
| 7 | Voice notes with local Whisper transcription, search in transcripts | ⬜ |

Next steps and nicer features: **`docs/ROADMAP.md`**.

## Decision log
| Date | Decision | Why |
|---|---|---|
| 2026-11-14 | ML Kit Digital Ink accepted despite Google usage telemetry | Only free, offline, good-quality recognizer for Italian; isolated behind `HandwritingRecognizer` so it can be replaced |
| 2026-11-14 | Own versioned stroke codec (delta + varint), not `ink-storage` | DB format independent from library internals; export/recognition read points without Ink |
| 2026-11-14 | Vertical continuous scroll of A4 pages (1000×1414 logical units) | User choice; natural with pinch zoom/pan |
| 2026-11-14 | minSdk 31 | Target tablet runs Android 13+; avoids compat code |
| 2026-11-14 | Modules created per phase | No empty/dead modules |
| 2026-11-14 | "Digital paper" style (reMarkable-like) with colored ink and pressure tools — see `docs/DESIGN.md` | User choice: one consistent standard; UI monochrome, color reserved for ink |
| 2026-11-14 | Icon: ink-blue cursive "t" on paper background (replaces blue gradient) | Coherent with the paper style |
| 2026-11-14 | Navigation 3 (1.2.1) instead of Navigation Compose | Stable, Compose-first, back stack owned as state and saveable |
| 2026-11-14 | Gradle 9.9.1 wrapper (AGP 9.5 needs ≥ 9.6), compile/target SDK 37 (max for AGP 9.5) | Latest stable compatible |
| 2026-11-14 | `dataExtractionRules`: cloud backup excluded, device-to-device transfer allowed | No data to Google Drive (offline/privacy); moving to a new tablet still works; local backup file comes in phase 5 |
| 2026-11-14 | Bundled variable fonts Inter + Source Serif 4 (OFL, licenses in `core/designsystem/src/main/assets/licenses`) | Offline, two weights via font variation |
| 2026-11-14 | `core:model` postponed to phase 1 | Nothing to put in it yet (no empty modules) |
| 2026-11-14 | Multilingual app: English fallback in `values/`, Italian in `values-it/`, per-app language | User requirement: the whole app must be multilingual |
| 2026-11-14 | Sync = own file-based engine over SAF folder + WebDAV, phase 6 (`docs/SYNC.md`) | User choice: covers Google Drive, OneDrive, Dropbox, Synology Drive, NAS without proprietary SDKs or OAuth registrations |
| 2026-11-14 | "Fully offline" relaxed to "offline-first" | Sync and model downloads need network, only when the user configures/confirms them |
| 2026-11-14 | Voice notes with local whisper.cpp transcription, phase 7 (`docs/VOICE-NOTES.md`) | User choice: most accurate multilingual offline engine; audio never leaves the device |
| 2026-11-14 | Sync-ready data model from phase 2 (UUID v7, HLC, tombstones, outbox, immutable strokes) | Avoids heavy migrations when sync arrives |
| 2026-11-14 | Only stable `StockBrushes` (marker, pressurePen, highlighter); no `@Experimental*` Ink APIs; brush/pencil/calligraphy postponed | Custom brushes are experimental in ink 1.0.0 and 1.1.0-alpha11; user choice. Pressure curve applied to input pressure instead |
| 2026-11-14 | MainActivity handles rotation/resize itself (`configChanges`, not uiMode/locale/density) | Avoids re-tessellating every ink stroke after rotation (measured p99 28 ms); smoother multi-window/DeX resizing. Compose reacts to LocalConfiguration |
| 2026-11-14 | Pen double tap (Lenovo keyCode 601, 612 on later firmware, + standard `KEYCODE_STYLUS_BUTTON_TAIL`) toggles eraser | Observed via getevent: the key reaches the focused app before the vendor handler; configurable in phase 5 |
| 2026-11-14 | Local text correction: system spell checker now; optional local LLM in phase 7 | ML Kit GenAI proofreading is beta and needs AICore (absent on TB710FU); user chose both, in stages |
| 2026-11-15 | System spell checker replaced by bundled word-frequency dictionaries (FrequencyWords, CC BY-SA 4.0, IT+EN) choosing among ML Kit candidates + personal words learned from corrections; local LLM next | Device logs: spell checker never corrected; dictionary restores accents and drops nonsense words, but cannot do grammar ("è il" vs "è di") |
| 2026-11-14 | Paper white/black setting and auto-convert mode delivered early (feature:settings started in phase 3) | User requests |
| 2026-11-14 | Test device Lenovo TB710FU, Android 16: ZUI relaunches the activity several times at launch | UI tests wait with `waitForText` tolerant to missing Compose hierarchy |
| 2026-11-15 | Converted text is markdown in positioned paragraphs; body size fixed, headings/bold from handwriting relative to the user's usual size/pressure; auto-convert per whole line (2.5 s pause or next line) | User feedback: text sizes exaggerated, too little context; user chose positioned paragraphs over one flow per page |
| 2026-11-15 | Toolbar moved to the top bar, colored pen icons (docs/DESIGN.md exceptions) | User request |
| 2026-11-27 | Gestures from the design board (artifact "Gesti, selezione ed editor testo"): scribble over words deletes them (straight lines always stay ink, strike gestures removed); eraser modes whole word and area; pen/finger hold on a word selects it, handles extend, drag moves; pen corrections on typed text (write over a word, caret to insert) | User chose options A+C, B (+lasso tool), B (+alternatives bar) |
| 2026-11-27 | Typed text sits on the ruling: rows exactly 8 mm (H1 two), baseline on the ruled line; text on lined pages is snapped (also existing boxes, saved once) | User: "il testo non segue le linee" |
| 2026-11-27 | Handwriting languages offered: it, en (bundled dictionaries); app language via Android 13+ per-app locale (system setting on 12) | Only languages with a dictionary give good results |
| 2026-11-27 | Backup = zip (VACUUM INTO snapshot + settings/pen/personal words + SHA-256 manifest); restore is verified, staged and swapped at next start before Room opens, previous data kept aside | Never leave the user without data; no destructive work while Room is open |
| 2026-11-29 | Sync = open format (per notebook: notebook.json + page SVG + Markdown, `core:notebook-format`), three-way merge per notebook against a device-only base | User: personal cloud, open format editable in Tratto and from the cloud, automatic |
| 2026-11-29 | Main sync destination = one zip picked like the backup file (Drive, DS file, Synology Drive…), written once per sync after checking it was not replaced; Synology DSM API and WebDAV kept as secondary | DS file / Synology Drive offer files but not folders in the system picker; Google sign-in needs a Cloud Console registration (dropped) |
| 2026-11-29 | Shared debug key outside the repo (`signing/debug.keystore`, git-ignored; CI gets it from the `DEBUG_KEYSTORE_BASE64` secret); history rewritten without it, commits with the GitHub noreply address | Builds from any source update the installed app without data loss; repository ready to be opened |
| 2026-11-27 | Notebook "last edit" computed in the list query (max updated_at of pages, strokes, text boxes), not written on the notebook row | Writing must not look like a notebook metadata change to sync |
| 2026-11-29 | Play: personal account, non-trader; upload key `signing/upload.jks` + `keystore.properties` (git-ignored, also GitHub environment `play`), Play App Signing; tag `v*` → GitHub release with APK + internal track (once `PLAY_SERVICE_ACCOUNT_JSON` is set); CI versionCode = 100 + run number | Releases from the command line/CI; first Play upload manual (versionCode 1) |
| 2026-11-29 | Store listing in `fastlane/metadata/android`, release notes in `fastlane/whatsnew`, graphics from `docs/store/render_graphics.py`, privacy policy `PRIVACY.md` | One source for Play texts, reviewable in git |
