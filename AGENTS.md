# Agent instructions — Saurabh Music Player

## Project identity
This repository contains a native Android music player written primarily in Kotlin with Android Views. The main activity is currently `app/src/main/java/com/saurabh/musicplayer/MainActivity.kt`.

## Non-negotiable rules
- Preserve the existing app identity and working features. Do not replace the project with a demo, template, Compose rewrite, or unrelated app.
- Keep the visual direction monochrome: black, white, and restrained greys. Do not reintroduce Avengers, superhero, or unrelated branding.
- Before editing, inspect the relevant source, manifest, Gradle files, resources, and current GitHub Actions workflow.
- Make the smallest coherent change that solves the requested problem. Avoid broad rewrites of the large MainActivity.
- Do not remove existing features or user data/preferences without explicit approval.
- Never hardcode API keys, passwords, signing keys, tokens, or private credentials. Use GitHub Actions secrets for sensitive CI values.
- Do not claim a build, test, playback path, or feature works unless it has actually been verified.
- Treat online audio URLs as untrusted and fallible. Do not claim every directory stream is licensed or guaranteed to work.
- Respect Android lifecycle, runtime permissions, audio focus, MediaSession, notification permission, and background execution restrictions.
- Keep network and disk work off the main thread. Avoid decoding full-size album art on the UI thread; use bounded decoding and caching.
- Handle null metadata, missing artwork, unsupported codecs, broken streams, and permission denial gracefully.

## Build and validation
- Use Java 17 and the repository's configured Android Gradle Plugin / Gradle versions.
- Primary build command: `gradle --no-daemon assembleDebug`.
- Run available unit tests when relevant: `gradle --no-daemon test`.
- Inspect the final diff and ensure no generated build outputs, local machine files, or secrets are committed.
- If a build cannot be run in the environment, say so clearly and rely on CI rather than implying success.

## Change workflow
1. Read the current implementation and identify the exact affected code.
2. State assumptions in the PR/commit description when requirements are ambiguous.
3. Implement and validate the smallest safe change.
4. Review the diff for regressions, lifecycle leaks, main-thread work, permissions, and accessibility.
5. Update documentation when behavior or setup changes.
6. Summarize files changed, tests actually run, and remaining limitations.

## User experience
- Keep controls touch-friendly and responsive on mid-range Android phones.
- Provide loading, empty, error, and permission-denied states.
- Preserve accessible labels and adequate contrast.
- Avoid adding dependencies unless they provide clear value and are compatible with the current SDK.
