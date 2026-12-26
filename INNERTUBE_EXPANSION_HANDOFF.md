# InnerTube Expansion — Handoff Spec

_Date: 2026-12-26 · Status: forensic inventory + work-package spec (no code changed by this doc alone)_
_Authoring session: VoidTune PR #15, branch `arena/15968cc7-voidtune`_

> **How to read this doc (anti-hallucination contract)**
> - **VERIFIED** = directly observed in the repos on 2026-12-26 (file paths, signatures, grep counts). Re-verify before editing — line numbers drift.
> - **PROPOSAL** = a plan, not a fact. Anything marked PROPOSAL about live YouTube endpoint shapes MUST be re-verified against a real device/response before implementation. Neither authoring sandbox can reach `music.youtube.com` (egress allowlist), and there is no local Android SDK — builds are CI-only.

---

## 0. Repos, pins, access (VERIFIED)

| Item | Value |
|---|---|
| App repo | `mjurran-zaba/VoidTune`, PR #15, branch `arena/15968cc7-voidtune`, tip at writing: `d8b6875` |
| Core submodule | was `rukamori/core` @ gitlink `c331f66f3cfb7b1dfcf77599eb284a9a4974c55a` |
| Core fork | `mjurran-zaba/core` — public, **detached** (`isFork=false`, no parent), default branch `main`, contains commit `c331f66` |
| `.gitmodules` | repointed (this commit) to `https://github.com/mjurran-zaba/core.git`; gitlink unchanged initially |
| Push access | sandbox `gh` user `mjurran-zaba` has `admin/push` on `mjurran-zaba/core` → **direct commits to the fork are possible from the agent sandbox**; no Gmail relay needed |
| Upstream sync warning | detached fork = upstream `rukamori/core` updates do **not** flow automatically. Syncing upstream = manual cherry-pick/merge by a maintainer session. |

### Workflow rules for whoever implements

1. Core changes: create branch in `mjurran-zaba/core` (e.g. `arena/innertube-validity`), commit there, push to the fork, then bump the gitlink in VoidTune in the same PR. Never push to `rukamori/core`.
2. App changes: normal commits on `arena/15968cc7-voidtune`.
3. CI is the only build: `assembleGmsMobileRelease` on GitHub Actions (checks out the submodule from the fork — public, so it works). A green CI on a gitlink bump proves core+app compile together.
4. Live YTM behavior (playback validity, endpoint payloads) can only be proven on a real device/emulator by the user. Treat every untested payload as a hypothesis.

---

## 1. Verified inventory — core InnerTube (`:core` submodule)

Sources: `core/src/main/kotlin/moe/rukamori/archivetune/innertube/` (103 Kotlin files in the module).

### 1.1 `YouTube.kt` (3,072 lines) — public API surface (VERIFIED)

Search & discovery: `searchSuggestions`, `searchSummary`, `search` (+`SearchFilter`), `searchContinuation`, `home`, `explore`, `newReleaseAlbums`, `moodAndGenres`, `getChartsPage`, `browse`, `browseContinuation`.

Entities: `album`, `albumSongs`, `artist`, `artistItems`, `artistItemsContinuation`, `playlist`, `playlistContinuation`, `podcast`, `podcastContinuation`.

Library/account: `library`, `libraryContinuation`, `libraryRecentActivity`, `musicHistory`, `likeVideo`, `likePlaylist`, `subscribeChannel`, `getChannelId`, `accountInfo`, `accountBanner`, `accountChannels`, `accountDataSyncId`, `accountSessionIndex`.

Playlist mutations: `addPlaylistToPlaylist`, `playlistEntrySetVideoIds`, `removeFromPlaylist`, `moveSongPlaylist`, `createPlaylist`, `renamePlaylist`, `uploadCustomPlaylistCover`, `removeCustomPlaylistCover`, `deletePlaylist`.

Playback-adjacent: `player` (explicit `client`, `signatureTimestamp`, `poToken`, `authState` params), `registerPlayback`, `next` (+automix follow), `songCounterpart`, `lyrics`, `related`, `queue`, `transcript`, `visitorData()`.

### 1.2 `InnerTube.kt` (1,058 lines) — low level (VERIFIED)

`search`, `player`, `registerPlayback`, `browse`, `resolveChannelUrl`, `channelPage`, `timedLyrics`, `next`, `getSearchSuggestions`, `getQueue`, `getTranscript`, `getSwJsData`, `getSignedInMusicPage`, `accountMenu`, `accountChannels`, like/unlike video & playlist, subscribe/unsubscribe, playlist CRUD + cover upload, `getMediaStatistics` (ReturnYouTubeDislike), `getMediaInfo`, `getMediaMetadata`. Includes `withRetry`, transient-failure detection, `X-Goog-Visitor-Id` header plumbing, and a player retry-without-dataSyncId path (`shouldRetryPlayerRequestWithoutDataSyncId`).

### 1.3 Clients & auth state (VERIFIED)

- `models/YouTubeClient.kt`: profiles for `WEB_REMIX`, `TVHTML5`, `TVHTML5_DOWNGRADED`, `TVHTML5_SIMPLY_EMBEDDED_PLAYER`, `TVHTML5_SIMPLY`, `ANDROID_MUSIC`, `IOS_MUSIC` (clientName → origin/referer/UA mapping included). App main player client is `WEB_REMIX` (`YTPlayerUtils.MAIN_CLIENT`).
- `PlaybackAuthState.kt`: `visitorData`, per-purpose poToken slots (`poTokenPlayer`/`poTokenSubs`/`poTokenGvs`, each optionally bound to a videoId), resolvers `resolvePlayerPoToken(client, explicit, videoId)` and `resolveSubsPoToken(client, videoId)`, gated by `webClientPoTokenEnabled`, `client.useWebPoTokens`, `supportsWebPoToken(client)`.
- `InnerTube.player` sends the token via `PlayerBody.ServiceIntegrityDimensions(poToken)` when resolved.

### 1.4 Models & bodies (VERIFIED)

Renderer models present: `MusicResponsiveListItemRenderer`, `MusicTwoRowItemRenderer`, `MusicCarouselShelfRenderer`, `MusicCardShelfRenderer`, `MusicPlaylistShelfRenderer`, `MusicResponsiveHeaderRenderer`, `MusicEditablePlaylistDetailHeaderRenderer`, `MusicDescriptionShelfRenderer`, `MusicQueueRenderer`, `PlaylistPanelRenderer`, `SectionListRenderer`, `GridRenderer`, `TwoColumnBrowseResultsRenderer`, `ContinuationItemRenderer`, etc.
Body models (14): `AccountMenu`, `AccountsList`, `Browse`, `CreatePlaylist`, `EditPlaylist`, `GetQueue`, `GetSearchSuggestions`, `GetTranscript`, `Like`, `Next`, `Player`, `ResolveUrl`, `Search`, `Subscribe`. All correspond to functions in §1.1/§1.2 — no orphan body found.

### 1.5 Known weak spots in core (VERIFIED structure; impact = PROPOSAL)

- `PlayerResponse.Format` exposes `signatureCipher`/`cipher`; `innertube/pages/NewPipe.kt` parses the cipher and **throws `ParsingException` if deciphering is unavailable** ("Could not parse cipher signature"). Deciphering itself does not live in core.
- **No SABR client** anywhere in core (no ump/SABR streaming; grep `sabr` in core = 0 functional hits). Playback relies on direct googlevideo URLs from the chosen client profiles.
- Parsers key off known renderer types; unknown future renderer variants will silently yield empty sections (no telemetry found).

---

## 2. Verified inventory — app layer playback (`app` module)

- **`utils/potoken/BotGuardTokenGenerator`** (VERIFIED): PoToken generation **already exists in the app** — initialized in `App.kt` (`BotGuardTokenGenerator.initialize(this)`), invalidated on auth changes. Used by `playback/stream/ResolveAudioStreamUseCase.kt`, `playback/stream/YoutubeiStreamRepository.kt` (`discardMinter` hook), and `utils/YTPlayerUtils.kt` (passes `metadataPoToken`, resolves via `PlaybackAuthState.resolvePlayerPoToken(MAIN_CLIENT=WEB_REMIX, videoId)`).
- Stream resolver comments document real fragility (VERIFIED as comments, treat symptoms as reported): cold BotGuard engine fast-path via token-free VISIONOS stream; QuickJS decipher-cache invalidation causing stalls/decipher errors after ~7 min idle; pre-playback GVS range probe costs 2–5 s/song.
- `YoutubeiStreamRepository` **rejects URLs with `sabr=1` or missing `pot` param** (returns null → fallback path). SABR-only videos therefore depend entirely on non-SABR client fallbacks succeeding.
- `MusicService` constructs a format with `signatureCipher = null, cipher = null` in one path (forces plain-`url` formats).

### App usage of core YTM API (VERIFIED grep counts in `app/src/main/kotlin`, 2026-12-26)

| API | refs | note |
|---|---|---|
| `moodAndGenres` | 24 | widely referenced (browse screens) |
| `related` | 10 | used |
| `newReleaseAlbums` | 8 | used |
| `YouTube.home` | 4 | used (Home) |
| `getChartsPage` | 3 | thin UI coverage |
| `musicHistory` | 3 | thin |
| `transcript` | 2 | thin |
| `YouTube.explore` | 1 | minimal |
| `songCounterpart` | 1 | minimal |
| `libraryRecentActivity` | wired 2026-12-26 | Recent Activity shelf in LibraryMixScreen, login-cookie gated (WP3 first slice) |

---

## 3. Gap list (VERIFIED existence; severity = PROPOSAL)

- **G1 — SABR unsupported.** Risk grows as YouTube migrates playback to SABR; current mitigation is client fallback + rejecting `sabr=1` URLs. Full SABR (ump) client is an epic, not a patch.
- **G2 — PoToken machinery is complex and brittle** (cold-start fast paths, idle invalidation, logged-in WEB_CREATOR routing notes). Needs audit/hardening + device matrix, not greenfield work.
- **G3 — Cipher decipher path fragility** (NewPipe page throws without decipher; QuickJS cache invalidation stalls). Prefer clients returning plain URLs; keep decipher as last resort.
- **G4 — Content wiring thin in places** (§2 table): Recent Activity unused, Charts/Explore minimal, mood UI deferred (audit issue #7), `songCounterpart` barely used.
- **G5 — No watch-history delete/clear wrapper found** in core (`musicHistory()` fetches). Candidate endpoint (`music/delete_history`?) is **unverified** — confirm live shape on device before writing any payload.
- **G6 — Silent parse emptiness.** New renderer types → empty sections with no signal. Needs dev-build logging of unparsed renderer types.

---

## 4. Work packages (PROPOSALS with acceptance criteria)

### WP1 — Validity hardening, app layer first (no core change needed)
Audit the BotGuard/token flow end-to-end (`BotGuardTokenGenerator`, `ResolveAudioStreamUseCase`, `YoutubeiStreamRepository`, `YTPlayerUtils`, `PlaybackAuthState` resolvers): token slot coverage (player/subs/gvs), invalidation triggers, client fallback order actually executed, URL expiry/refresh mid-queue.
**Acceptance (device UAT matrix):** logged-out playback; logged-in playback; playback after ≥7 min idle; 10-song queue advance; track with SABR-only response falls back without hanging. No 403/deadlock in matrix. CI green.

### WP2 — Core: SABR-awareness surface (fork)
In `core`: model SABR presence in `PlayerResponse` (streamingData variants), expose a typed signal so the app can choose fallback clients deliberately instead of string-matching `sabr=1`. Full SABR streaming protocol = separate epic, out of scope here.
**Acceptance:** core compiles via gitlink-bump CI; unit-level parsing test with a canned (sanitized) player response fixture committed in core tests; no behavior change for direct-URL path.

### WP3 — Content wiring, app layer (no core change needed)
Wire existing core API into UI: Library Recent Activity shelf (`libraryRecentActivity`), Charts page (`getChartsPage`), Explore + Moods/Genres browse UI (audit #7), New Releases shelf (`newReleaseAlbums`), podcast episode lists, richer `related` shelves in player, evaluate `songCounterpart` (official-audio vs MV) surfacing.
**Acceptance:** each surface renders real data on device (logged-out at minimum), continuations page without loops/duplicates, CI green.

### WP4 — Core API completeness (fork) — verify-live-first list
Candidates to confirm against live responses before coding: delete/clear watch history (G5), episode-level podcast browse polish, any missing feedback parity (like/dislike params in `LikeBody`). **Do not invent payloads**: capture a real request/response shape first (device proxy or maintainer-provided fixture), then implement to match.
**Acceptance:** fixture-backed parser from a real capture; CI green; device UAT.

### WP5 — Parser resilience (core + app)
Log (Timber, debug builds) unparsed/unknown renderer types in browse/search/next/home parsers; guard continuations against repeats.
**Acceptance:** logs observable in `adb logcat` on a browse session; no production behavior change.
**Status 2026-12-26 (slice 1, app PR):** implemented via `scripts/patch_core.py`
(CI-applied to `:core`, following the repo's existing patch pattern) because the
sandbox GitHub token is scoped to this repo only and cannot push the core fork
(403 "not accessible by integration"). `InnerTubeParseLog` sink (default null) is
wired to Timber tag `InnerTubeParse` in `App.onCreate` under `BuildConfig.DEBUG`
only. Hooks: `BrowseResult.sections`, home `toHomePage`, `search`,
`searchSummary`; continuation-repeat guards in `searchContinuation` and
`browseContinuation` (token logged by length only). When fork push access is
available: push the same change to `mjurran-zaba/core`, bump the gitlink, and
delete Patch 3 from `scripts/patch_core.py`.

---

## 5. Suggested execution order for the implementing session

1. **WP3 Recent Activity + Charts** (quick wins, app-only, proves the "unused API" class of gaps).
2. **WP1 audit** (read-only first; fix only what the audit proves broken — the comments in `ResolveAudioStreamUseCase` are the map).
3. **WP5 logging** (cheap, makes WP2/WP4 safe).
4. **WP2** SABR-awareness in core fork.
5. **WP4** only with live captures. Full SABR streaming: separate design discussion.

## 6. Explicit non-goals / honesty notes

- This doc does **not** claim any endpoint payload beyond what is in the cited files.
- Playback "validity" cannot be certified from CI; only device UAT counts.
- The fork is detached: periodically rebase/cherry-pick `rukamori/core` `main` into `mjurran-zaba/core` `main` to avoid permanent divergence, and record the sync commit in this file.
