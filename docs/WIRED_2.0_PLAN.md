# WIRED 2.0 — implementation plan

## Product direction
WIRED is an offline-first Bible reader and personal scripture archive with a dark CRT / terminal visual identity. The violet Bible-and-cross mark is the primary app icon; phosphorescent green is the alternate theme.

## Baseline and safety
- Keep `main` as the stable 1.5.0 line until 2.0 is tested.
- Develop 2.0 on `feature/wired-2.0-foundation`.
- Preserve the existing applicationId so test builds can update the installed app.
- Keep personal data separate from bundled scripture content.
- Every milestone must build a debug APK and pass data validation before merging.

## Current baseline audit
- Native Android Activity UI (Views), not Compose UI, despite Compose build plugins being present.
- SQLite helper currently stores curated verse rows and widget passages only.
- Current bundled data is generated in CI from an external ACF JSON source and contains 760 curated references, not the complete Bible.
- Widget uses Glance dependencies but its current implementation updates RemoteViews and rasterized text; Android TextClock remains native.
- Settings are stored in SharedPreferences.
- No reader, navigation, personal bookmarks, notes, theme engine, weather, or reading archive exists yet.

## Navigation and default entry
- HOME: dashboard with clock/date + weather combined in one panel and selected scripture below.
- SCRIPTURE: book/chapter/verse reader, full chapter context, search, previous/next chapter.
- BOOKMARKS: favorites, colored highlights, categories/collections, verse notes.
- ARCHIVE: chronological reading and annotation history, reading progress, statistics.
- SETTINGS: appearance, widget behavior, city/weather, notifications, backup/export/import.
- Default launch: HOME dashboard; remember last reader location and provide one-tap resume.

## Data architecture
Separate immutable scripture content from user-owned data.
- Scripture tables: translations, books, chapters, verses; indexed by canonical book order and reference.
- User tables: favorites, highlights, notes, collections, collection membership, reading history, reading progress, widget selection.
- Settings remain local and must not be reset by scripture database refreshes.
- Migrations must be transactional and tested against the 1.5.0 database.
- Initial 760 curated references should be seeded as a distinct curated marker/favorite source, removable from favorites without erasing their curated-origin metadata.

## Scripture text and licensing gate
Do not bundle a complete translation until its redistribution and offline-storage terms are verified. The current ACF JSON source is not assumed to be public domain. Prefer a translation with explicit compatible licensing, or a user-supplied legally obtained source for personal local import. Keep translation metadata and attribution in the database and UI.

## Delivery milestones
1. Foundation: app architecture, database schema/migrations, navigation shell, icon/adaptive icon, CI build.
2. Reader: complete licensed/imported corpus, books/chapters, full chapter reading, exact word search, resume/progress.
3. Personal scripture: favorites, highlights/colors, notes, collections, chronological archive.
4. Widget: favorite-based rotation, pinned verse, manual advance, safe excerpt, tap-through to full context; preserve native TextClock.
5. Dashboard weather: combined clock/date and weather panel; manual municipality selection, optional location, cached last-known conditions.
6. Appearance: Violet Terminal and Phosphorescent themes with previews, persistent selection, app/widget coverage.
7. Archive and portability: stats, export/import backup, share verse image, configurable notifications.
8. Hardening: accessibility, performance, offline/error states, migration tests, release APK.

## Visual system
- Violet Terminal: near-black background, violet/lavender accents, IBM Plex Mono, CRT-inspired details.
- Phosphorescent: near-black background, phosphor green accents, same layout and typography.
- App icon: Bible and cross emblem without lettering at launcher size; adaptive foreground/background layers.

## Acceptance principles
- No feature is marked complete until it is implemented, built, and tested.
- Offline reading and user data must survive app updates.
- Widget excerpts must not pretend to be the complete verse; tapping opens the full passage.
- Weather failure must never block Bible reading.
- Translation copyright and source attribution must be explicit.
