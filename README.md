# Cartridges

A local-first, Material You video game backlog and library tracker for Android.

## Features
- **Home discovery**: Browse Trending, Top Rated, and Most Anticipated game carousels from IGDB with pull-to-refresh.
- **Search & rich details**: Cover art, screenshots, trailers, descriptions, release dates, genres, platforms, developers, publishers, IGDB ratings, IGDB Time to Beat estimates, Related/Similar games, and best-effort ProtonDB Linux compatibility badges.
- **Metadata modes**: Zero-config default Cloudflare Worker IGDB proxy or BYOK direct IGDB v4 (Twitch Client ID/Secret encrypted at rest with AndroidKeyStore and excluded from cloud backups).
- **Personal tracking**: Backlog, Playing, Completed, On Hold, Dropped, and Wishlist statuses; half-star ratings; auto-saved personal notes; pinned favorites; personal completion hours; and optional NSFW filtering.
- **Backup & restore**: Versioned JSON backup export/import via Android's Storage Access Framework with Merge and Replace modes.

## Building
```sh
./gradlew testDebugUnitTest assembleDebug
```

## License
Cartridges is free software licensed under the **GNU General Public License v3.0 or later** (`GPL-3.0-or-later`). See [LICENSE](LICENSE) for full terms.
