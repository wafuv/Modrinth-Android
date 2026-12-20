# Modrinth Client for Android

An unofficial Modrinth client with a native Kotlin and Jetpack Compose interface. It runs on Android 8.0 and later and defaults to the dark theme.

## Installation

Download the signed APK from [GitHub Releases](https://github.com/wafuv/Modrinth-Android/releases). For an installation over ADB, run `adb install -r` with the path to the downloaded APK.

## Building

Open the project root in Android Studio with Android 17 (API 37) support. Install SDK Platform 37 and Build Tools 36.0.0. Use JDK 17 or 21. If your SDK is in a custom location, set it in Android Studio or through `ANDROID_HOME`.

Run these commands from PowerShell.

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest :app:lintDebug
.\gradlew.bat :app:connectedDebugAndroidTest
```

On macOS and Linux, use `./gradlew`. Connect a device with ADB enabled or start an emulator to run `connectedDebugAndroidTest`. Use `:app:assembleDebugAndroidTest` to build the instrumentation APK without a device.

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. To produce an optimized release candidate, run `:app:assembleRelease`. The release variant enables R8 and resource shrinking. To sign an APK in Android Studio, use **Build → Generate Signed App Bundle or APK** with your release keystore.

## Localization

English is the default language in `app/src/main/res/values`. The app follows the system language and falls back to English for languages it does not include. It is translated into Russian, Ukrainian, Polish, Czech, German, French, Spanish, Italian, Brazilian Portuguese, Turkish, Japanese, Korean, Simplified Chinese (`zh-rCN`) and Traditional Chinese (`zh-rTW`).

Read interface text from string resources using `stringResource` or `pluralStringResource`. Use numbered arguments such as `%1$s` and `%1$d`. To report an error without a `Context`, throw `UiError(R.string.name, args…)` so the UI can resolve the message in the current language. `LocalizationResourcesTest` checks resource keys, format arguments and the plural categories for each language. Navigation tests get their expected labels from the resources.

## GitHub Actions

**Android CI** builds the debug APK, runs lint and JVM tests, and runs instrumented tests on Android 15. The APK and reports are available as workflow artifacts. Enable **Build and verify the optimized release APK** when running the workflow manually to build a release candidate and check that it launches on the emulator. Public releases use a separate signing key kept outside the repository.

## Project structure

- `data` contains the Modrinth client, Retrofit, the Room cache, DataStore, encrypted PAT storage and RSS support.
- `domain` contains catalog models, search facets, Paging 3, deep link routing and the `.mrpack` parser.
- `ui` contains the Compose screens, navigation, ViewModels and forms.
- `di` contains Hilt dependency bindings.
- `work` contains WorkManager jobs for downloads, version uploads, notifications, update tracking and the widget.
- `app/src/test` and `app/src/androidTest` contain JVM and instrumented tests.

The application packages are under `app/src/main/java/com/wafuv/modrinth`.

## Features

- Search across six project types with sorting, filters, saved presets, search history, pagination and caching. The gallery filter runs on the device.
- Browse projects, zoom into gallery images, compare versions and read changelogs. Explore profiles, collections and organizations. Descriptions render Markdown with tables, task lists, strikethrough, automatic links, syntax highlighting for bundled languages, inline images and GIFs. YouTube and Discord embeds open as links.
- Bookmark projects without an account. Download files and required dependencies with SHA-1 and SHA-512 verification, pause or resume downloads, and export through the Android file picker. Identify a file by its hash or import a `.mrpack` index to download its files.
- Sign in with a Modrinth personal access token (PAT) to follow projects, manage collections and notifications, and edit your profile. Include `USER_READ` when creating the token. Each additional operation requires its corresponding permission.
- Manage projects, versions, teams and organizations from the creator dashboard. View downloads, views and revenue over a selected period, export CSV, and check balances and payout history.
- Use the trending projects widget, track compatible updates and read the official RSS feed. The app supports light, dark, AMOLED and Material You themes.

## API and integration limits

| Feature | Behavior |
| --- | --- |
| Registration, email and password, sign-in providers, 2FA, password or email changes, sessions, authorized apps and PAT management | The corresponding Modrinth settings open in Custom Tabs. The app uses a personal access token created through the browser. |
| OAuth2 sign-in | Exchanging an authorization code requires a registered client secret and a server integration. This build supports PAT sign-in. |
| Account deletion and OAuth application management | Available through the website settings. Account operations that require a Modrinth session need to be completed there. |
| Modrinth+ and hosting | Opens the Modrinth+ and Modrinth Hosting pages. Subscription and server status are available on the website. |
| Payouts | The dashboard shows balances and payout history. Setup, forms and withdrawals open on the website. |
| `modrinth.com` links | The app handles supported URLs. Android requires the domain owner to verify the association with the APK signing certificate before automatically routing links to the app. You can also enable supported links in Android settings when your device offers that option. |
| Collections, organizations, analytics and payouts | These features use v3 routes from the official Modrinth server source. Their contracts can change independently of the published v2 specification. |
| Modpack import | Imports the `.mrpack` index and downloads its files to the library. It leaves Minecraft installation and the modpack's override directories to a compatible launcher. |

[Modrinth API](https://docs.modrinth.com/api/) · [Modrinth OAuth guide](https://docs.modrinth.com/guide/oauth/) · [Modrinth v3 server source](https://github.com/modrinth/code/tree/main/apps/labrinth/src/routes/v3) · [Modrinth RSS feed](https://modrinth.com/news/feed/rss.xml) · [Android SDK and AGP requirements](https://developer.android.com/build/releases/about-agp#api-level-support)

## Possible improvements

- Add a server-side OAuth code exchange and a verified domain for app links.
- Add native YouTube playback, loader and category icons, and layouts tailored to foldable hinges.
- Support monthly analytics, additional analytics breakdowns, richer dependency and license editors, and a widget for followed project updates.
- Expand the project creation form beyond the `mod` and `modpack` options exposed by v2. The catalog already covers all six project types.
- Share filter presets through links. Presets currently live on the device.
- Detect Wi-Fi explicitly. The current WorkManager constraint uses Android's unmetered network flag.
- Exercise authenticated write operations end to end using a dedicated Modrinth account and a token with the required permissions.
