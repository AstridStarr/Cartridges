# Contributing to Cartridges

Thanks for your interest in contributing to Cartridges!

## Ways to Contribute

- **Report bugs** or **suggest features** using the GitHub issue templates.
- **Translate the app** by copying `app/src/main/res/values/strings.xml` to `app/src/main/res/values-<lang>/strings.xml` and opening a pull request (Hosted Weblate will be added once the project meets the 3-month eligibility requirement).
- **Submit pull requests** for bug fixes, UI polish, or agreed-upon features.

## Local Development Setup

### Requirements

- Android Studio (latest stable) or Gradle CLI with **JDK 21**
- Android SDK matching `compileSdk` in `app/build.gradle.kts`

### Build & Test

    ./gradlew testDebugUnitTest assembleDebug

### Metadata Provider During Development

- **Default Proxy** works out of the box with no API keys required.
- To test **Direct IGDB (BYOK)** mode, enter your own Twitch Client ID and Client Secret in **Settings → Metadata provider** (stored locally on-device only).

## Guidelines

- **License header:** Include `// SPDX-License-Identifier: GPL-3.0-or-later` at the top of every new Kotlin source file.
- **Localization:** Put all user-facing text in `app/src/main/res/values/strings.xml` rather than hardcoding strings in Compose UI. Keep brand/technical terms (`Cartridges`, `IGDB`, `ProtonDB`, `Twitch`, `BYOK`, `JSON`) untranslated and preserve format placeholders like `%1$s` and `%1$d`.
- **Schema changes:** Any Room entity change must include an explicit migration and an exported schema JSON under `app/schemas/`.
- **Keep PRs focused:** One logical change per pull request, with unit tests for ViewModel, repository, or data-layer changes.

## License

By contributing to Cartridges, you agree that your contributions will be licensed under the **GNU General Public License v3.0 or later (GPL-3.0-or-later)**.
