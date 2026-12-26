# TweetEnabler-plus: design overview and Android reuse boundaries

Reference: [TweetEnabler-plus](https://github.com/shima0625/TweetEnabler-plus)

## How it works

TweetEnabler-plus does not recreate the old Twitter app UI. It is an iOS jailbreak tweak that intercepts the app's networking and adapts requests/responses to keep older app versions working. At a high level:

1. Hook the target app's networking through iOS Substrate.
2. Classify requests and adjust supported destinations or request formats.
3. Fetch current-service responses and transform them into structures understood by the legacy app.
4. Return the result through the original completion path; apply UI compatibility fixes separately where needed.

The upstream README targets Twitter 7.29.1 and 5.0.3. `src/TETransportNative.m` handles transport hooks and routing, `src/standalone/` contains request planning and legacy response conversion, and `src/legacy5/` contains version-specific behavior. `docs/PRIVATE-API.md` and `docs/REMAINING.md` document feature compatibility and testing status.

## Reusable ideas

| Idea | Possible Android use | Constraint |
|---|---|---|
| Separate networking into classify → fetch → transform → display | Organize a compatibility layer | Does not imply copying iOS code or using the same private APIs |
| Normalize posts, users, and timelines into shared internal models | Share data handling across Home, post details, and profiles | Must follow API access rights and available response data |
| Handle pagination, deduplication, nulls, and missing fields | Load longer timelines reliably | Requires understanding the legacy client's display contract |
| Keep feature fixtures and device-test records | Regression-test response transformation | Use authorized API responses or synthetic fixtures |
| Introduce features incrementally | Start with Home, posts, and profiles | Posting, DMs, and search can remain out of scope |

These are primarily design ideas. Before copying upstream code, review its GPLv3 license and all third-party copyright and license notices. This repository does not include TweetEnabler-plus source code.

## What cannot be reused directly

| Upstream component | Android limitation |
|---|---|
| Objective-C runtime, Cydia Substrate, and iOS `NSURLSession` hooks | Android has a different process and networking stack; iOS dylibs and Theos artifacts are not usable |
| iOS app classes, JSON models, and UI patches | Android Twitter 3.5.0 request formats and display models would need independent analysis |
| Current X private APIs and client identifiers | They can change, and official API access or contractual rights are not guaranteed |
| Bridging a legacy app's authenticated session to the current service | Requires handling account credentials; this project does not rely on auth bypass or token collection |
| iOS-specific headers, compression, and transport compatibility | Different from Android 2.2.1 TLS issues; a TLS proxy does not transform HTTP/JSON semantics or UI models |

## Assessment of the initial three features

- Home, post display, and profiles are a much smaller scope than a complete app port.
- Running the existing Android 3.5.0 app would still require a separate response adapter for its expected legacy format; neither the iOS implementation nor a TLS proxy provides that by itself.
- An independent viewer using public data avoids handling X credentials, but is not the same as reusing the legacy app UI and remains dependent on API availability and terms.
- The modern `TwitterFixer` launcher has `minSdk 23` and cannot run on Android 2.2.1/API 8. Android 2.x requires a separate app design.

## Upstream references

- `README.md`: supported OS/app versions, build, license
- `docs/PRIVATE-API.md`: feature-level networking notes
- `docs/REMAINING.md`: device-testing status and known gaps
- `src/TETransportNative.m`: iOS networking hooks and routing
- `src/standalone/LegacyProtocol.h`, `LegacyResponse.h`, `TimelineResponse.h`: request planning and legacy response conversion
- `src/legacy5/T5Direct.h`: timeline conversion for version 5.0.3
