<p align="center">
  <img src="fastlane/metadata/android/en-US/images/featureGraphic.png" alt="Cartridges banner" width="100%" />
</p>

<p align="center">
  An offline-first Android app for tracking your video game library and backlog.
</p>

<p align="center">
  <a href="https://f-droid.org/packages/io.github.astridstarr.cartridges/">
    <img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="75" />
  </a>
  <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/AstridStarr/Cartridges">
    <img src="assets/badges/obtainium.png" alt="Get it on Obtainium" height="75" />
  </a>
  <a href="https://github.com/AstridStarr/Cartridges/releases/latest">
    <img src="assets/badges/github.png" alt="Get it on GitHub" height="75" />
  </a>
</p>

## Screenshots

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" alt="Home screen" width="18%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" alt="Search and filters" width="18%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" alt="Game details" width="18%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" alt="Library" width="18%" />
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5.png" alt="Settings" width="18%" />
</p>

## What it does

- Browse trending, top-rated, and upcoming games from IGDB.
- Search by title and filter by platform, genre, release year, or rating.
- View cover art, fullscreen screenshots, trailers, time-to-beat estimates, DLCs, series entries, and ProtonDB ratings for Steam games.
- Track games as Backlog, Playing, Completed, On Hold, Dropped, or Wishlist.
- Add half-star ratings, personal notes, completion times, and pinned favorites.
- Export and restore your library as a JSON file.
- Hide adult games by default, with a toggle in Settings.

Everything stays on your device. There are no accounts, ads, or trackers.

## Game data

Cartridges pulls game info from IGDB. You can pick how it connects in Settings:

- Default proxy: works out of the box using the hosted Cartridges server.
- Custom proxy: point the app at your own self-hosted copy of [cartridges-igdb-proxy](https://github.com/AstridStarr/cartridges-igdb-proxy).
- Direct IGDB: use your own Twitch API keys, saved encrypted on your device.

## Building

Requires JDK 21 and the Android SDK matching `compileSdk` in `app/build.gradle.kts`.

    ./gradlew testDebugUnitTest assembleDebug

## Contributing

Bug reports, pull requests, and translations are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md) for setup notes and how to add a new language.

## License

Licensed under [GPL-3.0-or-later](LICENSE).
