---
name: room-migration
description: Mandatory procedure for any change to the Room schema in core/database (new/changed entity, column, index, FTS table, DAO query on a new column). Use before editing any @Entity or @Database class.
---

# room-migration

Rule: **every schema change** = version bump + exported schema + written migration + migration test.
**Never** use `fallbackToDestructiveMigration*`. User notes must survive every update.

## Steps
1. Confirm the Room Gradle plugin exports schemas to `core/database/schemas/` (`room { schemaDirectory(...) }`)
   and that the current version's JSON is committed.
2. Change the entities.
3. Increase `version` in `@Database` by exactly 1.
4. Write the migration:
   - Prefer `@AutoMigration(from = N, to = N+1)` for additive changes; add an `AutoMigrationSpec` for
     renames/deletes (`@RenameColumn`, `@DeleteColumn`, `@RenameTable`, `@DeleteTable`).
   - Otherwise a manual `Migration(N, N+1)` in `core/database/.../migrations/MigrationN_N+1.kt` with
     explicit SQL. For data transformations, test with realistic data (strokes BLOBs included).
   - Register it in the database builder.
5. Build (`./gradlew :core:database:assembleDebug`) so the new `schemas/.../N+1.json` is generated; commit it.
6. Add an instrumented test with `MigrationTestHelper` in `core/database/src/androidTest/`:
   create DB at version N, insert sample rows (one notebook, page, stroke with BLOB), migrate to N+1
   with `runMigrationsAndValidate`, assert the data is intact.
   Keep a test that migrates **from version 1 to the latest** through all migrations.
7. Run `./gradlew :core:database:connectedDebugAndroidTest` with the tablet attached; all green.
8. Note the schema change in the `CLAUDE.md` decision log if it is not trivial.
