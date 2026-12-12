# agent.md — Animez (Kotoro) app work log

App repo `saimon-9898/animez` (formerly kotoro-dev / Kototoro). Supervisor + implementer notes.

## This round (CloudStream filters, downloads, rename)
Branch `feat/cloudstream-filters-downloads-rename`. CI `verify-branch` on `feat/**`
(full `assembleDebug`, JVM tests, APK artifact); `debug-build` + `nightly` + `release`
also exist; `verify-branch` chosen for PR verification.

### Changes
1. `app/src/main/res/values/strings.xml`: `details_related_works` `Related works` →
   `🌊এই মাগীর ভিডিও💦`. `related_works` (Related Works) untouched. Weblate-managed;
   default `values` only. (Provider section header is rendered by app; providers can't rename.)
2. `cloudstream/runtime/CloudstreamContentRepository.kt`:
   - `actressProfileUrl` `ACTRESS_TAG_PREFIX="Actress:"` matching tag→rec; extended fallback
     matching rec name == tag (cup-size, tag, name). Requires providers to emit `Actress: <name>`
     recommendation + plain `<name>` tag. Crepo JavGuru v26; Javseen/Javtiful/SexTB conform.
   - `sortOrders` + `RELEVANCE, ALPHABETICAL, ALPHABETICAL_DESC, RATING, RATING_ASC`;
     `applySort`. `filterCapabilities +isMultipleTagsSupported`. `getFilterOptions` already
     exposes `mainPage` sections `cloudstream-section:N`; `loadMainPage` `selectedSectionIndex`.
     **CloudStream plugins have no provider filter/sort API.**
3. `download/ui/dialog/DownloadDialogViewModel.kt`:
   - `VideoFileOption +speedQuality`. Size: MP4 `probeSize`, HLS `probeHlsSize`
     (BANDWIDTH×duration / sampled segments, `Est.`), other `probeSize`; `probeSpeedQuality`
     Fast ≥1.5MB/s Normal ≥400KB/s else Slow; `probeThroughput` 256KB Range probe; HLS uses
     first segment; `hlsSegmentUrls`, `firstHlsSegmentUrl`. `MAX_DESCRIBED_FILES=12`.
4. `download/domain/DownloadState.kt`: `speedBytesPerSecond`, `DATA_SPEED`, `getSpeed`.
5. `download/ui/worker/DownloadWorker.kt`:
   `transferSamples`, `transferSpeedBytesPerSecond`, `onTransferBytes`, `SPEED_WINDOW_MS=3000`;
   instrument `downloadDirectVideo`, `downloadHls`; `publishState` inject speed when
   `isParticularProgress`. ETA pre-existing `RealtimeEtaEstimator`. Supports HLS + progressive.
6. `download/ui/list/DownloadItemModel.kt` + `DownloadsViewModel.kt` + `DownloadsScreen.kt`:
   `formatSpeed`, `speedQuality`, `formatEta`, `hasSpeed`, `getEtaRemainingSeconds`;
   render **speed · Fast/Slow/Normal · ETA**. Applies to any source/plugin.

## Build notes (local Termux, scratch only — NOT committed)
- `sh gradlew` (no `/usr/bin/env`); `sdk.dir=~/android-sdk`; `JAVA_HOME` JDK17 (Termux, not
  Temurin); `--no-daemon --no-watch-fs`. Local blockers worked around in scratch only:
  `gradle-daemon-jvm.properties` removed (pins Adoptium 17 → `SystemInfo` `getArchitecture`
  failure; `SystemInfo` `enabled=false`); `foojay-resolver-convention` removed; then restored
  for commit. **GitHub Actions (`ubuntu-latest`, Temurin 17) is authoritative.**
- Compile target `:app:compileDebugKotlin`; full `assembleDebug` in CI.

## Boundary
Provider (crepo `.cs3`) can't rename app string, can't add app filter UI, can't render download
speed/ETA; app-side implemented here. CloudStream has no provider filter/sort hooks.

## Final verification
- Commit `0af031b` pushed to `feat/cloudstream-filters-downloads-rename` (features + agent.md).
- GitHub `verify-branch` **success**: `assembleDebug` + unit tests + APK artifact.
- Scratch-only Gradle workarounds reverted; only feature files + agent.md committed.
- Provider side **crepo JavGuru 26 / Javseen 13 / Javtiful 9** published; SexTB 26; both CIs green.

## Follow-up corrections (2026-12-12)
1. **Tag clicks** (`DetailsScreen`, both callsites): if `ContentTag.key` is `http(s)`, dispatch
   `DetailsAction.SearchTagOnSource` **directly** instead of opening `SearchTargetDialog`; non-URL
   tags keep dialog. Backs `AppRouter.openTagSource`. Requires provider to emit matching rec;
   `actressProfileUrl` matches `Actress:<name>`, name-matched rec (`G-Cup`→cup-size), tag title.
2. **Episode titles**: `isCloudstreamStructuredLocator` overly broad (`startsWith('[')` swallowed
   `[CODE] Title`). Tightened: serialized JSON only — `{…}` quoted obj or `[{…}]` quoted array;
   legitimate `[CODE] Title`, `[CODE]`, `Finale` preserved. `resolveCloudstreamEpisodeTitle`
   returns original source name. Regression tests added (`original titles that start with a tag…`;
   `[CODE]`, `[CODE] Title`, `[CODE] Title`; existing serialized locator tests kept).
3. **Filter + sorting in-place** (`MainShellScene`, source list page): filter action toggles an
   inline `FilterSheetRoute(isEmbedded=true, onDismiss=..., onOpenTagCatalog=...)`, rendered above
   `AppContentListRoute` instead of `appRouter.showFilterSheet()` `showComposeModal`. Sort order,
   tag/genre, saved filters render in-page; any fields a source doesn't provide remain absent
   (CloudStream has no provider filter API; source sections come from `mainPage`).

## Final build + APK (GitHub, commit 9f559e0)
- `verify-branch` **success** (`assembleDebug`, `app:testDebugUnitTest`, APK artifact).
- APK artifact `Kototoro-debug-arm64-v8a` (id 16574746723, ~172 MB zip) downloaded + unpacked.
- Local APK: `/data/data/com.termux/files/home/animez-apks/app-arm64-v8a-debug.apk`
  (`app-arm64-v8a-debug.apk`, arm64-v8a debug; original `app-arm64-v8a-debug.apk` in `unpacked/`).
- Zip: `/data/data/com.termux/files/home/animez-apks/Kototoro-debug-arm64-v8a.zip`.
- Also `pornhwadb-test-reports`. Run URL id 48884133737.
- Broken `931633b` accidental insertions corrected + superseded by `9f559e0`; final tree clean.

## Filter on actress profile (round 3)
- `AppRouter.showFilterSheet()` now renders `FilterSheetRoute` as a half-height anchored sheet
  (88% height, rounded top, scrim, tap-outside dismiss) over the current page instead of a
  full-screen modal, so filter + sorting happen in place on the actress profile. Sort order
  available because `CloudstreamContentRepository.sortOrders` is populated. Filters list what
  the source provides (tags/sections/state/type/...); empty source = empty chips.
- `MainShellScene` inline panel uses `viewModel.filterCoordinator` (LocalListViewModel extends
  RemoteListViewModel which exposes it), not the host Activity.
- APK `ae8cc60` built (older set); new commit builds next.

## Round 5: videos play, download fails
- fMP4 HLS (.m4s + #EXT-X-MAP init) was saved as .ts. After a successful HLS download the
  worker sniffs the "ftyp" box and renames .ts -> .mp4. No ffmpeg in app, so no remux;
  separate audio rendition (if present) downloads as its own track through target.audios.
- Root cause found: CloudstreamLinkSessionCache saturated with signed URLs; nothing invalidated
  expired (?s=&e=) links on reuse, so resolveVideoPages kept returning dead URLs for the
  download path while fresh playback resolves worked. Added isCloudstreamLinkExpired +
  cache.invalidate() + re-resolve when all cached playable links expired (before emission).
- APK: animez-051c31f + prior. New commit builds next.
- APK `b3f7a06`: verify-branch success (run 48899808832), artifact downloaded to
  `~/animez-apks/animez-b3f7a06.apk` + `/sdcard/Download/animez-b3f7a06.apk`.
  Compile fix: String.isCloudstreamLinkExpired extension (was top-level fn).

## Round 7: actress profile Videos header controls + video page click
- Screenshot-verified layout: "Videos (144)" header row has empty right side (red-marked).
  ActressProfileSection now renders Filter (toggle) + Sort (dropdown) chips on that row:
  Filter expands Filter/Sort chip groups in place; Sort menu has instant local sorts
  (source/title/date) plus provider Sort: options. Selecting a provider filter/sort reloads
  the profile IN PLACE via new DetailsAction.ReloadContentInPlace ->
  DetailsViewModel.loadContentInPlace (same manga id, filtered url+publicUrl, chapters=null,
  currentLoadIntentOverride=ContentIntent.of(content), doLoad(force=true)); no new page push.
- Poster tap now opens the video's own details page (Content built from chapter url/title/
  poster, same source/tags) via OpenContent, instead of openVideo(player) directly. The video
  page keeps the existing Play/download server selection.
- Playback root cause still open: on-device diag pre-v28 shows all mirrors none; v28 diag
  stages (redirSame/targetEmpty/packMiss:code...) pending user reproduction on MIDA-893.
- APK `fe5d378`: verify-branch success (run 48906996958), downloaded to
  `~/animez-apks/animez-fe5d378.apk` + `/sdcard/Download/animez-fe5d378.apk`;
  dex-verified ReloadContentInPlace/loadContentInPlace/toVideoContent present.

## Round 8: download dialog "Fetching video qualities..." hang
- Root cause: loadAvailableVideoQualities waited for ALL mirrors to resolve, then described
  up to 12 candidates SEQUENTIALLY (playlist fetch + size fetch + 256KB speed probe each,
  no timeouts). Fix: publish basic labels streaming as each server resolves
  (VideoCandidateResolver onCandidate callback), publish basics immediately after resolve,
  enrich size/duration/speed in PARALLEL (async/awaitAll, per-item publish, synchronized),
  per-candidate 9s budget; httpText/probeSize 5s timeouts; speed probe 3s cap classifying
  slow servers from partial bytes instead of hanging.
- APK `2c0d35c`: verify-branch success (run 48913721499) after fixing prohibited return in
  probeThroughput; downloaded to ~/animez-apks/animez-2c0d35c.apk + /sdcard/Download/.
  Dex-verified basicVideoFileOption present.
