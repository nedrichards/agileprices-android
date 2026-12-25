# Android project guidance

## Working in this repository

- Read the relevant code, tests, and documentation before changing behavior. Keep changes focused and preserve unrelated work.
- This is one Android application with `phone` and `wear` product flavors. Shared code lives under `app/src/main`; use `app/src/phone` or `app/src/wear` for platform-specific manifests and behavior. Check both variants when changing shared code.
- The UI uses Jetpack Compose and Material 3. Follow existing state, navigation, accessibility, and adaptive layout patterns. Phone layouts must work in compact and expanded/resizable windows; Wear layouts must suit round screens.
- Keep pricing calculations deterministic and unit-explicit. Prices are represented as pence per kWh; handle half-hour tariff periods and UK daylight-saving transitions deliberately.
- Request sensitive Android permissions only in response to the relevant user action. Keep manual setup usable when an optional permission is declined, and avoid putting personal data or credentials in fixtures, logs, or CI artifacts.
- Keep dependency versions in `gradle/libs.versions.toml`. Preserve dependency caching, dependency submission, security scanning, and the existing least-privilege workflow permissions. Pin GitHub Actions to immutable revisions and retain bounded jobs and cancellation of obsolete runs.
- Keep phone and Wear unit tests and lint checks. Add or update focused tests for changed behavior, and use installed emulator journeys for UI behavior when practical. Report clearly which checks were run and any that could not run.
- Do not commit credentials, keystores, local signing configuration, generated build output, or machine-specific paths. Release signing and versioning follow `release-verification/signing-and-versioning.md`.
- Before changing a workflow artifact's name, path, or upload conditions, find and check every `actions/download-artifact` consumer.

## Useful checks

Use the project wrapper and, when needed, the project-local Gradle cache:

```sh
env GRADLE_USER_HOME="$PWD/.gradle-local" ./gradlew testPhoneDebugUnitTest testWearDebugUnitTest lintPhoneDebug lintWearDebug lintPhoneRelease lintWearRelease assembleDebug assembleRelease
```

For installed phone and Wear UI journeys, the hosted workflow is `.github/workflows/journeys.yml`; local journey helpers are under `scripts/ci/`. Validate workflow edits with `bash scripts/ci/actionlint.sh`.

## CI artifact storage policy

- All uploaded artifacts must have an explicit retention-days setting where supported.
- Temporary inter-job artifacts: 1 day.
- Android debug APKs: 2 days; upload on main, tags and manual runs, or when required by downstream tests.
- Development Flatpak bundles: 3 days.
- Release-build APKs: 1 day, unless required for distribution or downstream jobs.
- Test, lint and verification reports: 14 days.
- UI journey reports and screenshots: 7 days.
- Distributable builds belong in GitHub Releases.
- Preserve security scanning, dependency submission, dependency caching and test coverage.
- Before changing artifact upload conditions, verify all downstream download-artifact consumers.
- Do not increase artifact retention without a documented reason.
