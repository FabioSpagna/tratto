---
name: mlkit-recognition
description: Project guidelines for Google ML Kit Digital Ink Recognition in Tratto - model download with confirmation, no-network handling, off-main-thread recognition, preContext and WritingArea, result caching, tests with recorded stroke fixtures. Use whenever writing or reviewing code in core/recognition or anything that calls the recognizer.
---

# mlkit-recognition

Dependency: `com.google.mlkit:digital-ink-recognition` (version in `libs.versions.toml`).
Known trade-off (decision log): ML Kit sends anonymous usage metrics to Google; accepted by the user.
Never add other network calls.

## 1. Abstraction
- Feature code depends only on `HandwritingRecognizer` (in `core:recognition`):
  `suspend fun recognize(strokes: List<Stroke>, context: RecognitionHint): RecognitionResult` and
  `val modelState: StateFlow<ModelState>`. The ML Kit class is an internal implementation bound with Hilt.

## 2. Model management
1. Multilingual: one model per language the user enables (`it` and `en` first, any other supported tag later).
   Resolve with `DigitalInkRecognitionModelIdentifier.fromLanguageTag`;
   handle `null` (unsupported) explicitly.
2. Check with `RemoteModelManager.isModelDownloaded(model)` at startup → `ModelState.Absent | Ready`.
3. **Download only after explicit user confirmation** (dialog with model size ~20 MB and "requires network").
   Use `DownloadConditions.Builder().build()` (Wi-Fi requirement configurable later in settings).
4. No network: map the failure to `ModelState.Error(reason = NoNetwork)` and show a localized message (string resources in English + Italian)
   with a retry action; never retry in a tight loop.
5. Expose `Downloading` while the task is running; survive rotation (state lives in a singleton, not the UI).

## 3. Recognition
- Convert strokes: one `Ink.Stroke` per domain stroke, points `Ink.Point.create(x, y, tMillis)`
  in **page coordinates** (same space as `WritingArea`).
- Always pass `RecognitionContext` with:
  - `WritingArea(width, height)` = bounding box of the selection/line (improves case and size estimation);
  - `preContext` = up to the last 20 characters recognized before this line (empty string if none).
- Run on `Dispatchers.Default`; ML Kit `Task`s are awaited with `kotlinx-coroutines-play-services` `await()`.
  Never block the main thread; cancel work when the page is closed.
- Recognize per **line** (strokes grouped by vertical overlap), not per page: better accuracy and a
  rectangle for search highlighting.
- Keep the top candidate as text, store the other candidates only if needed by the UI.
- Close the recognizer (`DigitalInkRecognizer.close()`) when the owning scope ends.

## 4. Caching
- Cache key = hash of the line's stroke ids + modification times + model version.
- Persist results as `RecognizedSegment` (via data layer). Re-recognize only lines whose hash changed.

## 5. Tests
- Fixtures: JSON files in `core/recognition/src/test/resources/fixtures/` recorded on the tablet
  (debug menu "Esporta tratti"): `{ "expected": "...", "strokes": [[{x,y,t,p}...]] }`.
- JVM tests cover: line grouping, preContext building, cache invalidation, state transitions (Turbine).
- Instrumented test (device with model downloaded) measures accuracy on fixtures: report the character
  error rate rather than asserting exact strings.
