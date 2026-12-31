<p align="center">
  <img src="fastlane/metadata/android/en-US/images/featureGraphic.png" alt="Cartridges banner" width="100%" />
</p>

<p align="center">
  <a href="https://github.com/AstridStarr/Cartridges/actions/workflows/ci.yml">
    <img src="https://github.com/AstridStarr/Cartridges/actions/workflows/ci.yml/badge.svg" alt="Android CI" />
  </a>
  <a href="https://github.com/AstridStarr/Cartridges/releases">
    <img src="https://img.shields.io/github/v/release/AstridStarr/Cartridges?label=release" alt="Latest Release" />
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/license-GPL--3.0--or--later-blue.svg" alt="License: GPL-3.0-or-later" />
  </a>
</p>

<p align="center">
  A local-first, Material You video game library and backlog tracker for Android.
</p>

## Screenshots

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" alt="Home screen" width="18%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" alt="Search and filters" width="18%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" alt="Game details" width="18%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" alt="Library" width="18%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" alt="Settings" width="18%" />
</p>

## Features

- **Home discovery & browsing**: Trending, Top Rated, and Most Anticipated IGDB carousels with pull-to-refresh and full paginated **See all** views.
- **Search & filters**: Main-game search with Relevant, Popular, and Newest sorting plus filters for platforms, genres, release years, and minimum IGDB rating.
- **Rich game details**: Cover art, fullscreen swipeable screenshots, trailers, descriptions, clickable genre/platform/developer/publisher tags, IGDB ratings, Time to Beat estimates, split **DLCs & Expansions** vs. **Games in This Series** carousels, Similar Games, and best-effort **ProtonDB** Linux compatibility badges.
- **Personal library tracking**: Backlog, Playing, Completed, On Hold, Dropped, and Wishlist statuses; configurable default add status (or ask each time); half-star ratings; auto-saved notes; pinned favorites; personal completion hours; share sheet; optional haptics; and NSFW toggle (off by default).
- **Backup & restore**: Versioned JSON export/import via Android's Storage Access Framework with **Merge** and **Replace** modes.
- **Private & offline-first**: Stored locally in Room on your device. No ads, no trackers, no analytics, and no proprietary Play Services.

## Metadata Providers

Configure how Cartridges fetches IGDB metadata in **Settings → Metadata provider**:

1. **Default Proxy** *(zero-config)*: Uses the hosted Cartridges Cloudflare Worker out of the box.
2. **Custom Proxy** *(self-hosted)*: Deploy your own instance of [cartridges-igdb-proxy](https://github.com/AstridStarr/cartridges-igdb-proxy) on Cloudflare Workers and paste its `https://` URL in Settings—no app rebuild required.
3. **Direct IGDB (BYOK)**: Enter your own Twitch Client ID and Client Secret to talk directly to IGDB v4 (encrypted at rest via AndroidKeyStore and excluded from cloud backups).

## Installation

- **GitHub Releases**: Download the latest APK from the [Releases](https://github.com/AstridStarr/Cartridges/releases) page (also works with [Obtainium](https://github.com/ImranR98/Obtainium) by tracking this repository).
- **F-Droid**: Configured with Fastlane metadata and reproducible builds (`dependenciesInfo` disabled).

## Building from Source

Requires **JDK 21** and the Android SDK matching `compileSdk` in `app/build.gradle.kts`:

    ./gradlew testDebugUnitTest assembleDebug

## Contributing & Translations

Bug reports, pull requests, and translations are welcome—see [CONTRIBUTING.md](CONTRIBUTING.md) for guidelines and how to submit new language files under `app/src/main/res/values-<lang>/strings.xml`.

## License

Cartridges is free software licensed under the **GNU General Public License v3.0 or later (`GPL-3.0-or-later`)**. See [LICENSE](LICENSE) for full terms.
