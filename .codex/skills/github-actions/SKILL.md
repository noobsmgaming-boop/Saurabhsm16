---
name: github-actions
description: Maintain GitHub Actions workflows for building, testing, and publishing the Android music player APK artifact.
---

# GitHub Actions skill

1. Inspect existing workflows before editing; preserve the current APK build and artifact name unless asked to change it.
2. Pin actions to stable major versions already used by the repository, and use least-privilege permissions.
3. Use Java 17 and the repository's actual Gradle/Android configuration.
4. Run the same Gradle task in CI that developers use locally.
5. Upload only the intended APK output; fail clearly if the file is missing.
6. Do not put signing credentials or tokens in workflow YAML. Use repository Actions secrets when signing is explicitly configured.
7. Avoid privileged triggers for untrusted pull-request code and do not expose secrets to forked PRs.
8. Report the workflow run URL, status, artifact name, and actual APK size only after checking the run/artifact.
9. Do not claim an APK is ready while a workflow is queued or running.
