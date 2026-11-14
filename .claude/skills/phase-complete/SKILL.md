---
name: phase-complete
description: End-of-phase checklist for Tratto - clean build, tests, lint, qa-reviewer review, device-check, ink-performance (if canvas touched), CLAUDE.md update, commit, summary for the user with manual tests. Stops and waits for the user's OK before merging or starting the next phase. Use when a phase's work is done.
---

# phase-complete

Run the steps **in order**. If a step fails, fix it (or report it) before going on; never skip silently.

1. **Clean build**: `./gradlew clean assembleDebug --console=plain` → must succeed with no new warnings
   worth fixing.
2. **Tests**: `./gradlew testDebugUnitTest`; if the tablet is attached and the phase touched Room or
   instrumented code, also `./gradlew connectedDebugAndroidTest`. Report counts and failures with output.
3. **Lint**: `./gradlew lint` → no new errors. Read `*/build/reports/lint-results-debug.txt`; fix new
   warnings about hardcoded text, accessibility, deprecated APIs.
4. **QA review**: launch the `qa-reviewer` agent on `git diff main...HEAD`. Fix the confirmed findings
   (production code is fixed by the main agent / owning agent, not by qa-reviewer). Re-run tests.
   When useful also run `/code-review` and `/security-review`.
5. **Device check**: `android-build`, then `device-check` (light and dark, landscape and portrait where
   relevant).
6. **Ink performance** (only if the phase touched the canvas): `ink-performance` with the phase label.
7. **CLAUDE.md**: update phase status table, module table, commands, decision log.
8. **Commit** on the phase branch with a descriptive message (and the Co-Authored-By trailer).
9. **Summary for the user** (in Italian):
   - what was done, acceptance criteria and whether each is met;
   - test/lint/performance numbers;
   - open points and known limits;
   - **checklist of things to try by hand with the pen**.
10. **STOP.** Wait for the user's OK. Only after the OK: merge the branch into `main` (`git merge --no-ff`)
    and create the next phase branch.
