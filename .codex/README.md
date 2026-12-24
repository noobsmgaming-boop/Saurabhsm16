# Codex project setup

This repository includes project-level agent guidance in `/AGENTS.md` and reusable Agent Skills under `.codex/skills/`.

Codex-compatible tools can discover skills by reading each skill's `SKILL.md`. Skills are instructions, not executable plugins; they do not grant credentials or automatically run tools.

## Available skills
- `android-kotlin`: safe Android/Kotlin implementation and lifecycle practices.
- `bug-triage`: reproduce, diagnose, and fix app bugs systematically.
- `code-review`: review changes for correctness, regressions, and Android risks.
- `github-actions`: maintain CI and APK artifact workflows.

Use the relevant skill for each task, and follow the repository's root `AGENTS.md`.
