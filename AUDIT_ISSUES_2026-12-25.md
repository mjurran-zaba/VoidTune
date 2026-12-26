# Audit Proyek VoidTune vs 14 Issue Terbuka

**Tanggal audit:** 2026-12-25 · **Branch:** `arena/15968cc7-voidtune` · **Base commit:** `7931fd8`
**Scope:** verifikasi kondisi nyata kode terhadap issue #1–#14 sebelum implementasi apa pun.

## Metode & batasan (penting, dibaca dulu)

- Audit ini **statis** (baca kode + GitHub API). Checkout sandbox ini **shallow (1 commit)**,
  **submodule belum ter-init** (`core/`, `lyrics/`, `morideobfuscator/`, `IconPack/` kosong),
  dan **tidak ada JDK/Android SDK** — jadi compile, unit test Android, lint, dan UAT **belum bisa dijalankan di sini**.
- Satu-satunya test yang bisa dieksekusi lokal: `python3 -m unittest discover -s tools/tests` → **33 tests OK** (pipeline news).
- CI `.github/workflows/build_pull_request.yml` memakai `submodules: true` dan trigger pada `Voidv3` + semua PR — itu jalur build resmi sampai lingkungan lokal siap.
- Skala proyek: **846 file Kotlin** (804 di `app`), ~267 ribu baris di app+modul, versi app `0.0.3` (versionCode 146), minSdk 26, target/compileSdk 37.

## Ringkasan verdict per issue

| # | Issue | Status nyata di kode | Kategori |
|---|-------|----------------------|----------|
| 1 | Persistent Room mapping Spotify→YT | L1 in-memory 512 ada; entity Room + prefetch sistematis **belum** | Parsial |
| 2 | ISRC multi-tier resolver | Tier fuzzy + video fallback versi sederhana ada; Tier 1 ISRC & Tier 4 module **belum** | Parsial |
| 3 | Trinity Experience (Canvas+LRCLIB) | Fondasi **sudah besar** (modul canvas, provider LRCLIB, toggle); belum terukur tanpa frame-drop | Fondasi ada, perlu audit runtime |
| 4 | Clone playlist dua arah | Tombol clone/export **belum ada**; baru jalur resolve-download parsial | Belum ada |
| 5 | VoidRadio & Smart Blend (parent) | `Spotify.recommendations()` dead code; sumber kandidat YT-related sudah terbukti dipakai di fitur lain | Belum ada |
| 6 | Candidate-source & bounded queue | Kerangka belum ada; kepingan fondasi tersebar (RelatedSongMap, similar-rec shelf, blocked filter) | Belum ada |
| 7 | Mood/genre controls | Yang ada hanya halaman browse Mood&Genres bawaan YouTube — bukan pengendali mood | Belum ada |
| 8 | Feedback on-device & privacy | History Event/PlayCount, reset privacy, blocked-artist **sudah ada**; feedback store & retensi bounded **belum** | Parsial |
| 9 | Artist Radar | Fitur app belum ada; pipeline news ada | Belum ada |
| 10 | Release Radar | Fitur app belum ada; pipeline news ada | Belum ada |
| 11 | Living Library & Listen Later | Shelf `keepListening` + `forgottenFavorites` **sudah ada**; Listen Later & Recently Added **belum** | Parsial |
| 12 | Global Concert Radar | Data event terstruktur berhenti di script Python; model app `NewsItem` terlalu tipis | Belum ada |
| 13 | Playback details & wrong-recording | MediaInfo + FormatEntity + AudioQuality + LyricsSyncType **sudah ada**; panel terpadu & aksi wrong-song belum | Parsial (fondasi kuat) |
| 14 | UX resilience & accessibility audit | Undo baru di Queue; kebijakan low-data Canvas ada; belum ada audit/UAT sistematis | Parsial tersebar |

## Temuan lintas-proyek (berlaku untuk semua step)

1. **Checkout tidak bisa build apa adanya.** 4 submodule kosong padahal `settings.gradle.kts`
   meng-include `:core`, `:lyrics:*`, `:morideobfuscator`. Bahkan implementasi LRCLIB
   (`moe.rukamori.archivetune.lrclib.LrcLib`) hidup di submodule `lyrics` — audit #3 dari
   checkout ini hanya separuh. **Step 0 wajib:** `git submodule update --init` + verifikasi build CI hijau.
2. **God files.** `MusicService.kt` 9.310 baris, `PlayerComponents.kt` 5.232, `MainActivity.kt` 3.559,
   `DatabaseDao.kt` 2.517. Hampir semua issue menyentuh file-file ini → risiko regresi tinggi, review ekstra.
3. **Coverage test tipis.** Hanya 15 file unit test (111 test), **0 instrumented test**.
   Area issue yang sama sekali belum teruji: Spotify resolver, Canvas, radio/discovery, news di app.
   Yang sudah teruji dan relevan: `QueueUndoTest`, `LyricsUtilsTest`, `FuzzyMatcherTest`, `ImportSongResolverTest`.
4. **`fallbackToDestructiveMigration()` aktif** di `MusicDatabase.kt` (bersama `UniversalMigration`
   untuk versi lama + jalur `SchemaTools.repairDatabaseFile`). Artinya migrasi yang salah **bisa menghapus
   library user diam-diam**. DB saat ini **versi 41** (27 file schema ter-export). Setiap schema baru
   (#1, #8, #11) wajib: bump versi, export schema baru, migration eksplisit, dan uji upgrade dari v41 —
   dilarang mengandalkan fallback.
5. **Toolchain bleeding-edge:** AGP 9.5.2, Kotlin 2.4.21, Gradle 9.9.2, Compose 1.14.0-alpha01,
   Material3 1.6.0-alpha01, Room 2.8.5. Varian build besar: 2 distribution (gms/foss) × 3 device
   (mobile/tv/automotive) × 4 ABI. Perubahan UI wajib dicek tidak merusak varian tv/automotive.
6. **Kebijakan non-destructive repo** (README): kode lama wajib dikomentari + dijelasin alasannya,
   lalu implementasi VoidTune di bawahnya (pola `[VoidTune Patch: ...]`). Berlaku untuk semua step.
7. **i18n:** 1.462 string Inggris, 47 direktori locale. Fitur baru wajib string resource (sudah ada
   pelanggaran kecil berupa `contentDescription` hardcode di source gms — jangan ditiru).
8. **Hygiene repo:** file kosong `div` & `div.blyrics--active` ter-track; `app/persistent-debug.keystore`
   ter-track (debug-only, risiko rendah, tetap dicatat). TODO/FIXME di Kotlin hanya 1 — utang teknis
   lebih banyak tersembunyi di god files daripada tertanda.
9. **News terikat branch non-default.** App mengambil news dari branch `VoidTune`
   (`NewsRepository.kt`), dan workflow sync mendorong `HEAD:VoidTune` — terverifikasi sinkron dengan
   `main` saat audit (ukuran metadata identik). Rencana #9–#12 harus menghormati kontrak ini, bukan mengasumsikan `main`.
10. **Klaim absolut di #1–#4 harus di-downgrade** menjadi target terukur (p50/p95 latency, match-rate
    pada sampel) mengikuti prinsip #5–#8/#13. "0ms / 99.9% / 100%" bukan acceptance criterion yang bisa diuji.

## Detail per issue

### #1 Persistent Room DB mapping — Parsial
- Sudah ada: `SpotifyPlaybackResolver.kt:28,32` — LRU `LinkedHashMap` maks 512 + `Mutex`; resolver versi
  VoidTune sudah punya fallback `FILTER_VIDEO` dan pemakaian di `SpotifyPlaylistQueue.resolveTrackEntries`
  (resolve paralel per-chunk). Preload satu track awal ada di `SpotifyPlaylistScreen.kt:291`.
- Gap: tidak ada entity `SpotifyYtMapping`/`spotify_yt_mapping` (0 hit), tidak ada L2 Room, tidak ada
  prefetch 3–5 track berikutnya yang sistematis, tidak ada test resolver.
- Gate: desain entity harus langsung menyertakan kolom yang dibutuhkan #2 (`isrc`, `matchScore`,
  `durationDiffSec`, `resolvedAt`) agar tidak migrasi dua kali; putuskan kebijakan invalidasi (usia/TTL,
  skor minimum) sebelum coding.

### #2 ISRC multi-tier — Parsial, satu asumsi belum terverifikasi
- Sudah ada: pencocokan fuzzy title+artist+duration di `SpotifyMapper` (dengan cache normalisasi 256),
  fallback `FILTER_VIDEO` di resolver. ISRC memang sudah dikenal codebase di jalur lain
  (`ModuleDownloadRepository`, music-recognition) — tapi **bukan** dari metadata Spotify.
- Gap: model `SpotifyTrack.kt:14` tidak punya field `isrc`; pencarian `external_ids` = 0 hit di seluruh repo.
  Issue mengklaim ISRC tersedia dari "Spotify Desktop GraphQL" — **bentuk payload GQL track belum pernah
  dibuktikan berisi ISRC**; parser saat ini bahkan menangani dua bentuk durasi (flat REST vs nested GQL).
- Gate sub-step 1a sebelum coding Tier 1: tangkap & dokumentasikan key objek track dari payload GQL/REST
  sesi sah (tanpa mencatat kredensial). Jika ISRC tidak ada di payload, Tier 1 harus diganti strategi lain
  (mis. lookup terpisah) — jangan dibangun di atas asumsi.

### #3 Trinity Experience — Fondasi besar sudah ada, risiko justru di permukaan yang jamak
- Sudah ada: modul `:canvas` (9 file) + `canvas/` di app (`SpotifyCanvasRepository`,
  `CanvasArtworkPlayer`, cache artwork), provider `LrcLibLyricsProvider` dalam rantai 15 provider di
  `LyricsHelper`, toggle `ArchiveTuneCanvasKey` + layar `CanvasSettings`, dan kebijakan metered/low-data
  (`CanvasModels.kt:25,38`). LRCLIB bukan satu-satunya jalur lirik — ada BetterLyrics, KuGou, dll.
- Gap/risiko: `CanvasArtworkPlayer` dipakai di **empat permukaan** (`PlayerComponents` ×2, `Thumbnail`,
  `V11PlayerContent`) — audit "simultan tanpa frame drop" harus mencakup keempatnya + varian immersive,
  bukan satu layar. Acceptance "tanpa frame drops" belum punya pengukuran baseline apa pun.
- Gate: ukur dulu (frame time / jank di device representatif) sebelum menyentuh player yang menurut
  #13/#14 sudah mulus. Ini issue verifikasi, bukan proyek bangun-dari-nol.

### #4 Two-way playlist teleportation — Belum ada
- Sudah ada: `ResolveSpotifyPlaylistDownloadsUseCase` (resolve track Spotify untuk diunduh),
  `SpotifyPlaylistQueue` untuk pemutaran. Pencarian clone/export ke Spotify = 0 implementasi.
- Gap: tombol "Clone to VoidTune Library", worker batch + progress notification, unduh playlist hasil
  clone offline, dan export balik ke akun Spotify.
- Gate: setelah #1+#2 stabil (clone massal adalah skenario terburuk resolver: playlist 100–300 lagu,
  risiko 429). Export ke Spotify perlu verifikasi scope izin playlist pada sesi yang sama seperti #6.

### #5 VoidRadio & Smart Blend (parent) — Belum ada, tapi masalahnya lebih sempit dari narasi issue
- `Spotify.recommendations()` (`Spotify.kt:1113`) terkonfirmasi **tanpa caller** (0 hit `.recommendations(`).
  Wrapper REST itu juga berbagi jalur `authenticatedGet` yang sama dengan endpoint lain yang berfungsi
  (`me/top/tracks`, `related-artists` di `Spotify.kt:1701`).
- Temuan audit yang mengubah estimasi: **sumber kandidat YouTube related sudah berjalan produksi** —
  `MusicService.kt:4033` mengambil `YouTube.next(...).relatedEndpoint` → `YouTube.related()` disimpan ke
  `RelatedSongMap`, dan `HomeViewModel` memakai pola yang sama untuk shelf similar-recommendations.
  Jadi #6 punya kandidat fallback yang sudah terbukti, bukan hanya hipotesis endpoint Spotify.

### #6 Candidate-source & bounded queue — Belum ada kerangka, kepingan fondasi tersebar
- Sudah ada: `RelatedSongMap` + query related, filter blocked-artist yang sudah diterapkan di queue
  (`MusicService.kt:4743,4845`, `Queue.kt:50`), pola paging `SpotifyPlaylistQueue` (finite).
- Gap: interface sumber kandidat bebas-provider, refill single-flight di bawah watermark, dedupe
  recording vs alternate-version, budget latency/repetisi terukur, dan seluruh acceptance test-nya.
- Gate: verifikasi endpoint Spotify dengan sesi sah **dan** formalisasi jalur YT-related yang sudah ada
  sebagai sumber pertama. Tanpa gate ini, #5/#7/#8 tidak boleh dikoding.

### #7 Mood & genre controls — Belum ada (jangan tertukar dengan browse page YouTube)
- Yang ada: `MoodAndGenresArtworkRepository` + halaman explore YouTube (artwork mood/genre bawaan).
  Tidak ada pengendali mood sesi, include/exclude genre user, evidence/confidence, atau eval set.
- Gate: prototipe label & perilaku reset ditinjau aksesibilitas dulu; dataset evaluasi ID/JP/campuran
  adalah prasyarat pemilihan model — bukan pekerjaan coding pertama.

### #8 On-device feedback & privacy — Fondasi lebih kuat dari kesan issue-nya
- Sudah ada: entity `Event` (lag, timestamp, playTime) yang ditulis `MusicService`, agregat `PlayCountEntity`,
  `clearListenHistory()`, paket `privacy/` (`ListeningStatsRepository.reset()` + `ResetListeningStatsUseCase`),
  UI reset di `PrivacySettings`, serta **blocked-artist penuh** (kolom `blockedAt`, DAO menyaringnya di banyak
  query, filter diterapkan di Home/Genre/Queue).
- Gap: tidak ada feedback store (like/dislike/block per-track — block baru level artist), tidak ada
  pemisahan sinyal sesi vs long-term, dan **tidak ada retensi bounded** — tidak ditemukan pruning pada
  tabel `event` selain hapus manual/total. Ranking masih apa adanya (quickPicks SQL + related), belum ada
  baseline/budget kuantitatif.
- Gate: definisikan skema sinyal sebelum menambah tabel (sekali migrasi dengan #1 bila memungkinkan),
  plus kebijakan retensi event (mis. cap jumlah/baris) yang diuji migrasinya.

### #9 Artist Radar / #10 Release Radar — Belum ada di app; pipeline news adalah fondasinya
- Sudah ada: pipeline Python (`tools/sync_music_news.py`, 440 baris, 33 test hijau) menghasilkan
  `news/metadata.json` + `news/content/*` (1.623 item), termasuk listing event
  promoter resmi dengan tanggal/venue/status terstruktur **di dalam script**, lalu diratakan menjadi Markdown.
- Gap app: `NewsItem` hanya punya `id/Title/Description/ImageURL/Important/Author/Date`. Tidak ada asosiasi
  artist, identitas rujukan lintas-provider, follow-state, heard-state, atau deep-link rilis.
- Gate: perluasan skema terjadi di pipeline (sumber data terstruktur), bukan parsing Markdown di app.
  Identitas artist mengikuti aturan issue: jangan join hanya dari display name.

### #11 Living Library & Listen Later — Parsial, lebih maju dari yang issue-nya kira
- Sudah ada: shelf `keepListening` (HomeScreen:641, `KeepListeningSection`) dan `forgottenFavorites`
  (`DatabaseDao.kt:714`, "long time no play" versi liked songs), quick picks dari riwayat 14 hari terakhir,
  serta query `recentSongs`/`mostPlayedSongs`.
- Gap: tidak ada entitas/aksi **Listen Later** (= 0 hit), tidak ada "Recently Added" berdasarkan timestamp
  library-add, dan semantik *resume* (album/playlist belum selesai) belum terdefinisi — `keepListening` saat
  ini berbasis lagu terbanyak/terbaru, bukan posisi dengar yang belum selesai.
- Gate: audit definisi shelf yang ada dulu agar tidak menduplikasi permukaan; fitur baru = perluas, bukan paralel.

### #12 Global Concert Radar — Data structured berhenti di pipeline
- Sudah ada: script mengekstrak `eventStatus`, nama venue, dan baris tanggal dari schema JSON-LD promoter
  (Frontier Touring), menandai tanggal tampil sebagai "first observed", dan menolak tanggal lampau/host tak dikenal
  (test `test_no_schema_does_not_fake_events` hijau). 1.623 konten event di `news/content/event_*`.
- Gap: karena diratakan ke Markdown, app tidak bisa membedakan tanggal publikasi vs event vs ticket-sale,
  tidak ada status postponed/cancelled terstruktur, tidak ada save-event/calendar export.
- Gate: model data event dibuat di pipeline (kolom terstruktur di `metadata.json`/sidecar), baru UI.
  Aturan issue dipertahankan: hilang dari homepage ≠ cancelled; kota manual tanpa GPS wajib.
  (Kontrak branch `VoidTune` pada temuan lintas-proyek no. 9 berlaku apa adanya.)

### #13 Playback details & wrong-recording — Fondasi data sudah siap, tinggal permukaan & aksi
- Sudah ada: `MediaInfoData` (format itag/mime/codec/bitrate/sampleRate + details modul), `FormatEntity`
  dengan `sourceName/sourceId/streamVariant` dan label codec, preferensi `AudioQualityKey` (kualitas yang
  **diminta**), `LyricsSyncType.WORD/PLAIN` + `LyricsUtils.hasWordSyncedLyrics`, metadata track Spotify
  (explicit, album, durasi) yang menempel di `MediaMetadata` hasil resolver.
- Gap: belum ada panel "detail pemutaran" terpadu yang membedakan requested vs reported, belum ada label
  versi rekaman berbasis bukti, belum ada aksi wrong-song dengan invalidasi cache + revert.
- Gate: aksi wrong-recording harus dirancang bersama #1 (invalidasi = hapus baris mapping + L1) dan #2
  (re-resolve dengan tier berbeda). Jangan mengarang label lossless/bit-perfect — `codecLabel()` yang ada
  sudah membedakan dengan benar, pertahankan pendekatannya.

### #14 UX resilience & accessibility — Parsial tersebar, belum pernah diaudit sistematis
- Sudah ada: undo pada queue (`Queue.kt:132` + `QueueUndoTest` 4 test), `rememberLazyListState` tersebar luas
  (102 titik — perilaku restore lintas process-recreation belum terverifikasi per layar), kebijakan
  low-data/metered khusus Canvas, `contentDescription` di 1.794 titik.
- Gap: undo hanya di queue (bukan save/remove lain), tidak ada inventaris state loading/empty/offline/error
  yang terstandar terbukti, tidak ada pengujian font besar/screen-reader/reduced-motion, tidak ada baseline
  startup/frame/memory untuk dibandingkan.
- Gate: jalankan sebagai audit per-surface yang disentuh tiap step (bukan big-bang di akhir); setiap gap
  terverifikasi dicatat sebelum diperbaiki, sesuai teks issue-nya sendiri.

## Urutan eksekusi step-by-step (hasil audit)

| Step | Isi | Gerbang sebelum lanjut |
|------|-----|------------------------|
| 0 | Init submodule, pastikan build CI hijau untuk branch kerja, catat baseline | Build hijau; tidak ada perubahan kode |
| 1 | **#1 + #2** resolver persisten (didahului verifikasi payload ISRC = sub-step 1a) | Migrasi v41→v42 teruji fresh+upgrade; tidak ada destructive fallback yang terpicu; match-rate terukur pada sampel |
| 2 | **#6** verifikasi sumber kandidat (Spotify REST + formalisasi YT-related) → membuka #5 | Perilaku 401/403/429/empty tercatat; fallback terbukti jalan |
| 3 | **#3** audit runtime Trinity di 4 permukaan player + baseline jank | Laporan terukur; hanya gap terverifikasi yang diperbaiki |
| 4 | **#13** panel detail + wrong-recording (di atas fondasi MediaInfo, invalidasi via #1) | Label quality jujur (requested vs reported); revert bekerja |
| 5 | **#4** clone playlist dua arah | Clone 100 lagu tanpa 429 tak terkendali; progress terlihat; offline works |
| 6 | **#8** feedback store + retensi bounded (di atas Event/PlayCount/blockedAt) | Migrasi teruji; reset terbukti menghapus; tidak ada data keluar perangkat |
| 7 | **#7** mood/genre controls | Eval set ID/JP ada; label lolos review aksesibilitas |
| 8 | **#5** VoidRadio penuh (parent, setelah #6+#7+#8) | Budget p50/p95 & repetisi terpenuhi lawan baseline |
| 9 | **#11** Living Library: Listen Later, Recently Added, semantik resume (perluas shelf existing) | Query terprofil; tanpa regresi startup |
| 10 | **#9 + #10** Artist/Release Radar (skema pipeline dulu, UI kemudian) | Identitas artist stabil; tanggal kosong tetap unknown |
| 11 | **#12** Concert Radar (model event terstruktur di pipeline → save/calendar) | Timezone & status change dari sumber eksplisit terverifikasi |
| — | **#14** berjalan paralel per surface di setiap step | Checklist per surface terisi sebelum step dinyatakan selesai |

## Yang belum bisa diverifikasi dalam audit ini

- Compile & unit test Android (tidak ada JDK/SDK di sandbox) — wajib di Step 0.
- Perilaku runtime apa pun: entitlement endpoint Spotify, ketersediaan ISRC di payload GQL,
  frame-drop Canvas, restore scroll lintas process death. Semuanya berstatus hipotesis terstruktur
  sampai diukur di device/sesi sah.
- Isi submodule `lyrics`/`core` (provider LRCLIB dkk.) — audit #3 selesai dari sisi app saja untuk saat ini.

*Dokumen ini adalah snapshot audit. Setiap step wajib memperbaruinya bila temuan baru muncul.*

---

## Addendum — keputusan build & Step 1 dikerjakan (2026-12-25)

- **Build sepenuhnya via GitHub Actions**: perubahan kode diuji dengan membuka PR ke `main`
  (workflow `build_pull_request.yml` trigger semua PR + `submodules: true`). Tidak ada lagi gate
  "build lokal hijau" di Step 0 — gate-nya adalah run CI pada PR step tersebut.
- **Step 1 (#1 + #2) diimplementasikan**: entity `SpotifyYtMapping` (schema v42, jalur upgrade
  `UniversalMigration` 41→42; JSON schema v42 menyusul dari hasil compile pertama), query DAO,
  resolver L1→L2→network dengan TTL 90 hari dan `invalidateMapping()` untuk kebutuhan #13 nanti,
  field ISRC pada `SpotifyTrack` (`external_ids` REST + ekstraksi GQL defensif multi-key),
  `SpotifyMapper.normalizeIsrc`, Tier 1 dengan gate durasi ≤2s + skor fuzzy ≥0.85 sebelum skor 1.0
  diklaim, dan pemanggilan `preloadNextTracks(3)` yang sebelumnya dead code.
  Berkaitan dengan catatan #1 di atas: entity ditambah kolom snapshot metadata YouTube karena
  enam kolom identitas saja tidak cukup untuk merekonstruksi `MediaMetadata` tanpa jaringan.
- **Hasil CI (PR #15)**: run pertama `51779678711` gagal satu error —
  smart-cast pada `SongItem.duration` (property modul `:core`) di resolver; diperbaiki dengan
  pola `?.let` (commit `9829043`). Run kedua `51780378081` **sukses 13m9s**: compile Kotlin,
  KSP Room (entity+DAO v42), R8 release `assembleGmsMobileUniversalRelease`, upload APK.
  Catatan: workflow ini hanya menjalankan `assemble`, jadi unit test baru
  (`SpotifyMappingTest`) **belum** dieksekusi CI mana pun — perlu run `testDebugUnitTest` di
  lingkungan ber-JDK atau workflow khusus pada step berikutnya.
- **Belum terverifikasi** hingga UAT device: apakah payload GQL Spotify sesi sah benar-benar
  membawa ISRC di salah satu key yang diprobe. Bila tidak, Tier 1 tidak akan pernah berjalan
  (fallback fuzzy tetap bekerja) dan strategi pengganti perlu diputuskan pada Step 1b.
  Upgrade DB v41→v42 di device nyata juga masih menunggu UAT.

## Addendum — Step 2 (#6) dikerjakan (2026-12-25)

- **Koreksi temuan audit dari Step 2**: radio YouTube (automix + infinite queue
  `AutoLoadMore` + rekomendasi seamless di MusicService) **sudah ada dan berjalan**.
  Cakupan #6 yang benar-benar belum ada adalah jalur kandidat Spotify dan
  formalisasi batas-batasnya. Maka Step 2 tidak membangun radio paralel, melainkan:
  paket baru `radio/` berisi `RadioCandidateSource` (interface bebas-provider),
  `YouTubeRelatedCandidateSource` (pola related yang sudah terbukti, diformalkan),
  `SpotifyRecommendationsCandidateSource` (caller pertama `Spotify.recommendations()`
  dengan klasifikasi outcome 401/403/429/empty + latency yang dicatat sebagai
  hitungan saja, cooldown 5 menit setelah kegagalan terklasifikasi, resolusi lazy
  via #1/#2), `CompositeRadioCandidateSource` (fallback berurutan), dan
  `RadioRefiller` (single-flight mutex, dedupe identitas konservatif
  — judul+artist sama hanya didedupe bila durasi ≤2s, history terbatas 200,
  cap per-artist).
- **Integrasi**: `VoidRadioQueue` (`playback/queues/`) adalah `Queue` biasa
  (`isRadio=true`) sehingga refill generik `MusicService.extendExplicitQueue()`
  + `filterPlaybackContent` (explicit/video/blocked) langsung berlaku tanpa
  menyentuh god file. Titik masuk UI satu item kondisional di PlayerMenu
  ("VoidRadio from this track", hanya bila track berjalan memiliki Spotify seed);
  radio automix seamless bawaan tidak diubah.
- **Batas Step 2**: perilaku entitlement endpoint Spotify tetap belum terverifikasi
  secara nyata (butuh sesi sah di device) — yang terimplementasi adalah mesin
  verifikasi + fallback-nya. UI mood (#7), feedback (#8), dan radio penuh (#5)
  tetap step berikutnya sesuai rencana.
- **Hasil CI Step 2**: run `51782443062` **sukses 16m35s** pada percobaan pertama
  (compile paket `radio/`, `VoidRadioQueue`, entri PlayerMenu, R8 release, upload APK).
  Unit test `RadioRefillerTest` tetap belum dieksekusi workflow `assemble` — sama
  seperti `SpotifyMappingTest`, verifikasinya menunggu run `testDebugUnitTest` di
  lingkungan ber-JDK atau workflow khusus.

## Addendum — Step 3 (#3 audit) + Step 4 (#13) dikerjakan (2026-12-25)

- **Step 3 = audit statis Trinity, tanpa perubahan kode player** (pengukuran jank
  membutuhkan device; player yang sudah mulus tidak ditulis ulang):
  - `CanvasArtworkPlayer`: ExoPlayer khusus per permukaan, `REPEAT_MODE_ONE`,
    watchdog stall (cek 1s, timeout 5s → fallback), gating lifecycle `STARTED`,
    pause/resume mengikuti playback. Dipakai di **5 permukaan**
    (PlayerComponents ×2, Thumbnail, V11PlayerContent, ImmersivePlayerScreen).
  - Kebijakan jaringan Canvas sudah menghormati `wifiOnly` dan `lowDataMode`
    terhadap koneksi metered (`CanvasModels.networkAllowed`); **tidak ditemukan
    gate battery-saver khusus OS** — dicatat sebagai gap kandidat #14.
  - Lirik & Canvas adalah **layar terpisah** (LyricsScreen vs permukaan player),
    bukan overlay simultan harfiah seperti bunyi acceptance #3. Ini keputusan
    desain yang sudah berjalan; mengubahnya jadi overlay adalah redesign —
    ditunda sebagai keputusan produk, bukan perbaikan diam-diam.
  - LRCLIB adalah 1 dari 15 provider dengan preferensi provider pilihan user;
    nama provider lirik sudah ditampilkan UI (`LyricsSourceLabel`), jadi
    eksposur sumber lirik di #13 sebagian sudah ada. Label word-sync vs
    line-sync sebagai teks belum terekspos (gap tercatat).
- **Step 4 (#13)**: MediaInfo kini menampilkan **Requested quality** (preferensi
  `AudioQuality`, dibaca ViewModel dari DataStore) terpisah dari baris format
  stream-actual, plus **Stream source/variant** yang sebelumnya dibuang saat
  pemetaan `FormatEntity → MediaInfoFormat`. Aksi **Wrong version** di PlayerMenu
  (khusus track berspotify-seed) bersifat toggle flag/restore: flagging membatalkan
  pemakaian mapping tanpa menghapusnya, tap kedua memulihkan;
  selalu mencatat sinyal `WRONG_VERSION` on-device. Tidak ada label
  lossless/bit-perfect baru yang dikarang dari preferensi.
- **Fondasi schema v43** (satu bump untuk tiga additive change): kolom
  `spotify_yt_mapping.flaggedAt`, tabel `listen_later`, tabel `radio_feedback`.
  Termasuk di dalamnya fondasi #8: `RadioFeedbackRecorder` (bind seperti resolver,
  fail-open), eksklusi feedback di `RadioRefiller`/`VoidRadioQueue`,
  retensi event terbatas 5.000 baris di dalam transaksi insert history,
  dan reset privasi kini ikut menghapus feedback. UI Listen Later menyusul
  di Step 9.

## Addendum final — Step 5 s/d 11 selesai dieksekusi (2026-12-25)

Semua batch terverifikasi CI (assemble release + R8) di branch ini:
A `51785035329` GAGAL (signature `dataStore.get` — `AudioQualityKey` adalah
`Key<String>`; diperbaiki ke pola `preferences[key].toEnum(AUTO)`),
B `51785827800` GAGAL (edit paralel satu file saling menimpa — semua edit
hilang dipulihkan berurutan + inventaris simbol sebelum push),
C `51786707077` SUKSES, D `51788579663` SUKSES, E `51790014160` SUKSES.

- **Step 5 (#4, dua arah)**: tombol **Save local copy** di header playlist
  Spotify → resolve semua track (konkurensi terbatas 4, pola yang sama
  dengan unduhan playlist) → simpan lagu + playlist lokal baru dalam satu
  transaksi Room. Playlist sumber tidak pernah diubah (copy, bukan sync).
  Arah balik (export playlist lokal ke Spotify) belum dibangun.
- **Step 6 (#8)**: aksi eksplisit di SongMenu — **Dislike / Block track /
  Block artist** dengan konfirmasi toast; tercatat on-device lewat
  `RadioFeedbackRecorder` dan dihormati `VoidRadioQueue` saat refill.
  Skip TIDAK pernah direkam sebagai sinyal. Retensi history 5.000 baris
  + reset privasi ikut menghapus feedback sudah tayang di Batch A.
- **Step 7 (#7) TIDAK dibangun — gate belum terpenuhi**: API browse
  mood/genre berada di submodule `:core` yang tidak dapat diverifikasi
  dari lingkungan ini, dan acceptance issue mensyaratkan evaluation set
  ID/JP/campuran + label lolos a11y-review sebelum UI. Membangun UI di
  atas API yang belum terverifikasi akan menjadi tebakan; fondasi yang
  dibutuhkan (jalur browse `youtube_browse/{browseId}`) sudah ada.
- **Step 8 (#5) parsial**: fondasi #6 + entri PlayerMenu "VoidRadio from
  this track" sudah tayang (Step 2). Radio seamless penuh ditunda secara
  sadar: `MusicService.recommendationQueue` bertipe `YouTubeQueue?`, dan
  memaksakannya berarti menulis ulang jalur di god-file 9.310 baris —
  bertentangan dengan batasan kerja hati-hati. Increment berikutnya yang
  aman: queue radio berbahan seed artis/album setelah reverse-lookup
  mapping tersedia.
- **Step 9 (#11)**: toggle **Save to Listen Later** di SongMenu (terpisah
  dari liked/inLibrary), layar **Listen Later** (route `listen_later`,
  urut bookmark terbaru, play/shuffle, long-press menu) dan tile
  quick-access di Library. Recently Added berbasis timestamp dan resume
  semantik asli masih parsial (fondasi `addedAt` kini ada).
- **Step 10 (#9/#10)**: NewsItem kini mengekspos field terstruktur yang
  sudah lama di-emit pipeline (`Category`, `SourceURL`, `SourceKind`,
  `DateNote`, `EventDates`) dan kartu berita menampilkannya (chip
  kategori + baris tanggal event). Identitas artis/follow/heard-state
  masih belum ada — itu butuh schema penyimpanan baru, bukan sekadar UI.
- **Step 11 (#12)**: pipeline kini juga meng-emit `EventItems`
  (Date+Venue+Status per tanggal, dari JSON-LD MusicEvent yang sama);
  app menampilkan status non-scheduled (Postponed/Cancelled) secara
  eksplisit. Test Python 34/34 hijau lokal. Batas jujur: tanggal on-sale
  tiket tidak di-emit sumber saat ini (offers tidak diparsing), jadi
  tidak dikarang; `DateNote` tetap menegaskan tanggal app = first-observed,
  bukan tanggal konser/pengumuman.
- **#14 (paralel)**: tercatat sebagai gap terukur — tidak ada gate
  battery-saver khusus Canvas; layar baru mengikuti pola komponen expo
  yang ada (semantics label dari `MediaDetailAction` bawaan).

Sisa utang yang sama seperti sebelumnya: unit test Kotlin belum
dijalankan CI manapun (workflow hanya assemble); schema `42.json`/`43.json`
belum ter-commit (UniversalMigration yang menangani upgrade); seluruh
verifikasi runtime (ISRC Tier-1, entitlement recommendations Spotify,
migrasi v41→v42→v43, clone/feedback/listen-later di device) menunggu UAT.

## Addendum 2026-12-26 — Shape normalization (Spotify shape language)

Aturan bentuk pelengkap selesai diterapkan di seluruh core UI
(tiga commit di PR #15, semua CI hijau):

- `08742e2` Settings core: header blobs, Highlight glyphs, avatar
  profil, banner glyphs, badge submenu Preference → Circle statis.
- `ea7f961` Semua submenu Settings (16 file): MusicTogether (30 titik),
  CanvasSettings (termasuk penghapusan `restingShape()` per-provider),
  LocalSong scan stages, About, Icon (tile ikon tetap Square — geometri
  launcher asli), Storage, PalettePicker, MediaNotification,
  Experimental, AppUpdate phases, AndroidAuto, Modules, ThemeStudio,
  Update, Account, ModuleDetails.
- `4335e1e` Di luar Settings (35 file): Stats, History, kluster Search,
  Player/PlaybackError, menu & dialog, MusicRecognition stages,
  LocalSong/Library (view SONGS→Square, ALBUMS→Square, ARTISTS→Circle
  mengikuti semantik Spotify), Downloads, Onboarding, siluet
  Home/Library (ukuran TIDAK diubah).

Prinsip: bentuk dekoratif matahari/bunga/kelopak/cookie dihapus;
diferensiasi status/kategori dibawa ikon, warna, dan ukuran. Yang
sengaja dipertahankan: **AOD & custom AOD** (`AodShapeUtils.kt`,
instruksi eksplisit user), **Heart** untuk Liked Songs (semantik),
**Pill/Square** pada geometri artwork/tile. Satu-satunya sisa
penyengaja di luar itu: `WidgetDesign.kt` — `WidgetArtShape`
(Cookie/Clover/Arch) adalah pilihan user di setting widget, menunggu
keputusan user apakah ikut dinetralkan.
