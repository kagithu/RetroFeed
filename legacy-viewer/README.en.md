# RetroFeed Legacy Viewer (Android 2.x)

RetroFeed is a read-only viewer for public FxTwitter data, targeting Android 2.0/API 5 and later. The setup wizard lets you choose public accounts and which of their following accounts appear in Home. Up to eight source accounts can be configured.
The interface supports Japanese and English and follows the device language.

The Home feed fetches selected following timelines in parallel (up to four simultaneous requests), sorts by recency or a simple sum of likes/reposts/replies, and caps a refresh at 100 followed accounts. Per-account fetch sizes are configurable as 3, 5, or 10 posts. The latest feed is cached locally and stays visible during refresh or request failures. This is an approximation from public timelines, not the personalized X home timeline or X ranking.

The four tabs are Home, Connections, Discover, and Account. Discover locally classifies loaded posts as media, replies, quotes, reposts, or saved posts, and counts hashtags from loaded posts. Cards provide read-only detail, share-sheet, local bookmark, and copy-link actions. Profile pages show available public profile information and posts. Post details show available replies and quoted posts, and raw API JSON is hidden until requested.

Optional home auto-sync runs only while the app is open, at Off/15/30/60 minute intervals. In-memory post/reply caches can be set to 0/5/15/30 minutes. The usage counter records this app's daily requests on-device; its 100-request bar is only a visual guide, not an official FxTwitter quota. Monitored public accounts can be checked at Off/15/30/60 minute intervals and may trigger notifications. Background checks can use battery and data, and delivery may be delayed by the OS.

## Search limitations

Exact usernames can be opened through the profile endpoint. Global user and post search depend on the FxTwitter API. When unavailable, the app falls back to locally saved following accounts or loaded home posts; it cannot guarantee global X search results.

- [FxTwitter user search API](https://docs.fxembed.com/api/twitter/operations/2searchusers/)
- [FxTwitter post search API](https://docs.fxembed.com/api/twitter/operations/2search/)

## Attribution, license, and privacy

RetroFeed independently consumes the public FxTwitter API operated by FxEmbed. FxTwitter/FxEmbed is not affiliated with or endorsed by X Corp. The [FxEmbed repository](https://github.com/FxEmbed/FxEmbed) is MIT-licensed, but that license covers its source code only; it does not license the hosted API, its uptime, or API response data. RetroFeed does not bundle or redistribute FxEmbed source code. Refer to the [API documentation](https://docs.fxembed.com/api/twitter/) for service details.

Requests send the device's network information and the public account names or search terms queried. API and image requests identify as `RetroFeed/0.2` and include this repository URL in the `User-Agent`. No X login credentials are used. Monitored accounts, last-seen post IDs, and daily request counts are stored locally. API and image requests use HTTPS with certificate validation enabled.

This is an unofficial hobby project built with AI-assisted “vibe coding”; behavior and documentation may contain errors. The app does not extract or bundle assets, code, fonts, or logos from the official Twitter/X APK. Android 2.x is end-of-life; use only for low-risk browsing of public information.

## Build

The legacy viewer is separate from the root Android project. It uses Android Gradle Plugin 3.0.0, Gradle 4.1, JDK 8, Android SDK Platform 26, and Build Tools 26.0.2, targeting `minSdkVersion 5`, `targetSdkVersion 10`, and Java 7-compatible source.

Download the official Eclipse Temurin 8 JDK, Gradle 4.1 binary, and Android SDK Tools r25.2.5 for Windows archives into `tools\archives` using these filenames:

- `OpenJDK8U-jdk_x64_windows_hotspot.zip`
- `gradle-4.1-bin.zip`
- `android-sdk-tools-r25.2.5-windows.zip`

Run `tools\prepare-legacy-build.ps1`, then use the included SDK Manager to install `platforms;android-26` and `build-tools;26.0.2`. From the project root, run:

```powershell
.\build-legacy.ps1
```

The APK is written under `legacy-viewer\build\outputs\apk`. The local toolchain and archives are excluded from Git because of their size and distribution terms.
