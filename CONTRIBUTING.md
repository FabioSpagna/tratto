# Contributing to Tratto

1. **Sign the CLA once.** On your first pull request a bot asks you to sign the
   [Contributor License Agreement](CLA.md): reply with the sentence it gives. It covers all your future
   contributions.
2. **Follow the project rules** in [CLAUDE.md](CLAUDE.md): code and comments in English, every user-visible string
   in `values/strings.xml` (English) and `values-it/strings.xml` (Italian), no network except model downloads and
   user-configured sync, no analytics, Room changes with a migration and a migration test.
3. **Design**: every screen follows [docs/DESIGN.md](docs/DESIGN.md).
4. **Before opening the pull request**: `./gradlew assembleDebug testDebugUnitTest lint` must pass (CI runs the same).
   Small, focused commits with descriptive messages.

Debug builds from CI are signed with the project's own key, which forks do not have: to try your changes, build and
install them locally with your own debug key.
