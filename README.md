# RetroFeed

[日本語版 README](README.ja.md) · [Legacy viewer documentation in English](legacy-viewer/README.en.md)

RetroFeed is a read-only Android client for browsing public X/Twitter posts through the FxTwitter API. The project includes a lightweight viewer targeting Android 2.0/API 5 and a separate modern Android launcher.
The app UI supports Japanese and English and follows the device language.

> This is an independent, unofficial project. It does not log in to X, access private accounts, or support posting, liking, or reposting.
>
> **Development note:** This project was created with AI-assisted “vibe coding.” Features and documentation may contain mistakes; please verify behavior before relying on it.

## Features

### Legacy viewer (`legacy-viewer`)

- Feed assembled from selected public accounts' followings, with bounded parallel fetching and a cached feed that remains visible during refresh.
- Four bottom tabs: Home, Connections, Discover, and Account.
- Public profiles with header/avatar images, bio, counts, and locally filtered posts.
- Post details with available replies, quoted posts, and opt-in raw API data.
- Local categories for images, replies, quotes, reposts, saved posts, and hashtags found in loaded posts.
- Local bookmarks, Android share sheet, and copy-link actions.
- Optional periodic notifications for selected public accounts.
- Configurable caching and request-count display.

The feed is an approximation built from public profile timelines, not the personalized X home timeline. Global user/post search depends on FxTwitter availability; when unavailable, the viewer falls back to local data.

See [`legacy-viewer/README.md`](legacy-viewer/README.md) for API behavior, limitations, privacy notes, and legacy build instructions.

### Modern launcher (`app`)

A minimal Android launcher that opens `https://x.com/home` in the device browser. It requires Android 6.0/API 23 or later.

## Build

### Legacy viewer

The legacy module is intentionally separate from the root Gradle project. It targets `minSdkVersion 5` and uses Java 7-compatible source with Android Gradle Plugin 3.0.0, Gradle 4.1, JDK 8, Android SDK Platform 26, and Build Tools 26.0.2.

The local JDK, Gradle distribution, Android SDK, and downloaded archives are not tracked in Git. To build, install those tools under `tools\` as described in [`legacy-viewer/README.md`](legacy-viewer/README.md), then run:

```powershell
.\build-legacy.ps1
```

The APK is written to `legacy-viewer\build\outputs\apk\debug\`.

### Modern launcher

Use Android Studio or an installed Gradle 8.9+ with JDK 17, Android SDK Platform 35, and Android Gradle Plugin 8.7.3:

```powershell
gradle assembleDebug
```

## Privacy and safety

- No X password, cookie, or authentication token is requested or stored.
- API requests and image downloads use HTTPS with normal certificate verification.
- API and image requests identify the client with a project-specific `User-Agent` containing the repository URL.
- The app only displays information returned by public endpoints; service behavior and availability may change.
- Android 2.x is unsupported and should only be used for low-risk browsing.
- Local UI reference screenshots, build output, SDK/JDK installations, and archives are excluded from version control.

## FxTwitter attribution and licensing

RetroFeed is an independent client that sends requests to the public FxTwitter API operated by the FxEmbed project. FxTwitter/FxEmbed is not affiliated with or endorsed by X Corp. The FxEmbed source repository is published under the MIT License; that license applies to its source code, **not** to the hosted API, its availability, or data returned by it. RetroFeed does not include or redistribute FxEmbed source code. API terms, rate limits, and availability are controlled by the service; see the [FxTwitter API documentation](https://docs.fxembed.com/api/twitter/) and [FxEmbed repository/license](https://github.com/FxEmbed/FxEmbed).

The RetroFeed repository does not currently grant a separate license for its own source code.

## Background

[`REUSE_ANALYSIS.md`](REUSE_ANALYSIS.md) documents the initial research into the referenced TweetEnabler-plus project and the design decisions for a separate public-data viewer. No TweetEnabler-plus or Twitter application code/assets are included.
