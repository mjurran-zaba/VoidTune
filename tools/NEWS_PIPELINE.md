# Music discovery publisher — local Stage A

Run: `python -m unittest discover -s tools/tests -v`, then `python tools/sync_music_news.py --dry-run`. Omit dry-run to update local news files. No Android source modification is required. This checkpoint is prepared for publication to main and the app-facing VoidTune branch.

## Verified sources in this checkpoint

12 RSS/Atom feeds plus one public structured-data adapter. Newly added global concert coverage:
- Creativeman official RSS: https://www.creativeman.co.jp/feed/ (Japanese-language promoter announcements).
- Pollstar: https://news.pollstar.com/feed/ (live entertainment trade reporting, not an official promoter calendar).
- Frontier Touring: https://www.frontiertouring.com/ public MusicEvent JSON-LD; group upcoming dates into at most 25 tour cards. Exact CMS hostname emitted upstream is mapped to the official public domain. Two sample public links returned HTTP 200. This is a homepage subset, not a complete tour database. No country inferred from inconsistent upstream address fields.

Last local run: 153 total catalog cards; metadata 102603 bytes. 21 fixture tests pass. These counts are a snapshot, not a completeness/performance guarantee.

## Truth and compatibility boundaries

- Dates on ordinary feed items are upstream publication timestamps. Missing/unparseable dates skip entries.
- Frontier card Date means first observed by VoidTune, labelled in article and DateNote. EventDates are separate; article includes venue/status as supplied. The existing APK only knows legacy fields, so do not assume special date badges/category filters appear.
- No claim that a promoter is statistically the most active. No measured global activity ranking exists yet.
- Regions not comprehensively covered: Latin America, Africa/Middle East, continental Europe. Live Nation, AEG, FKP Scorpio, Destroy All Lines homepages were reachable, but their inspected homepages did not provide a ready MusicEvent/RSS path used by this adapter. AEG `/feed/` returned HTML, not RSS. Not integrated; no bypass or private API used.
- A successful Frontier snapshot replaces its prior subset; absence is NOT a cancellation claim. On fetch/parser failure, preserve prior cards, with their original first-observed dates. Past EventDates retire cards. Website availability does not establish data reuse rights; check source terms before publication.
- Keywords/categories filter mixed feeds conservatively, not semantically. False positives/negatives remain. Exact normalized title and canonical URL dedupe is not semantic story clustering.
- Videos are posters plus external watch links, not video thumbnails/autoplay. Feed bodies are excerpts, not full-article scraping.
- 30-day news retention, 35-card/source and 200-card global cap. Failed-source items can survive retention, within caps; preserve original dates. Active event listings may survive beyond 30 days.
- Legacy future devlog dates are normalized once to first migration time, explicitly marked unknown original date. Pinned status uses Important, already supported in read-only inspected APK.
- Content files are written before atomic metadata replacement. Old content files deliberately retained for cached catalogs; artifact pruning needs a separate safe retention policy.
- No IG login/session, paid API or secret required. Standard library only.

## Read-only Android inspection

NewsViewModel sorts Important then Date; NewsScreen renders all state.items in LazyColumn, without a take/limit. Repository downloads one complete JSON catalog. NewsItem has no video renderer or pagination contract. No Android load/performance test has been run for enlarged catalogs.

## Remaining release gate

Publication authorized by the user; local tests and scoped diff checked. Source terms/reuse review and ongoing source monitoring remain operator responsibilities. No core/APK edits. Upcoming-event ranking, additional territories, structured reschedules/cancellations and broader official promoter adapters remain unfinished.
