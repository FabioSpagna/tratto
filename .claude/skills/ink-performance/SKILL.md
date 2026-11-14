---
name: ink-performance
description: Measure rendering performance after a writing session - reset and read `adb shell dumpsys gfxinfo it.tratto.notes`, report janky frames and percentiles, compare with the previous measurement stored in docs/perf/gfxinfo-history.json and suggest where to intervene. Use after any change to the canvas and in phase-complete.
---

# ink-performance

Script: `.claude/skills/ink-performance/gfxinfo.ps1`. History: `docs/perf/gfxinfo-history.json` (committed).

## Steps
1. App open on the editor. Reset counters:
   ```powershell
   pwsh -NoProfile -File .claude/skills/ink-performance/gfxinfo.ps1 -Reset
   ```
2. Ask the user to do a **standard writing session** (~60 s) and tell you when finished:
   write a few lines with pressure variation, one with the highlighter, erase a word, pinch-zoom in/out,
   scroll two pages.
3. Read and store:
   ```powershell
   pwsh -NoProfile -File .claude/skills/ink-performance/gfxinfo.ps1 -Label "<phase/feature>"
   ```
   The script parses total frames, janky frames (%), 50/90/95/99th percentiles, slow UI thread,
   slow draw commands, missed deadlines; appends an entry (with git commit) to the history file and prints
   a comparison with the previous entry.
4. Report to the user: table current vs previous, verdict (target: janky < 5%, p90 ≤ frame budget of the
   display — 8.3 ms at 120 Hz, 16.7 ms at 60 Hz), and **where to intervene** based on the signals:
   - slow UI thread → work in `onDraw`/MotionEvent handling, allocations, recompositions;
   - slow draw commands / high p99 → too many strokes redrawn: check the page bitmap cache and invalidation;
   - slow bitmap uploads → cache bitmaps too large or recreated: reuse them;
   - missed deadlines while zooming → re-render at high resolution only when zoom settles.
5. Note: the in-progress stroke is drawn on the **front buffer** by androidx.ink and does not fully appear
   in gfxinfo. Perceived pen latency must be judged by the user on the device.
