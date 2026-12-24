---
name: bug-triage
description: Reproduce and diagnose crashes, freezes, broken touch interactions, playback failures, and build errors in the Android music player.
---

# Bug triage skill

## Required process
1. Capture the exact symptom, device/Android version, reproduction steps, and relevant log or build output.
2. Find the owning code path before changing anything. Search callers as well as the failing method.
3. Classify the failure: build/configuration, crash, ANR/freeze, lifecycle, permission, network/stream, media codec, or UI interaction.
4. Identify a root cause supported by code or logs; distinguish confirmed facts from hypotheses.
5. Implement the narrowest fix and add defensive handling for the same failure class.
6. Run the most relevant test/build. Inspect CI logs if local build tools are unavailable.
7. Report root cause, changed files, verification, and anything still unverified.

## Android-specific checks
- Main-thread disk/network/bitmap work and long synchronous loops.
- Stale Activity references, callbacks after destruction, and unreleased MediaPlayer instances.
- View overlays intercepting touches, disabled controls, and nested scrolling conflicts.
- Missing runtime permissions and null MediaStore columns.
- Broken URLs, redirects, MIME types, prepareAsync/error callbacks, and unsupported codecs.
- GitHub Actions Gradle/JDK/SDK setup and artifact path mismatches.

Never guess that a ZIP extraction error is an APK build failure; establish whether download, extraction, or installation failed.
