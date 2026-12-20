# WIRED 2.0 — foundation

This branch is the staged foundation for WIRED 2.0. The existing 1.5.0 app,
scripture widget, ACF import pipeline, and widget preferences remain intact.

## Product areas

- **READ** — offline Bible reader, book/chapter navigation, search, cross references.
- **FAVORITES** — saved verse references, collections, and weighted widget selection.
- **chemandu.exe** — private journal with timestamp and optional one-time location capture.
- **TERMINAL** — reading status, history, plans, and optional weather.
- **SETTINGS** — CRT appearance, privacy, backup, and accessibility controls.

## Local data foundation

`WiredDatabase` introduces local tables for favorites, collections, journal entries,
personal notes, reading progress/history, and reading plans.

Journal and personal-note bodies are represented only by `encrypted_payload` blobs.
The UI must not write plaintext journal content or coordinates. Before enabling
journal entry creation, implement authenticated encryption backed by an Android
Keystore key, plus explicit location permission and one-shot location retrieval.
Coordinates should be included inside the encrypted payload, not stored in cleartext
columns. Denying location permission must never block writing.

## Privacy and cost constraints

- No journal synchronization or analytics.
- No continuous location tracking.
- Bible, favorites, notes, journal, history, and settings should work offline.
- Weather is optional and must use a no-cost provider unless the user explicitly
  approves a paid service.
- Backups must be user-initiated and explain that exported data leaves the app's
  private sandbox; offer encrypted export.
- Do not change the existing launcher icon until the supplied WIRED artwork is
  converted into Android adaptive/legacy icon assets and verified.

## Compatibility

The existing app uses Kotlin, Android Views, SQLite-backed scripture data,
WorkManager, and Glance. Build on that stack; do not introduce a second UI
framework or replace the widget as part of the foundation step.

## Next implementation sequence

1. Add safe database migrations and encrypted journal storage.
2. Add app navigation while preserving the current settings screen.
3. Implement READ and FAVORITES against the existing scripture database.
4. Implement the chemandu.exe editor and one-time optional location capture.
5. Add history/plans, terminal, weather, CRT settings, export, and tests.
