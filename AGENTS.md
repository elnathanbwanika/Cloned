# Project notes

## Build
- Native Android app (Kotlin + Compose), module `app/` at repo root (not `android/app/`). No Capacitor/Cordova/RN wrapper.
- AGP 8.5.2, Gradle wrapper 8.9, Kotlin 2.0.21, compileSdk 36 / targetSdk 34 / minSdk 24, applicationId `com.linkstreamz.app`.
- Requires JDK 17+ (AGP 8.x). Release build command: `./gradlew assembleRelease --no-daemon`.
- JDK 25 is TOO NEW (Gradle 8.9/AGP 8.5.2 fail with `What went wrong: 25.0.4.1`). CI pins 17 via setup-java; don't install a local JDK in the mobile sandbox (see below).
- APK lands at `app/build/outputs/apk/release/`.
- **Mobile sandbox (4 GB phone): never run Gradle, tests or JDK/toolchain installs locally.** The agent only writes code/tests and updates notes; the user pushes to GitHub Actions, which builds and signs the release APK with secrets. CI is the only verification path.

## Mandatory update progress
- `AppUpdateDownloadRepository` is the single process-wide `StateFlow` for the update download (`Idle`/`Connecting`/`Downloading`/`Completed`/`Failed` + bytes, nullable total, speed, ETA). `AppUpdateDownloader` is the only writer; popup and notification only observe. State survives rotation/recreation/background-return because the flow replays.
- Engine publishes every 250 ms from the **sum of all segment counters** (not the stale post-download aggregate) with a ~3 s moving speed average; `AppUpdateNotificationService` observes the same state and posts at most once per second. The old bug was `downloadSegmented()` incrementing `SegmentState.done` while `publish()` read a separate `downloaded` AtomicLong that was only set at the end.
- Completion hand-off lives in `AppUpdateCompletionController`: foreground launches the system installer immediately; background leaves only the "Tap to install" notification. A handled-file marker prevents duplicate launches after recomposition.

## Compose images
- Never load `R.mipmap.ic_launcher` with `painterResource`: on API 26+ it resolves to `mipmap-anydpi-v26/ic_launcher.xml`, an adaptive icon, and Compose throws `IllegalArgumentException: Only VectorDrawables and rasterized asset types are supported`. Use the `AppLogoMark` composable for the brand mark; `painterResource` is only safe for vector or PNG/JPG/WEBP drawables.

## Highlight footer
- `Highlight.playedAt`/`season` are raw optional strings from `content.json`; `HighlightFooterFormatter` (EAT, UTC+3) parses them tolerantly and formats `date · relative · Season x`. Never throw on bad dates — return no footer instead.
- `minSdk` is 24 and core-library desugaring IS enabled (`desugar_jdk_libs_nio`), so `java.time` is safe app-wide. `HighlightFooter` still uses `java.util.Calendar`/`SimpleDateFormat`; either is fine.
- `CardFooterText` in `Cards.kt` is the single footer style shared by Upcoming and Highlight cards. `rememberServerNow()` refreshes on ON_RESUME and at EAT midnight.

## Mobile-data warning
- `DownloadConditions.isMetered()` must never warn on Wi-Fi. The transport is authoritative (`NetworkMetering.isMobileData`): only `TRANSPORT_CELLULAR` is mobile data. Do NOT go back to checking `NET_CAPABILITY_NOT_METERED` alone — that flag is also absent for VPN tunnels and for Wi-Fi marked metered (hotspot/captive portal/user toggle), which caused false "You are on mobile data" warnings on Wi-Fi.
- When the active network is a VPN, `DownloadConditions` scans `ConnectivityManager.getAllNetworks()` for the best non-VPN internet network (Wi-Fi/Ethernet preferred). Do NOT use `NetworkCapabilities.getUnderlyingNetworks()` — it is a hidden `@SystemApi` and fails CI with `Unresolved reference 'underlyingNetworks'`.

## Direct bucket files
- Admin-console URLs are passed through unchanged. `DirectFileUrls.exact()` validates with OkHttp but returns the original string, so `%20`, `%5B`, `%5D` and parentheses are never decoded or double-encoded. `DownloadService` uses it for probe, segment and single-stream requests.
- OkHttp `HttpUrl` exposes `scheme` (not `protocol`) and a nullable `fragment`; use `parsed.scheme` and `parsed.fragment.isNullOrEmpty()` in URL helpers.
- `DirectFileUrls.exact()` is STRICT and only for download requests. Playback must use `DirectFileUrls.forPlayback()`, which returns the source unchanged: downloaded movies arrive as local `file://` / `content://` URIs and validating them as HTTP crashes with `IllegalArgumentException: Invalid HTTP(S) URL`.
- Playback uses `DefaultMediaSourceFactory` for ALL modes (muxed/split/audio-only). It auto-detects HLS/DASH and falls back to progressive for direct files (`.mp4`/`.mkv`/extension-less/octet-stream). Do NOT force `ProgressiveMediaSource` for every source — that broke ordinary HLS streams. Seeking relies on the server's HTTP Range support.
- `PlayerEngine.loadStream`'s first parameter is named `server` (a `StreamServer`), plus an optional `cacheKey`; call it with named arguments (`server = stream, cacheKey = ...`). `stream = ...` fails to compile.
- Every player error goes through `triggerFallback` (retry current server → next server → themed error card). Never short-circuit on codec/container errors by setting `allServersFailed`; that abandons streams that could have played on another server.
- `PlaybackErrorMessage` maps Media3 error codes to short, URL-free themed messages for the existing player error overlay + Retry button. Never put raw exception messages or URLs into player errors.

## In-app messages
- Popups stay blocked until `InAppMessageContentGate.isReady()` is true: welcome animation gone and all three feeds (events, movies/series, channels) out of `Loading`. `Error` counts as settled so offline users still see cached messages.
- Do not call `messageController.onAppStart()` on composition; it used to show cached messages before content loaded. `setBlocked(false)` opens the gate and runs `check()` once everything is ready.
- Message-dialog buttons use the shared standard `AppButton` size (40dp) end-aligned in a Row, matching the other dialogs. Do not use full-width `large = true` buttons here; they overflowed small screens.

## Installing the APK
- Deliver builds through the GitHub Actions artifact ZIP (`app-release-<version>`). Download the ZIP from the successful run, extract `app-release-*.apk`, and install that extracted APK.
- Do not install the ZIP itself. Do not use old `latest` release assets — release publishing was removed; the Actions artifact is the delivery channel.
- If an older build is already installed with a different signing key, uninstall it first — Android rejects an update with a different signature and reports it as an invalid package.
- CI verifies every APK with `aapt2 dump badging` + package/version assertions, `zipalign -c -P 16` (warning) and `apksigner verify --verbose`.

## CI (GitHub Actions)
- Workflow: `.github/workflows/build-apk.yml` (builds a **signed release** APK, uploads the artifact ZIP + failure reports, commits the version bump). No GitHub Release publishing — the Actions artifact ZIP is the delivery channel.
- Do not reintroduce release publishing or stable-URL assets. Two attempts broke successful builds at the publish step while the APK itself was valid; the working flow is artifact ZIP → extract APK → install.
- **Versioning:** `app/version.properties` is the single source of truth. CI increments it (`PATCH` rolls 0..9 then `MINOR+1`; `MINOR` rolls 0..9 then `MAJOR+1`; `BUILD` = Android `versionCode`, always +1), passes the values to Gradle as `-PversionMajor/-PversionMinor/-PversionPatch/-PversionCodeOverride`, then commits the file back with `[skip ci]`. A local build never bumps — it reuses the committed values — so dev builds can't consume a version number and collide with CI.
- **Release signing secrets** (repo → Settings → Secrets → Actions): `RELEASE_KEYSTORE_BASE64` (the `.jks`, `base64 -w0`), `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`. The keystore is decoded to `app/release-key.jks` at build time and is gitignored; it must never be committed. Alias is `release` (PKCS12, `release-key.jks` produced by `keytool -genkeypair`).
- `gradle.properties` must NOT contain `org.gradle.java.home` (it pointed to a local sdkman path and breaks the runner). Keep `org.gradle.jvmargs=-Xmx3g` to avoid OOM.
- `android-actions/setup-android@v3` FAILS on the runner (tries to install legacy `tools` package → "Failed to find package 'tools'"). Use the preinstalled SDK: set `ANDROID_HOME=/usr/local/lib/android/sdk` and run `yes | sdkmanager --licenses`.

## Points wallet
- Point-spend cooldowns are persisted in app-private wallet preferences by stable content key (`movie:<id>`, `highlight:<id>`, `event:<id>`), shared between playback and downloads for the same item, and expire after 24 hours. Keep the timestamp commit atomic with the debit; don't derive cooldown solely from the bounded transaction history.

## Shared controls
- `AppControls.kt` is the single design system: `AppChip`/`AppTab`, `AppButton` (Primary/Secondary/Text), `AppIconButton`, `AppControlShape`. All use one radius constant `AppCornerRadius` (8.dp, from the Season chip). Never add ad-hoc `Button`, `TextButton`, pill/circle chips or outlined buttons in screens — extend the shared components instead. Standard touch targets are 48dp via `minimumInteractiveComponentSize`.
- Dense variants: `AppCompactChip` (26dp visual / 32dp touch, orange when selected, TalkBack state) and `AppSegmentedToggle<T>` (28dp, two options). `InlineSearchRow` is the shared collapsing search toolbar: scope chips or title when collapsed, focused field + "x" when expanded, optional `trailing` slot keeps the Movies filter button visible; Back or focus loss while empty collapses it. Both Channels and Movies use it — don't build another search field.
- `InlineSearchRow` must compose the field directly and animate only its alpha (200ms). Do NOT wrap it in `AnimatedContent`: the delayed composition made `requestFocus()` fire before the field attached, so the keyboard opened while the field instantly collapsed. Its focus-loss handler also waits for a real focus event (`focusSeen`) before collapsing.

## Movies filter
- `MoviesFilter.kt` owns the model, pure helpers (`matchesMoviesFilter`, `filterCatalogue`, `resultCount`, `activeFilterChips`, `removeActiveFilter`, `isVjSectionVisible`, facet builders) and `MoviesFilterStateSaver`. `MoviesScreen.kt` owns the **applied** state via `rememberSaveable`; `MoviesFilterPopover.kt` owns a draft and publishes it only through `onApply`. The bottom sheet (`MoviesFilterSheet`) was deleted — never reintroduce it. Keep all counts/chips/badges derived from these helpers so they cannot drift from the catalogue.

## Home spotlight
- The "Recently downloaded" summary strip on Home was removed. Its slot (right after the carousel) now holds `HomeEventSpotlightCard` from `HomeEventSpotlight.kt`: one event card at a time, rotating every `EventSpotlight.ROTATE_MS` (5s) with a Crossfade. Users can also swipe horizontally (`SWIPE_THRESHOLD_PX` = 40f); a manual swipe restarts the auto-rotate timer. `EventSpotlight.rank()` is the pure ordering helper (live → upcoming → finished, dedup by id, cap 8) — keep ranking logic there, not in the composable. The separate "Sports Events" rail was removed from Home; the Sports tab itself still has its full event list.
- `HomeCarouselCard.SportsSlideCard` must show the kickoff/countdown time exactly ONCE: in the footer row. Its centre `TeamRow` status slot is filled only for live matches via `sportsSlideCenterLabel()` (the match clock). Filling it for upcoming events printed "Starts in ..."/kickoff time twice on the same card. `Cards.kt` `MatchCenter` handles this correctly with "vs".

## Home channel marquee
- The bottom "Channels" rail was removed from Home. `HomeChannelMarquee.kt` now renders a label-free, endlessly scrolling strip of channel **names only** (no thumbnails) as the first item in the Home feed, directly below the main tabs and above the carousel. Tapping a name plays that channel. All channels are shown (dedup by id only — never cap the list); loop duration scales with count via `ChannelMarqueeSpec.MS_PER_CHANNEL` (1.8s per channel, min `MIN_LOOP_MS` 12s) so scroll speed stays constant. The two-strip + `wrapContentWidth(unbounded = true)` pattern is what makes the loop seamless — don't constrain the scrolling Row to the parent width. The Channels tab still has the full grid with artwork.

## Home initial scroll
- The Home feed must open with the channel marquee visible at the very top. `LazyListState` is saveable and `rememberSaveableStateHolder` restores a stale offset across runs, so `HomeSummary` uses `homeScroll.scrollToItem(0)` gated on `channels.isNotEmpty()` (the marquee item must exist first — resetting before channels load lands on the carousel and hides the marquee). `HomeLaunchScrollReset.kt` is the one-shot process gate. Don't remove the `channels` wait or switch to `rememberSaveable` for `homeScroll`.

## Brand mark
- The L-with-dot logo is defined once: `AppLogo.kt` (`AppLogoMark` composable + `AppLogo.drawGlyph`) for Compose, mirrored by `res/drawable/ic_app_logo.xml`, `ic_launcher_foreground.xml` + `mipmap-anydpi-v26/ic_launcher.xml`/`ic_launcher_round.xml` (adaptive launcher, referenced as `@mipmap/ic_launcher` in the manifest), and `ic_notification.xml` (white small-icon silhouette). All use a 48x48 grid: black rounded-cap L at (16,13)→(16,33)→(32,33), dot at (32,16), orange #FF6600 tile. Keep them in sync — never draw an ad-hoc brand icon again. Used on the welcome screen and Home header.

## Player / PiP / images
- Downloads UI is hierarchical: Movies/Series tabs at root → series card → season card → episode rows. `DownloadGroups.kt` supplies pure helpers (`downloadMovies`, `downloadSeries`, `downloadSeasons`, `downloadEpisodes`); each page renders one flat list so LazyColumn keys never collide. `BackHandler` steps back through the in-screen stack before leaving the screen.
- Related content for local playback: `DownloadedTarget.from(item)` carries the source `DownloadItem`; `DownloadedRelatedContent` in `PlayerScreen.kt` then shows other completed movie downloads, or all downloaded episodes of the same series with season chips. Keep building downloaded targets through the factory so `sourceItem` is never lost.
- PiP aspect ratio must come from Media3 `VideoSize.pixelWidthHeightRatio`, not raw width/height: anamorphic movie files otherwise produce a stretched floating window. `PipAspectRatio.display()` is the single pure helper; `AppImages.loader()` is the single shared Coil loader (retry + prefetch), do not create per-screen loaders.

## Pitfalls
- **"Error parsing package" means the bytes on the device are not the verified APK** (HTML 404 page, Actions ZIP or truncated download). CI fails early if the keystore secret is missing, and `aapt2 dump badging` + `apksigner verify` pass on every successful build. Use only the single stable asset `LinkStreamz-latest.apk`; versioned URLs go stale on the next build.
- `local.properties` is gitignored (machine-specific `sdk.dir`); the workflow relies on the runner's preinstalled SDK via `ANDROID_HOME=/usr/local/lib/android/sdk`.
- `app/version.properties` is read at configuration time and written back by CI, so it must stay committed. Don't hand-edit it to "reset" a version — `versionCode` must only ever increase or Play/Android will reject the update.
- `release` has `isMinifyEnabled = true` (R8). `app/proguard-rules.pro` keeps OkHttp, Ktor, kotlinx.serialization, Media3 and the `linktunnel`/`go` gomobile classes — a release-only crash that doesn't reproduce in debug usually means a missing keep rule there.
- Stream resolution uses `com.github.TeamNewPipe:NewPipeExtractor:v0.27.1` (JitPack repo in `settings.gradle.kts`). v0.27.0 was the first stable release with the merged n-sig fixes (#1545/#1556); the old pinned PR commit `94159dc971` is obsolete. When YouTube breaks extraction again, bump this tag first — it is the only place the extractor version is declared.
- `NewPipeDownloader` must let NewPipe's headers override downloader defaults. Adding our own User-Agent alongside NewPipe's sends two UA lines and YouTube returns a player response with no streams. Normalise header keys to lowercase in a plain `LinkedHashMap` — `java.util.LinkedHashMap` has NO comparator constructor (`String.CASE_INSENSITIVE_ORDER` fails to compile), and destructuring `(key, value)` in `forEach` over a Java `Map` is ambiguous in Kotlin. Use `for (entry in map.entries)`. OkHttp `Headers` is an `Iterable<Pair>`, not a Map — iterate `for (pair in response.headers)`. `proguard-rules.pro` keeps `org.schabi.newpipe.**` — without it R8 can break reflective model parsing in release builds only.
- Extraction retries in `PlayerScreen` are keyed on `ytExtractAttempt`, not just the video id: retrying the same server keeps the same id, so an id-only key silently skips re-extraction.
- The player must never show extraction/provider branding: the overlay says only "Loading..." (`PlayerVideoContent.kt`) and failures use generic messages in `PlayerScreen.kt`. Keep provider names and raw exception text out of the UI.
- `@Preview` annotations need `androidx.compose.ui:ui-tooling`; it must be `debugImplementation(...)` (was missing, added) or `:app:compileDebugKotlin` fails with unresolved reference.
- `app/libs/linktunnel.aar` (15 MB, gomobile WireGuard) is committed on purpose and un-ignored in `.gitignore`; it is a `files(...)` dependency, so it must stay in the repo. Rebuild: `scripts/build-tunnel-aar.sh` (needs Go + gomobile + NDK).
- `app/google-services.json` is committed; the `com.google.gms.google-services` plugin is applied, so a missing/mismatched file fails the build at `processDebugGoogleServices` (package_name must be `com.linkstreamz.app`).
- **Never show raw exception messages in the UI.** OkHttp errors contain signed bucket URLs/tokens. Use `UserFacingError.message(e)` when persisting failures and `UserFacingError.fromStored(...)` when rendering stored errors. `LogRedactor` is for logs only, not UI.
- No git binary and no `.git` dir in the local sandbox — commits/pushes go through the git tools or the user's phone.
- **Compose's `LocalAccessibilityManager` does not expose `isTouchExplorationEnabled`** on Compose BOM 2024.12.01 (only `isEnabled`) — `:app:compileReleaseKotlin` fails with `Unresolved reference 'isTouchExplorationEnabled'`. To detect TalkBack, get the framework manager from `LocalContext`: `context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager` and read/listen on `isTouchExplorationEnabled` / `TouchExplorationStateChangeListener`.
- **After writing a Kotlin file in pieces, verify line 1 is `package com.linkstreamz.app` and that no `[Earlier content ...]` / `Module surface:` wrapper text leaked into the file.** Both produce `compileReleaseKotlin` failures that look like unrelated unresolved references. Check with `find app/src -name '*.kt' -exec grep -lF -e '[Earlier' -e 'Module surface:' {} \;`.

## UI / design tokens
- Single token layer: `app/src/main/java/com/linkstreamz/app/LinkTokens.kt` — `LsColor`, `LsSpace`, `LsShape`, `LsType` + text helpers (`LsSectionHeading`, `LsBadge`, `LsMeta`, `LsDialogBody`).
- Palette: bg `#000000`, surface `#0D0D0D`, card `#141414`, accent `#FF6600`, accent-dim `#2A1608`, hero base `#170B04`, text `#F5F5F5`, secondary `#9A9A9A`, on-accent `#000000`.
- Radii: chip/pill fully round, button 16, card 22, hero 28, poster 18, dialog/sheet 28. **No outlines or strokes** on cards/buttons/chips — separate by tone only.
- Fonts are bundled in `res/font/` (inter_regular, jetbrains_mono, syncopate_bold/regular). No font downloads needed.
- The older palette (`LinkColors`/`LinkDimens` in `SettingsScreen.kt`, `DisplayFont`/`BodyFont`/`MonoFont` in `Theme.kt`) is still present and used by unrestyled screens — do not delete it, both live side by side.
- `LinkColors.ScreenBg` is `#000000` and `LinkColors.CardBg` is `#0F0F0F`; `LsColor.Card` is `#141414`. Don't mix them inside one component or you get a visible seam.
- Restyling is presentational only: never touch click handlers, view ids, labels, or data classes. TV badge placement/size logic (`TvBadge.kt`, `TvBadgeView.kt`) is explicitly out of scope.

## Offline gate
- `NetworkGate.kt` owns connectivity: `OfflineGate()` is the last child of MainActivity's root Box and renders `OfflineScreen` over all app content whenever the device has no Internet. The exact message is "Seems you're not connected to the Internet. Please check your Internet and try again" with a `Retry` button.
- `rememberNetworkStatus()` uses `ConnectivityManager.registerDefaultNetworkCallback` (minSdk 24); `NET_CAPABILITY_INTERNET` is the online test. Retry re-registers the callback via `refreshToken`, so it re-checks immediately. `ACCESS_NETWORK_STATE` is already declared in the manifest — don't add a second permission.

## Picture-in-Picture (player)
- Uses the **platform PiP API only** (`enterPictureInPictureMode`). Never `SYSTEM_ALERT_WINDOW` / "display over other apps" — the old `FloatingOverlayManager` overlay window is what produced the app-drawn curved-arrow/X/pause/zoom chrome and the black bars; it is no longer used by the PiP button (the file is left in place, unreferenced by `onFloatWindow`).
- `PipSpec.kt` is framework-free (ratio clamp + action list) so it unit-tests on the JVM without Robolectric. `PipController.kt` is the Android plumbing. `MainActivity` owns the single session; `PlayerScreen` attaches the *same* `engine.player`, so expand never rebuffers.
- Aspect ratio comes from the real video size via `Player.Listener.onVideoSizeChanged`, clamped to Android's `[1/2.39, 2.39]`; `RESIZE_MODE_FIT` + `setSeamlessResizeEnabled(false)`.
- Actions: movies/series = rewind 10 / play-pause / forward 10; live (event, channel, highlight) = play-pause only. `ACTION_CLOSE` must stay in the receiver's `IntentFilter` or the X button silently does nothing.
- While in PiP **no app UI** is drawn (controller, scrim, loading, badge, seek bubble, error card) — only the video. The system's own expand/close overlay is the only chrome and cannot be restyled.
- **The PiP window is the whole activity shrunk** — anything `PlayerScreen` composes shows up in it. `PlayerScreen` therefore switches to a dedicated video-only branch (`if (isInPip)`) that renders *only* `PlayerVideoContent` on black; the `PlayerBar` header (back/title/download), the rounded frame + orange border + 12dp padding, the radial gradient and `RelatedContent` live in the `else` branch. Never add chrome outside that branch, and never rely on `PlayerVideoContent`'s internal guards alone — that was the original bug (header/frame/list were siblings of the video, not children).
- Entry timing: `onPictureInPictureUiStateChanged` (`isTransitioningToPip`, API 33) flips the state **before** the window shrinks; pre-13 `onUserLeaveHint` enters PiP directly; `onPictureInPictureModeChanged` is the final authority in both directions. Read `isInPip` with `by` from `isInPipState`, not `.value`, or Compose will not recompose.
- `MainActivity.isInPipState` is a Compose `State` mirror; `isInPipNow` reads the platform flag live. `PipLayoutSpec.layoutMode()` is the single decision point and depends on the PiP flags **only**.
- Keep the PiP **transition** flag separate from the mirror: during `isTransitioningToPip`, `isInPictureInPictureMode` is still `false`, so `syncPipState()` alone cannot publish the early switch. `pipTransitioningState` carries it and `isInPipNow` ORs both.
- **Never key a `DisposableEffect`/`LaunchedEffect` on playback state when its `onDispose` tears down PiP.** The regression: `DisposableEffect(pipHost, target, playing)` + `detachPip()` clearing the flag meant tapping **pause in the floating window** restarted the effect, dropped the controller and reverted to the normal page *inside* the window (`onPictureInPictureModeChanged` never fires again to fix it). Keys are now `(pipHost, target)`; playback-dependent PiP chrome goes in its own `LaunchedEffect(pipHost, playing)`. `detachPip()` must never clear the PiP flag.
- **Background-pause must be PiP-aware.** The lifecycle observer paused the player on `ON_STOP` and resumed on `ON_START`; in PiP that fought the window's play/pause button. Both branches now check `!pipHost?.isInPipNow`.
- `onStop` must not `unregister()` the action receiver while `isInPictureInPictureMode`, or the window's buttons go dead. `register()`/`unregister()` are idempotent guards.
- The action receiver uses `PendingIntent.getBroadcast` + `FLAG_IMMUTABLE` and only touches the player, then `refreshActions(trigger)`; it never starts the activity or re-delivers an intent.
- `PipLayoutSpec` in `PipSpec.kt` is the framework-free source of truth for "video only", covered by `PipLayoutSpecTest` (every `PlaybackState` × `LifecycleEvent` must stay `VIDEO_ONLY`) — change the policy there, not only in the composable.
- The source-rect hint must be `getGlobalVisibleRect` (window coords), not `getLocationOnScreen` (screen coords — off by the status-bar inset).

## Live match clock
- `MatchClock.kt` is the single source of truth for live minute labels and effective status. `MatchClock.label/status/eventLabel/nextTickMs` use `ServerClock.now()` (device time + HTTP Date offset). Every display site (EventCard, Home carousel, spotlight, search results, player header, tab counts) must call these helpers — never derive a minute from `startMs` inline.
- Admin fields are parsed in `EventsRepository.normalizeEvent`: `minute` (number or numeric string), `minuteText`, `kickoff`/`start` ISO UTC, `addedFirst`/`addedSecond` clamped 0..5 / 0..10. Bad values never drop an event. `Event.hasKickoff` distinguishes a published kickoff from legacy fixtures that only set `startMs`. HT stays live; FT moves to finished even when the admin status is still live.

## Match / highlight card layout
- `Cards.kt` cards use a compact three-line structure: SPORT | LEAGUE header, crest–home–status–away–crest (`TeamRow`), then a centred footer. Keep the app palette: colours from `LinkColors`/`LsColor`, fonts from `MonoFont`/`DisplayFont`/`BodyFont`.
- `CardFooter` must stay a `Row` with a real fixed height (16.dp), never a zero-height `Box` — that made the footer paint over the team row. One text line per footer.
- Card header leading icon is always a static sport glyph from `sportIconFor()` in `Cards.kt` (soccer/basketball/baseball/football/cricket/tennis/hockey/volleyball/golf/mma, generic `Sports` fallback) — never a blinking dot. The live pulse stays only in the middle status slot. Highlight duration must NOT be shown on cards.
- All cards keep the SAME height (~82dp) via a fixed-height `CardFooter` slot that every card renders, even when empty. To fit the footer without growing the card, vertical padding is 5dp and gaps are 3dp (`MatchCardVerticalPadding`/`MatchCardGap`); horizontal padding stays 12dp and badge size stays 36dp.
- Upcoming cards show `displayWhen(startMs)` + "Starts in <countdownText>" on ONE footer line, with `vs` in the middle slot — never the countdown in both places. Live/FT status lives only in the middle slot. Highlight cards use `sportIconFor(highlight.sport)` in both header and middle instead of a play icon — `Highlight.sport` is parsed from the highlight's `sport`/`category` field, falling back to its parent event's sport.

## Highlights: offline replay and downloads
- Offline replay uses Media3's cache, not a second download: `PlayerEngine.loadStream(cacheKey = highlight.id)` wraps the data source in `CacheDataSource` so bytes are written while they stream (first play costs no extra data). `HighlightOffline.topUp()` runs on player exit and fetches only the unwatched spans via `CacheWriter`, so a full watch re-downloads nothing.
- Exactly ONE `SimpleCache` per directory — always `MediaCache.get(context)`. Constructing a second `SimpleCache` on the same dir corrupts the index.
- Keep Media3's default cache key factory on both sides. `CacheDataSink.Factory` has no `setCacheKeyFactory`, so a custom read-side key would file reads and writes under different keys and the cache would never hit. Readiness is tracked per highlight id + source URL in `HighlightOffline` prefs (a changed URL means a miss, which degrades to a normal stream).
- Media3 1.5.1 `CacheWriter` has exactly ONE public constructor: `CacheWriter(cacheDataSource, dataSpec, temporaryBuffer, progressListener)` — the last two are nullable. There is no 2- or 3-arg form; calling it with fewer args fails with "No value passed for parameter 'p2'". Pass `null as ByteArray?` and `null as CacheWriter.ProgressListener?`.
- Only direct files are cacheable (`HighlightOffline.canCacheOffline` reuses `DownloadSupport.canDownloadUrl`). HLS/DASH highlights must keep streaming — never claim they are offline-capable.
- Highlight downloads are ordinary downloads with `kind == "highlight"` and `movieId == "hl-<id>"` (`DownloadManager.highlightKey`). The prefix is required: movie and highlight feeds may reuse the same numeric id.
- `downloadMovies()` must exclude `kind == "highlight"`; highlights belong to `downloadHighlights()` and the Downloads "Highlights" tab. Never label a highlight as a movie.
- A highlight can carry several mirrors, so never silently pick one when the user taps download: `DownloadSupport.downloadableHighlightServers()` (direct files only, de-duped by URL, recommended first) drives `HighlightServerPickerDialog` on both Home and the player. One server downloads straight away; two or more ask first. `DownloadSupport.downloadUrl(highlight, server)` and `DownloadManager.downloadHighlight(context, highlight, server)` take the explicit pick — `server = null` keeps the old recommended-first behaviour.

## Points wallet
- `PointsWallet` is app-private SharedPreferences state: UUID/device ID, integer balance, bounded local ledger, and permanently recorded demo hashes. In-place updates preserve it; clearing app data or uninstalling resets it. No account recovery/backend sync exists.
- `PointsRules` owns prices and `PointsWallet.debit()` is idempotent by transaction key. Player server fallback must not create a new playback charge; downloads charge only when a new item is accepted. Live events/channels remain free; local movie playback is free.
- NEAR purchase UI/verifier is **demo only** (`DEMO-NEAR-<12 hex>`); no wallet address has been supplied, no actual NEAR RPC transaction/address verification is implemented, and no real payments should be accepted until a receiving address and production verification policy are configured.

## Performance rules (learned the hard way — don't regress these)
- **Never pass a clock `Long` down into list items.** `nowMs` as a parameter invalidates every card on each tick. Read `ServerClock.now()` inside the leaf composable, or give the composable a defaulted param (`nowMs: Long = ServerClock.now()`) and precompute any *derived* value (e.g. `downloadSupport: Boolean`) at the call site. `HomeScreen`/`MoviesScreen` tickers were removed for exactly this. `EventCard` is the exception: it owns its own adaptive ticker (minute boundary, 1s near changes) and stops when the lifecycle is not STARTED/RESUMED; callers pass `nowMs` only when they need a pinned time (e.g. player related cards).
- **Main tabs: compose only the active tab, but preserve scroll state.** `HomeScreen` renders just `section` inside `rememberSaveableStateHolder().SaveableStateProvider(section.name)` — a `when` in `SectionContent`. Keeping *hidden* tabs composed (the earlier `alpha(0f)` approach) left their nested lazy lists and long-lived `produceState`/`LaunchedEffect` loops running in a zero-size viewport, which froze a tab when you returned to it. The saveable holder preserves scroll offset/filters across dispose, so a return is instant without stale live state.
- **One infinite animation per grid, not per card.** `ChannelCard` takes `liveAlpha: Float` from a single `rememberInfiniteTransition` in `ChannelsScreen`; its default `1f` is for callers outside the grid.
- No fake loading delays; show `Ready` data immediately.

## Home featured carousel
- The slide list is built by `HomeCarousel.build(movies, events, nowMs)` in `HomeCarousel.kt` — pure, no Compose/Android, covered by `HomeCarouselTest` (round-robin order, 10-slide cap, de-dup, ended/finished excluded, empty kinds hidden, single & empty cases). Change ordering/filter rules there, not in the composable.
- `HomeCarouselView.kt` is the pager; it uses an effectively infinite page range with modulo indexing so "loop endlessly" never rewinds to the first slide. `HomeCarouselCard.kt` holds the four layouts behind one fixed-height frame (`CarouselCardHeight`) — keep one height and radius for all slides or the pager resizes, i.e. the rail jumps.
- **Ended time-limited movies are dead content.** Feed Home/Movies only `movies.visibleCatalogue()`; a downloaded copy stays reachable from Downloads (that screen lists the download store, not the catalogue), so no special-casing is needed anywhere else.
- The auto-slide timer runs only while the Home tab is composed, the app is resumed, system animations are on and touch exploration is off. It is keyed on `holding`, so a touch *cancels* it instead of leaving a coroutine parked in a long `delay`.
- The carousel is the only sports content that belongs on Home (the older Sports rail predates it).
- Cards must not receive a clock `Long` — each slide runs its own `produceState` tick (1 s only under an hour left, else 60 s), which follows the performance rule above.

## In-app messages (server-controlled popups)
- `InAppMessage.kt` is the pure core (model, tolerant `content.json` parser, EAT day helper, eligibility, frequency rules, queue selection) — covered by `InAppMessageTest`. Change ordering/cap/frequency rules there, not in the composable.
- `EventsRepository.parseFeed` calls `InAppMessageStore.ingest(root)`; the store keeps the last good `messages` array in SharedPreferences for offline launches and per-id seen markers. `MainActivity` initialises it in `onCreate`, and `InAppMessageController` exposes one message at a time with a 3-per-session cap.
- Never show over update/permissions/player/PiP: `messagesBlocked` in `MainActivity` feeds `controller.setBlocked`. The controller is `remember`ed, so "always" resets on a new process but not on a foreground return.

## Team badges / match rows
- `TeamRow.kt` is the single source of truth for match rows: fixed 36dp badge slots outside weighted name slots, 60dp status column, 14→11sp autosize, 2-line ellipsis. Badge size must never depend on name length.
- Root cause of shrinking badges: `TeamSide` put `Crest` inside a `Modifier.weight(1f)` Row, so the badge shared the weighted width with the name. Do not reintroduce weights or wrap-content on badges.

## Getting the APK
- Actions → "Build release APK" → latest green run → Artifacts → `app-release-<versionName>` (e.g. `app-release-3.1.6`) → download on phone → install (allow "install unknown apps" for the browser/Files app).
- Artifacts are kept 30 days; red runs still upload `build-reports`.
- Every successful run bumps `versionCode` and commits `app/version.properties` back, so installs always go forward. Uninstalling the old build is only needed if you ever switch signing keys — with a stable key, installs upgrade in place.
