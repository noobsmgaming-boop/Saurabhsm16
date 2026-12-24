---
name: code-review
description: Review Kotlin and Android changes for correctness, regressions, responsiveness, security, and maintainability.
---

# Code review skill

Review the proposed diff, not just the final file.

Check:
- Correctness, nullability, state transitions, and edge cases.
- Activity/Fragment lifecycle, resource cleanup, concurrency, and main-thread responsiveness.
- MediaPlayer/MediaSession/notification consistency and audio focus.
- Runtime permissions, exported components, intent validation, and network safety.
- Bitmap memory use, scrolling performance, and cache bounds.
- Accessibility, touch target size, contrast, and monochrome design consistency.
- Gradle dependency compatibility and CI artifact correctness.
- Secrets, logging of personal data, and unnecessary permissions.

Prioritize findings by severity. For each finding, provide file/line, impact, and a concrete fix. Do not invent findings. If no issues are found, say what was reviewed and what could not be verified.
