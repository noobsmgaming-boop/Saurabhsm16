---
name: android-kotlin
description: Implement and maintain this native Kotlin Android music player safely, including playback, media sessions, permissions, artwork, UI, and lifecycle.
---

# Android Kotlin skill

1. Read `AGENTS.md`, then inspect the exact Activity, receiver, service, manifest, resource, and Gradle files involved.
2. Preserve the current native Android Views architecture unless the user explicitly requests an architectural migration.
3. Keep UI work on the main thread and move I/O, network requests, MediaStore queries, and artwork decoding off it.
4. Tie callbacks, executors, players, receivers, and observers to a clear lifecycle; cancel or release them when no longer needed.
5. For playback changes, consider audio focus, noisy-route events, MediaSession state, notification controls, seek state, and interruption recovery.
6. For Android 13+, handle notification permission; for media access, respect the SDK-specific media permissions and denial paths.
7. Use bounded bitmap decoding and caching for artwork. Never repeatedly decode large album art while binding scrolling rows.
8. Handle null/empty media metadata and player preparation/error callbacks.
9. Keep touch targets usable, provide content descriptions, and maintain the black/white/grey visual theme.
10. Add or update tests where practical; run the debug build and report the exact result.
