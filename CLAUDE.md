# Recon — personal OSINT toolkit (Android)

Android-only, Kotlin + Jetpack Compose, Material 3 Expressive. Package `vip.ringling.recon`.
minSdk 29, target/compileSdk 37. Replaces an earlier Python desktop project (reference only for
endpoints/logic; its `offender_registry.py` is NOT in this repo — inspect the live Idaho forms).
Private, sideloaded app. Repo: the GitHub repo this was cloned from (its owner is deliberately not named in the source: CI passes it as `GITHUB_REPOSITORY`, which becomes `BuildConfig.UPDATE_REPO` and drives in-app updates and the User-Agent; local builds leave it empty). Work branch: `claude/busy-pascal-nd1y36`.

## Process rules
- **Phase 1 (done, approved):** scaffold, design system, four tab screens + detail, committed screenshots.
- **Phase 2 (in progress):** breach, identity, domain modules DONE and fixture-tested; Room history and
  Keystore-encrypted keys DONE; Idaho registry adapter DONE (live-inspected 2026-10-14).
- Commit in small steps. No PR unless asked.
- **No API keys exist in the environment and none may ever be committed.** Keys are entered in
  Settings at runtime (Keystore-backed encrypted storage, never plaintext, never logged, masked with
  reveal toggle). Test every module's parsing/error handling against saved fixtures + MockWebServer;
  the user does live checks on their phone.
- Release APKs are signed only with the private release key from GitHub Actions secrets (`RELEASE_KEYSTORE_B64`,
  `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`). There is no fallback key: without them the
  release build fails. Never commit a keystore. Debug builds use the standard local debug key.

## Environment / build
- Cloud container, no emulator, no KVM. Android SDK at `/opt/android-sdk` (`local.properties` is
  gitignored; set `ANDROID_HOME=/opt/android-sdk`). JDK 21 is required (Robolectric's SDK 36/37 sandboxes refuse JDK 17), Gradle wrapper 9.8.1, AGP 9.4.1
  (built-in Kotlin — no `kotlin-android` plugin), Hilt 2.60.1, KSP.
- Network allowlist needed: dl.google.com, maven.google.com, services.gradle.org,
  plugins.gradle.org, repo1.maven.org, fonts.google.com. `repo.maven.apache.org` often returns 429, so
  `settings.gradle.kts` uses `repo1.maven.org`. If a build fails with 429, just retry.
- Verify: `./gradlew assembleDebug testDebugUnitTest`. APK: `app/build/outputs/apk/debug/app-debug.apk`.
- Screenshots: Roborazzi on Robolectric (JVM). `./gradlew recordRoborazziDebug` writes PNGs to
  `docs/screenshots/` (committed for review): phone (411x914dp) and Pixel Fold unfolded
  (841x701dp), dark + light.
- CI: `.github/workflows/ci.yml` runs on every PR and non-main push (read-only token, no secrets): gitleaks over the history
  (`.gitleaks.toml`), Gradle wrapper validation, `assembleDebug lintDebug testDebugUnitTest`. `build.yml` builds on every push
  to `main`, signs with the release key from secrets, and publishes the rolling pre-release tagged `latest`. Every action is
  pinned to a commit SHA (Dependabot bumps them weekly, `.github/dependabot.yml`).
- Lint: existing warnings live in `app/lint-baseline.xml`; `warningsAsErrors` makes any new one fail. Regenerate only on purpose
  (`./gradlew updateLintBaseline`) and review the diff.

## Design (top priority — must not look like a default template)
- Dark-first, true-black AMOLED surfaces; optional Material You dynamic color toggle (off by default).
- Accent palette: "volt" acid lime primary; severity colors: clean = mint-teal, info = azure,
  exposed = coral. Not default purple.
- Design system "Recon // Signal" (see Signal section): Instrument Serif (titles, numerals), Geist (body), Geist Mono (labels, values, tags), all bundled in `res/font` (OFL licenses in `docs/fonts`).
- Motion: expressive spring specs, shared-element transition list→detail, predictive back, haptic on
  scan complete, shimmer skeletons, animated risk-score rings.
- Home: single smart search field, auto-detects email/phone/username/domain/ZIP, overridable
  type chip, runs relevant modules in parallel, streams results as each finishes.
- Results: cards grouped per module, severity chips (clean/info/exposed), tap → detail;
  copy / share / export JSON.
- Bottom nav Home, Scan, History, Settings (rail on medium+). WindowSizeClass adaptive; list-detail on
  expanded widths (Pixel Fold unfolded must look intentional).
- A11y: 48dp targets, AA contrast, font scaling.

## Architecture
- Single Gradle module `:app`, layers `ui/` `domain/` `data/`. ViewModel + StateFlow, Hilt,
  coroutines/Flow, Navigation Compose.
- Every source implements `OsintSource` (id, supportedInputTypes, `suspend fun run(input): Flow<Finding>`).
  Normalized `Finding`: module, title, detail, severity, url, raw. Add modules without UI changes.
- OkHttp + kotlinx.serialization, Jsoup, Room (history with clear-all + per-item delete).
- Everything on-device, no backend.

## Modules
1. **Breach**: HIBP v3 for email (`hibp-api-key` header, required user-agent, honor 429 `Retry-After`);
   LeakCheck with key, falling back to its public endpoint without a key.
2. **Identity**: username via bundled curated JSON site list (URL template + detection method),
   concurrent with a rate limit. Email/phone registration checks = small curated set, each hit has a
   confidence level.
3. **Domain**: Cloudflare DoH for A/AAAA/MX/NS/TXT; SPF, DMARC (flag missing / p=none), DKIM common
   selectors, BIMI, MTA-STS; subdomains via crt.sh; RDAP instead of WHOIS. Passive only — no port scanning.
4. **Offender registry**: per-state adapter interface, Idaho first (apps.isp.idaho.gov/sor_id: ZIP/city/
   county search + detail page, Jsoup). Live per-query only; **never bulk-cache or compile lists**
   (Idaho Code 74-120). Show the legal notice before results.

## Registry detail (photos / map / distance) — added 2026-10-15
- Per-entry data: thumbnail + full photo URLs (`/sorFiles/photos/...`), coordinates parsed from the registry's OWN map page
  (`jsp/sor_map_display.jsp`, `google.maps.LatLng(lat, lng)`; no third-party geocoder ever sees an address), offense list, status,
  last-registered. Tags: adult/juvenile database, "Non-compliant" (status NON COMP), "Multiple convictions" (≥2 distinct conviction
  dates). The registry has NO recidivism field — "repeat offender" is only inferred from dates and the UI says so. NON COMP or multiple
  convictions → severity EXPOSED.
- `Finding` gained optional `geo`, `imageUrl`, `imageLargeUrl`, `tags` (generic, any module can use them).
- Photos/tiles: Coil with memory cache only (`diskCache(null)` in `ReconApp`, plus per-request DISABLED). Map = own OSM raster-tile slippy map
  (`ui/map/TileMap.kt`, math in `domain/Geo.kt`, attribution shown). Screenshot tests set `LocalImagesEnabled=false` so renders are offline.
- Location (`data/location/UserLocation`): FINE/COARSE runtime permission, in-memory only, never persisted/logged/sent; used for distances,
  nearest-first sorting and the "you" dot. Tile requests reveal the viewed AREA to OpenStreetMap (not identity).
- Map (`ui/map`): street = OSM tiles, satellite = Esri World Imagery (`…/World_Imagery/MapServer/tile/{z}/{y}/{x}`, attribution "Imagery © Esri, Vantor, Earthstar Geographics"); layer choice persisted in settings (`mapSatellite`) and provided via `LocalMapLayer`. Full-screen map = `FullscreenMap` dialog (pin → summary card → Details). Registry card shows 6 rows + "Show all N results".
- Registry findings can't be exported (`Export.exportable`): no Export JSON button, excluded from export-all; still stripped from history.
  Copy/Share of a single record remains.

## Breach detail + map camera (added 2026-10-15)
- `Finding` also has `facts: List<Fact>` (label/value table in the detail screen) and `hotTags`. HIBP breach findings carry description (HTML stripped),
  dates, counts, domain, verified/sensitive/spam/malware flags, logo, data-class tags and derived advice (`BreachAdvice`); paste findings list each paste;
  LeakCheck findings list every source+date and which FIELDS were exposed. **Leaked credential VALUES are never stored and never enter a `Finding`** (v2 entries
  contain them; the mapper reads only source names/dates/field names — tested). The one place they are shown is "Show what leaked", see below.
- LeakCheck keyed v2 (paid; user has a key): parsed tolerantly into per-leak detail (source name/date, per-leak FIELD NAMES, unverified/combo/passwordless flags, `quota`). Shape is from LeakCheck's docs and NOT verified live (no key in the cloud env). The finding's RAW section shows the response with every string masked, so the user can paste a real shape for me to fix parsers + fixture. Values (passwords, emails, IPs…) are never extracted. The reveal path (`LeakReveal`) is separate, see below.
- Map camera: pins stream in while a search runs, so the camera only auto-fits until the user pans/zooms (`userMoved`); pinch zooms around the fingers,
  double-tap zooms in, and inline maps claim two-finger gestures only (one finger scrolls the page) — `oneFingerPan=true` only in the full-screen map.

## In-app updates (added 2026-10-15)
- Settings → Updates (+ a quiet launch-time check and snackbar when a token is set). Source = the rolling `latest` GitHub release.
  The repo is public, so no token is needed. A fine-grained GitHub token (this repo, **Contents: read**) under Settings → API keys
  (`ApiKeyId.GITHUB`, Keystore-encrypted like the others) is optional and only raises the rate limit. Token only goes to api.github.com; OkHttp drops it on the storage redirect (tested).
- CI writes `build: <run number>` and `sha256: <hex>` lines into the release body; `versionCode` = `GITHUB_RUN_NUMBER` (local builds = 1).
  The app compares build vs `BuildConfig.VERSION_CODE`, downloads to `cacheDir/updates/Recon.apk`, verifies size + SHA-256 (bad file deleted),
  then refuses the APK unless its signing certificate SHA-256 equals the installed app's (`SigningCheck`), and installs via `PackageInstaller`
  (needs REQUEST_INSTALL_PACKAGES / "Install unknown apps" for Recon). The release key must never change or updates stop installing.
- Code: `data/update/{UpdateRepository,ApkInstaller,UpdateManager}.kt`; tests `UpdateTest` (MockWebServer; release JSON fixture authored from GitHub docs).
- Local/dev APKs have versionCode 1, so they can't update over a CI build; always install the release build first.

## Phone intel (added 2026-10-15)
- `ModuleId.PHONE`, `data/sources/phone/`: offline libphonenumber analysis (region, carrier, line type, formats, timezones), 800notes community reports
  (page 1 parsed, count approximated from pager), one-tap lookup links (search engines, Truecaller, Telegram, WhatsApp...; NO people-search brokers),
  optional keyed Veriphone and Twilio Lookup v2 (caller_name = owner/CNAM, paid, billed to the user's own account; response shapes authored from docs, unverified).
- Free sources cannot name a number's owner. Findings gained `links` ("Open in browser") and `pivots` ("Search next" -> `ScanController.requestSearch`).
- 800notes/Veriphone/Twilio shapes: fixtures only; verify live on the phone.

## Username enrichment (added 2026-10-15)
- `Site.extract` (`data/sources/identity/Extract.kt`): per-site spec (kind json|xml|meta; label->path, `*` wildcard over arrays/objects, transforms `|date|num|host`;
  avatar; `handles` = linked accounts on other services). A hit's body is mined for facts, avatar and pivots. Well-known labels (Name, Location, Website, Email, Bio, Company)
  are correlated into one "Identity profile" finding (with pivots: emails -> breach, websites -> domain, linked handles -> username, reverse-image links).
  "Check manually" finding links bot-walled platforms (Instagram, X, TikTok, ...) instead of pretending they were checked.
- API sites with extraction (existence verified live 2026-10-15; extraction paths verified against live shapes for GitLab, Keybase, Chess.com, Bluesky, Mastodon, Dev.to, Hugging Face, Lichess; others authored from docs).
  Telegram: found = title "Telegram: View @x".
- Same-handle matches across sites are not proof of the same person; the profile card says so.

## Extras batch (added 2026-10-15)
- **WhatsMyName import**: `assets/wmn_sites.json` (~340 sites, CC BY-SA 4.0, attributed in Settings → About) generated by `tools/wmn_import.py`, which keeps only sites where a known
  account is found and a random handle is not. `AssetSiteList` merges it after the curated `sites.json` (curated wins on name clashes). `tools/check_sites.py` + weekly
  `.github/workflows/site-health.yml` detect drifted rules (needs `known` handles: `known` in wmn entries, `tools/known_accounts.json` for curated ones).
- **Domain**: Wayback availability (earliest/latest) and Shodan InternetDB (ports/CVEs/hostnames per A record; third-party database, nothing sent to the target) in `DomainExtras`.
  Email checks add Duolingo and WordPress.com (unofficial endpoints, MEDIUM).
- **Photo metadata** (`ModuleId.IMAGE`, `InputType.IMAGE`, never auto-detected): Home chip -> picker -> `ImageAnalyzer` (androidx.exifinterface) shows camera, owner/serial, GPS (+map), SHA-256/MD5, reverse-image links. Fully on-device.
- **Case file**: Room v2 (`MIGRATION_1_2` adds `case_items`, `watch`; migration is tested). "Add to case" on any finding except registry; notes; entity roll-up from pivots; Markdown/PDF/share report (`CaseReport`, `PdfWriter`).
- **Watchlist**: Settings -> Watchlist; `WatchWorker` (WorkManager, daily, network) re-runs the breach source for watched emails, silent baseline first, notification on NEW breaches only; failed lookups never alter the baseline. Needs POST_NOTIFICATIONS on API 33+.
- **Privacy**: Settings -> Tor (Orbot 127.0.0.1:9050) or custom SOCKS5 for every lookup via `ProxyState` (fail-closed; hostnames unresolved locally; Coil photos/tiles use the same proxy selector, so they go through it too). App lock = framework BiometricPrompt (biometric or device credential), re-locks on background, FLAG_SECURE hides recents.
- Share any text into Recon (share sheet) to search it; `SearchWidget` is a launcher shortcut only (no data shown).
- Unverifiable here (need the user's keys/phone): HIBP account endpoints, LeakCheck v2, Veriphone, Twilio, biometric prompt and widget on a real device.

## Intel expansion (added 2026-10-15)
- New input types (auto-detected before phone/domain/username): **IP** (v4/v6) and crypto **wallet** (BTC legacy/bech32, ETH 0x). Pivots from other modules can feed them.
- `NETWORK` (IpSource): RDAP (org, CIDR, abuse contact), approximate geo/ASN via ipinfo (LOW confidence, labeled approximate), reverse DNS (DoH PTR), Shodan InternetDB, Tor exit list, reputation links. Private/reserved IPs short-circuit.
- `CRYPTO` (WalletSource): Blockstream (BTC) and Blockscout (ETH) public APIs for balance/activity/ENS/creator + scam-report and clustering links. Addresses are pseudonymous: no identity claims.
- `CODE` (GithubSource, username): profile, orgs, SSH-key count, and e-mails in public PushEvent commit authors (noreply filtered; labeled as leads). GitHub stopped listing commits in push events, so the newest commit of each pushed repo is fetched on its own (`pushHeads`), and commits authored by another login are ignored. Optional GitHub token only raises the rate limit. Shapes authored from GitHub docs (api.github.com is blocked from the cloud sandbox): verify live.
- `EMAILINTEL`: offline analysis (disposable blocklist asset `disposable_domains.txt`, CC0 disposable-email-domains; free/role flags; +tag and Gmail-dot canonicalisation; MX provider via DoH) with pivots to username/breach/domain.
- `DORKS`: ready-made search operators per input type (pure links, no network). Domain also gets urlscan.io public scan history.
- Tests: `IntelTest.kt` (+ fixtures `rdap_ip.json` live, `urlscan.json` live). 185 tests.

## Map state + bad pins (added 2026-10-15)
- `domain/MapMemory`: in-memory only (cleared on every new scan) camera for the inline ("inline") and full-screen ("full") maps, the selected pin, and `reopenFullscreen`. "Details" from the full-screen map
  sets it on phones so Back reopens the map exactly where it was (not in the two-pane layout, where the record shows beside the list).
- `ScanSession.apply` drops the pin (keeps the record, adds tag "Location unverified") of a registry entry >100 km from the median of the others (needs ≥4 located); the registry's own geocoder sometimes lands in the wrong city.
  `parseGeo` prefers the Marker's LatLng over the map centre.
- Different street addresses with identical coordinates = geocoder fell back to a town/city centre: tagged "Approximate location" (`APPROXIMATE_TAG`), note added to the detail, pale/small pin, no distance shown. Same address sharing coordinates is NOT flagged.

## Risk score, severity, paid lookups (added 2026-10-15, from v0.1.13 device testing)
- **Risk score (`RiskScore`, VERSION 3) is a pure function of two counts**: `score = min(100, 14 × exposed + 4 × info)`, bands: ≥50 exposed, ≥14 info (one exposed finding is never "clean"), else clean.
  Only *scorable* findings count (`Finding.scorable`): not CLEAN, not offender-registry records, not DORKS, and not housekeeping ids (suffixes `-error -summary -manual -links -profile -offer -pending -nostate -none -nokey`).
  Identical counts → identical score regardless of order/modules (tested). Don't add new helper findings without a suffix from that list.
- **History**: `ScanEntity.scoreVersion` (Room v3, `MIGRATION_2_3`, default 0). Rows saved by an older build are re-scored on load (`Rescore`: breach severity re-derived from stored data classes, registry → INFO) and labelled "Re-scored under current rules". New rows are saved at `RiskScore.VERSION`. Bump VERSION whenever scoring/severity rules change.
- **Registry is neutral**: ZIP results use `CountTile` ("12 RECORDS"), never the risk ring, never a severity chip or "Exposed" wording (adapter severity is always INFO; status/convictions are tags; `Finding.neutral`). History shows "Registry search · live lookup" with no ring.
  The legal notice gates results until acknowledged, then stays on screen as `LegalNoticeBanner`; the "matches are by location only" disclaimer is `RegistrySummaryRow` (two lines + Read more).
- **Breach severity (`BreachSeverity`)** is derived from HIBP DataClasses: EXPOSED if any of passwords/hints/security Q&A/auth tokens, card or bank/financial data, government ID (SSN, passport, driver's licence, issued IDs), physical addresses, or phone numbers; otherwise INFO (email/names/usernames/IP/DOB/locations…).
  Tests use real HIBP data (`fixtures/hibp_samples.json`, incl. Suno 2025). Rows show two lines of title and of the first detail line; only hot (exposing) tags are red.
- **Paid lookups never run in a scan.** A source returns an offer `Finding.paid = PaidAction(...)`; the detail screen shows the cost and an explicit confirmation dialog; only then `ScanController.runPaid` calls `PaidLookups.runPaid` (offer → "Looking up…" → result). Twilio: `PhoneSource.TWILIO_COST_LABEL` (≈ $0.018 = caller name $0.010 + line type $0.008, Twilio list prices at time of writing; update the constant if pricing changes). Offers are not saved to history.

## Signal redesign (added 2026-10-15, from the Claude Design canvas)
- Design system "Recon // Signal": near-black ground, volt `#D2FF3F` signal, coral alert, azure info, mint safe; Instrument Serif (display/numerals), Geist (body), Geist Mono (labels/values), bundled in `res/font` (OFL texts in `docs/fonts`). Tokens in `ui/theme` (`ReconTheme.signal`), components in `ui/signal` (BracketPanel, StatusTag, SegmentedControl, LedSwitch, RiskNumeral, TickBar, Sparkline, ReconBottomBar/ReconRail, ...). Default theme Dark; Light kept as an option.
- Nav: Radar, Cases, Log, System (bottom bar; 72dp rail >=600dp). The old Scan tab is gone: module selection is the Loadout sheet (Auto-pick arms all; tapping a tile switches to Manual). Radar (`ui/radar`, math in `domain/Radar.kt`) places a blip per past target.
- Results: non-ZIP = Exposure map (`ExposureScreen`: risk numeral, orbit graph, breach timeline, fix-first) + findings list; ZIP = `AreaScreen` (map + records, NO score/ring, registry notice/neutral rules unchanged). >=840dp: `ExposureWide` (centre graph, 320dp findings pane with All/Exposed/Info + selected card incl. "Mark handled") and `AreaScreen(split=true)` (map + records pane with "Open record"/"Pin to case"). Selection lives in `ResultsViewModel`.
- Log (`ui/log`, `domain/Log.kt`): grouped by target with sparklines; By target / Timeline. Backed by `scanSnapshot` (Room v4): one row per scan with risk/exposed/info; ZIP stores the record COUNT only (registry data is never stored). Delta = latest vs FIRST scan. Backfilled from History on first Log load; Clear all also clears snapshots.
- Cases (`ui/cases`, Room `caseFile/caseTarget/caseNote`; legacy `case_items` kept for schema only): dossier cards, link graph (edges from shared handles/domains, "No link yet" is shown, never inferred), Targets/Pivots/Notes/Changes, "Pin to case" from results, Markdown/PDF/share report. Case exposure = max risk of scored targets. Changes timeline (`domain/CaseChanges.kt`) is derived ONLY from scanSnapshot rows (no inferred causes). >=840dp: `CasesWorkspace` (280dp list + canvas, Changes inline).
- System (`ui/settings`): status panel, privacy (proxy, app lock), display, API-key status list, updates, data, about. Watchlist UI now lives on Cases; `HandledRepository` backs "Mark handled".
- Migrations 1->2->3->4 are tested (`CaseTest`). Unverified on a device: fold/unfold state retention, biometric, widget, Tor, notifications.

## Improvements batch (added 2026-10-15)
- Breaches: tappable rows on the exposure screen (`FindingGroup`), tappable orbit nodes / fix-first steps / timeline dots (bottom sheets list the matching findings; `FixStep.findingIds`, `TimelineEvent.findingId`). Breach detail = `ui/detail/BreachDetail.kt` (stats, what leaked + `BreachAdvice.explain`, what to do, story, details).
- Radar and Log both read `scanSnapshot` (`RadarMath.targetsFromSnapshots`); `SnapshotRepository.backfill` adds any History row without a snapshot (runs at Radar/Log start). Radar draws the 12 newest, labels the 3 newest. Log: "Re-scan all" and Undo for Clear all (in-memory backup).
- Re-scan all (`ScanController.rescanAll`, `ScanDiffs`): sequential background scans of non-ZIP/non-photo targets, saved like normal scans, `RescanSheet` shows score change + new titles. Also in a case's menu.
- Handled: `HandledRepository.keyOf(target, f)` hash (NOT the finding id) is what the UI compares; "Mark as handled" on phone detail + wide pane; handled rows dim. The risk score is unchanged by it.
- Watchlist accepts email (breach diff), username (`account:<site>` tokens, IDENTITY module only) and domain (`sub:` crt.sh subdomains, one `whois:` token from RDAP facts, one `wayback:` latest-capture token; DOMAIN module only). `WatchLogic.signatureFor` carries a failed/inconclusive category's known tokens forward, so outages neither alert nor move the baseline; pre-token baselines are re-recorded silently (`usableBaseline`). `WatchLogic.describe` writes the notification line. Adding one asks for POST_NOTIFICATIONS.
- Password check (`PwnedPasswords`, k-anonymity, only a 5-char SHA-1 prefix leaves the phone, nothing stored). Evidence PDF (`Evidence`: timestamp + SHA-256 of the finding text; not for registry records). Backup export/import (`BackupManager`: scans, snapshots, cases, watchlist; never keys/settings; import merges).
- Incoming: share sheet, text-selection menu (PROCESS_TEXT), `mailto:`/`tel:` links, launcher shortcut "Scan clipboard", Paste button on Radar (`IncomingText`).
- Fold: `androidx.window` tabletop posture (`LocalTabletop`): results stack graph above findings. Unverified on a device.

## Hardening & extras batch (added 2026-10-17)
- **Encrypted DB** (`data/db/DbEncryption.kt`): SQLCipher via `SupportOpenHelperFactory`; random passphrase held only as AES-GCM ciphertext under a Keystore key (`DbKey`). A plaintext `recon.db` is converted in place on first launch (export, verify version + table count, swap, overwrite+delete old file). Fail-safe: any failure (native lib, Keystore, conversion) leaves the DB as it was and the app runs unencrypted rather than losing data; under Robolectric it always falls back. UNVERIFIED on a device. Room is v5 (`MIGRATION_4_5` adds `cases.tags`). `allowBackup=false`.
- **Retention / wipe / welcome**: `DataGuard` (`purgeOlderThan` at launch + on setting change; `wipeEverything` = clearAllTables + handled + keys + settings + updates + cancels work). Settings: `retentionDays`, `autoRescan`, `onboarded`, `loaded` (first-run UI waits for `loaded`). `WelcomeDialog` explains keys once.
- **Daily case re-scan** (`data/watch/AutoRescan.kt`): WorkManager, scans every non-ZIP/non-photo case target, records scans, notifies only if worse or a new finding (`AutoRescanLogic`); runs with a failed source are skipped (no false "improved").
- **Tor test**: System -> Privacy -> "Test connection" (`RouteTester`, check.torproject.org/api/ip through the same client/proxy selector as every lookup).
- **Look-alike domains**: opt-in free action on domain scans (`LookalikeGenerator` + `LookalikeLookup`, DoH only, reuses the `PaidAction` confirm flow with "Free" wording). Handle variants (`Variants`, in the DORKS module) give "Search next" pivots.
- **Cases**: tags (`CaseFileRepository.normalizeTags`), search (`CaseSearch`), "Expand leads (up to 8)" adds pivot targets and scans them; Log has a search box.
- **Site health** (`SiteHealth`): username sites inconclusive 5 sweeps in a row are skipped for a week; a sweep where nothing was conclusive records nothing.
- **Lint** runs in CI (`lintDebug`). Fixed: `InputStream.readNBytes` (API 33) crash on API 29-32, missing `USE_BIOMETRIC`, `LocalActivity`, location SecurityException.

## Public-records name search (added 2026-10-17)
- `InputType.PERSON` ("Name search" button on Radar; NEVER auto-detected) and `ModuleId.PEOPLE`. `InputType.countsOnly` (ZIP, PERSON) = live lookup, neutral count instead of a risk score, snapshot stores only the count, findings are NEVER saved to History and not exportable (`ScanController` strips PEOPLE like REGISTRY; `Export.exportable`).
- Sources (`data/sources/people/People.kt`, all "matched by name only", LOW confidence): Wikidata humans (`haswbstatement:P31=Q5`, live-verified), ORCID (live-verified), CourtListener RECAP dockets (anonymous; may 429; shape from docs), FEC individual donations (optional free api.data.gov key `ApiKeyId.FEC`; shape from docs; city/state/employer only, NEVER street addresses), plus a links finding to official/public portals (PACER, NSOPW, EDGAR, BrokerCheck, OpenCorporates, Scholar, Patents, News).
- Also: NPI registry (CMS, keyless, live-verified: name, credential, specialty, practice city/state only) and OpenAlex (publications; keyless, may 429). FEC falls back to the shared `DEMO_KEY` (40/hour) when the user has no key.
- People-finder sites (Spokeo, Whitepages, TruePeopleSearch, ...) are included by the USER'S EXPLICIT REQUEST as plain browser LINKS only (`PeopleParsers.finders`, separate "PEOPLE-finders" finding with a data-quality warning). Recon never requests, scrapes or sends them anything. The user later asked for their DATA to be pulled into the app; that was declined (it would compile home addresses, phones and relatives of private people by name, and the sites forbid scraping). Instead, open sources are read in-app as deeply as possible (ORCID employment/works), and all links open in an in-app Custom Tab (`androidx.browser`; it uses the browser's network, not Recon's Tor/proxy). Do not add scraping of them. Home addresses/phones are never read from any API source. OpenCorporates' API needs a token and GDELT limits to 1 req / 5 s, so they are links only.
- UI: `PersonSearchDialog` (states the lawful-use notice), `PersonScreen` (match count, source groups, "sources with no result", portals).

## Wow pass (added 2026-10-17)
- Motion: `RiskNumeral` counts up (and glides on change); `OrbitGraph` nodes grow in staggered as each module first reports, and a radar sweep circles the target while `scanning` (scan running). All of it stays still when the system's animations are off (`rememberAnimationsEnabled`).
- **Lead graph** (`domain/EntityGraph.kt`, `ui/results/EntityGraphScreen.kt`): full-screen pan/zoom dialog, target -> modules -> leads, built ONLY from findings' `pivots` (a lead shows under every module that listed it; target, DORKS excluded; max 40). Tap a lead -> "Search this" pivots via `ResultsActions.onPivot`. Button on the exposure screen when there are leads. Tests: `EntityGraphTest`.
- **Briefing** (`domain/Briefing.kt` `BriefingBuilder`, `ui/results/Briefing.kt`): templated plain-English summary card on the exposure screen (headline, breach span/most recent, per-module counts, unreachable sources, "Start with" = first fix-first step). Pure function of findings; tests in `BriefingTest`.
- **Since last scan** (`domain/SinceLast.kt`, `SinceLastCard`): results banner comparing against the previous saved scan of the same target (`ResultsViewModel.previous`): risk delta, new titles, gone count (suppressed when any source failed). Not for countsOnly types. Tests `SinceLastTest`.
- **Dossier PDF cover** (`PdfWriter.Cover`): dark title page (kicker, title, big exposure number, key lines) before the report pages of a case PDF. Robolectric cannot run PdfDocument, so the PDF path is UNVERIFIED off-device.
- **Security checkup** (`domain/Checkup.kt`, `CheckupCard` at the top of the Log): latest saved scan per non-area target; fixes ranked by how many targets they help (stealer logs urgent first, same breach across targets = one fix, passkeys). Handled findings excluded. Tests `CheckupTest`.
- **Weakest link** in the lead graph: `EntityNode.sources/hot`, `EntityGraphModel.weakest` = lead behind an exposed finding listed by the most sources; drawn in alert colour with a pulsing ring, reason shown on tap.
- **Risk widget** (`RiskWidget`, `domain/WidgetRisk`): 2x1 home-screen gauge showing ONLY the highest latest risk and a band word (no names/values/findings). The number is kept in SharedPreferences `recon_widget` (the only data outside the encrypted DB), published by `ReconApp` from the snapshots flow (clears itself when scans are wiped). Unverified on a device.
- "Breach sources checked" rows list what each source found (`SourceCheck.findingIds`, bottom sheet), HIBP included.
- **E-mail spoofing grade** (`domain/MailGrade.kt`, `MailGradeCard`, domain scans): A-F from SPF 30 / DMARC 40 / DKIM 15 / MTA-STS 10 / BIMI 5 with a checklist and advice; null (no grade) when SPF or DMARC did not come back. Tests `MailGradeTest`.
- **Scan report PDF** (`domain/ScanReport.kt`, header "Save PDF report" button): cover page + summary/briefing/grade + findings by module via the system file picker; registry/name-search/DORKS/error findings never included. PDF rendering unverified off-device. Tests `ScanReportTest`.
- **Lab tab** (`Tab.LAB`, `ui/lab`, `domain/Lab.kt`, `data/lab/LinkTracer.kt`): 5th nav item with one-shot tools that keep nothing. (1) Header analyzer (`HeaderAnalyzer`: unfolds headers, SPF/DKIM/DMARC from Authentication-Results/Received-SPF, display-name spoof, Return-Path/Reply-To/Message-ID mismatches, hop path, verdict, pivots to sender domain / origin IP; fully offline). (2) Link inspector (`LinkTracer` follows redirects hop by hop through the shared client/proxy with Range 0-0 and never reads a body, max 10 hops, http/https only; `LinkAnalysis` flags shorteners, xn--, IP hosts, user@host, http, long chains). (3) Password check (same k-anonymity `PwnedPasswords`). Tests `LabTest`, `LinkTracerTest`.
- **Lab additions**: Message (scam-text check `ScamCheck`: urgency/threat/credential/money/secrecy cues, brand-vs-link mismatch, link tricks, risky attachment types; verdict labels "likely a scam"), QR (`QrReader`, ZXing core 3.5.3, Apache-2.0 attributed in System -> About; image picker, on-device, hands a decoded link to the Link tool), Decode (`LabDecoder`: Base64, hex, URL, JWT with exp/iat and an unverified-signature note, epoch s/ms, ROT13). Tool chooser is a scrolling chip row. Tests `LabTextTest`.
- **Link inspector hardening**: never reads a body, no cookies, no auto-redirects, http/https only, max 10 hops; refuses private/loopback/link-local/CGNAT/ULA targets (literal hosts and names that resolve to them, via a guarding `Dns`) so a link can't probe the phone's LAN or a metadata address. Tests `LinkTracerTest`. Known limits: it still sends a GET (reveals the user's IP unless Tor/proxy is on and can trip one-time links), and meta-refresh/JS redirects are not followed.
- **Registry address search** (`InputType.ADDRESS`, countsOnly like ZIP; Radar "Address search" -> `AddressSearchDialog`; the old Radar "Password" button moved to the Lab only): uses Idaho's own map search, live-inspected 2026-10-21: `POST /sor_id/jsp/map_search_result.jsp` form `adr` (street) + `cty` (city, REQUIRED as a separate field: putting the city inside `adr` fails with "Unable to display a map for the requested address") + `sta=IDAHO` + `rad` 1|3|5 + `sz=400`. The page is JS: each registrant is a `contentStringArray[n]` / `registrants[n]` string (name, address, "CITY ZIP", offense code + literal, thumbnail, "Distance ... N miles", `SOR?id=`), followed by the `markers[n]` LatLng that places it (registrants at one address share a group marker and groups can repeat, so records are de-duplicated by id). `IdahoRegistryAdapter.parseMapSearch`; raw input is `AddressQuery.raw` ("700 W JEFFERSON ST, BOISE (3 mi)"). Entries are sorted nearest-first, enriched with the detail page (first 200), capped at 300, shown on the same `AreaScreen`, neutral/no score, never stored or exported. Fixture `idaho_map_search.html` is FICTIONAL (mirrors the markup); never commit live registrant data. Tests `RegistryAddressTest`.
- **Link intel / sharing / playbook**: Lab link tool has "Check domain only" (`data/lab/LinkIntel`: Cloudflare security DoH `Endpoints.dohSecurity` answers 0.0.0.0 for known-bad domains + RDAP registration age; never contacts the site) and runs it after every follow. A shared `http(s)` link (`IncomingText.isLink`) opens the Lab link inspector (`ScanController.pendingLink`) instead of being searched. Breach detail "What to do" steps are a tickable checklist persisted in `HandledRepository` (`doneSteps`, `setStep`); finishing the last step marks the finding handled (so the checkup drops it). Tests `LinkIntelTest`, `PlaybookTest`.
- **Address search v2** (2026-10-21): the page's own search marker/circle are parsed (`MapSearchPage`: center + radius metres) and carried in the `REGISTRY-summary` finding's facts (`SEARCH_CENTER_FACT`, `SEARCH_RADIUS_FACT`, NOT `geo`, so the address is never taken for a registrant pin); `AreaScreen` rings use that exact center/radius (ZIP searches keep the spread rings). Each record has `Finding.fromSearchMeters` (haversine from the registry's own coordinates of the address and the record); rows sort by it, `distanceMeters()` prefers it, and a "Closest to this address" card lists the nearest 3. Radius choices 1/3/5 mi (the registry's own options; verified: results stay inside the radius) plus **City** (`AddressQuery.CITY_WIDE`, raw "… (city)"): a 1-mile map search locates the address, then the registry's city search lists everyone in the city (same-ZIP first, up to `maxCityLocated=400` placed via their map pages, offense details for those within 10 mi) measured from the address. Registry pins are coral for Non-compliant / Multiple-convictions records (`Finding.pinSeverity()`); wording elsewhere stays neutral.
- **Lab v3**: tools are a 3-per-row grid (no sideways scroll). QR has live camera scanning (`QrCameraScanner`, CameraX 1.4.2 + ZXing `QrReader.decodeLuma`; CAMERA permission requested on tap, nothing saved/sent; unverified on a device). VirusTotal (`data/lab/VirusTotal`, `ApiKeyId.VIRUSTOTAL`, free key from the user): Lab link tool shows the domain verdict automatically when a key is set (only the domain is sent) and has an explicit "Look up the full link" button (sends the link; read-only, nothing is submitted); without a key it opens the VirusTotal report pages in the browser. Domain scans add a `DOMAIN-vt` finding when a key is set. Tests `VirusTotalTest`, `QrLumaTest`.
- **Security review 2026-10-28**: anything another app can trigger must not send data on its own. The clipboard shortcut (`SCAN_CLIPBOARD`, a custom action any app can fire at the exported activity) now only fills the Radar search box (`ScanController.prefill`); a link shared into Recon lands in the Lab link box and is followed only when the user taps; copied findings are flagged `IS_SENSITIVE` (Android 13+); the Lab password field uses a Password keyboard (no learning/suggestions); the link inspector never connects over http (reports the hop, doesn't request it; the platform blocks cleartext anyway); backup wording says the file is not encrypted. FLAG_SECURE stays opt-in (App lock) so the user can screenshot for bug reports.
- Decided against more: backend/off-device features. Still ideas: dossier PDF cover, correlation timeline, on-device "what to fix first" summary.

## Open items / notes
- **Legal notice wording** (`ui/components/Cards.kt`, Settings) now follows the statements on the Idaho SOR site itself
  (74-120: no commercial use / no phone or mailing lists; 18-8326 & 18-8413 anti-harassment). Still worth a read by a human.
- Registry mock data (screenshots only) uses clearly fictional placeholder records. Never commit real registry data.
- Phase 1 stand-ins are replaced: Room history, Keystore-encrypted keys, real breach/identity/domain sources. `data/mock/MockData.kt` remains only for screenshot tests and previews.
- Keep `docs/screenshots/` in sync: re-run `./gradlew recordRoborazziDebug` after any UI change and commit the PNGs.

## Phase 2 status / gotchas
- Data hosts were allowed on 2026-10-15 and the keyless paths were verified LIVE with harmless inputs: Cloudflare DoH, crt.sh, rdap.org (→ registry RDAP), LeakCheck public endpoint, Spotify signup check, Gravatar, HIBP `/breaches` model, ~30 username sites. Still unverifiable here (need the user's keys): HIBP `breachedaccount`/`pasteaccount`, LeakCheck keyed v2. Fixtures under `app/src/test/resources/fixtures/` mirror live shapes where verified; v2/HIBP-account ones are authored from docs. If a shape is wrong, fix the parser + fixture together.
- Live findings baked into code: LeakCheck no-result = `{"success":false,"error":"Not found"}` (treated as clean); its public endpoint works keyless for email/username/phone (phone digits only, no `+`). Example.com-style revoked DKIM (`p=` empty) is not a signer. crt.sh lists e-mail SANs; non-hostnames are dropped. Site probes use a browser UA, and bot-wall interstitials ("Just a moment", "Client Challenge") are INCONCLUSIVE, never found/absent. So is an empty HTTP 202 (AWS WAF challenge).
- `sites.json` was calibrated against live responses (existing vs nonexistent handle); sites that return 200 for any name (Twitch, Imgur, PyPI, Wikipedia, LeetCode) were dropped. confidence LOW = bot-walled from the build environment so unverified (Codeberg, SourceForge, npm, CodePen, Reddit, Last.fm, Letterboxd, Patreon). Re-calibrate periodically: sites change.
- Unofficial endpoints that may change: Spotify signup validation (works today: status 20 = registered), `sites.json` detection rules (heuristic; MEDIUM for HTML pages, HIGH for APIs).
- **Idaho registry** (implemented from the live site, not memory): ZIP search = `POST /sor_id/SOR` `form=5&zip=NNNNN&rad=A&sz=400`; city `form=3&cty=`, county `form=4&cnt=` (city/county built from the form markup, not live-run). HTML results: 15 rows/page, "N matches found in M pages", cells `td#nam_field/kno_field/adr_field/cty_field(x2)/zip_field/stat_field`; detail `GET SOR?id=N&sz=400`. Queries BOTH the adult (`rad=A`) and juvenile (`rad=J`) databases (user-requested; same public site, same rules), EVERY results page of that one query (pager links `&page=N`, 15 rows/page; verified live: ZIP 83646 = 67 records over 5 pages, all loaded in ~17 s, streamed), bounded by `maxPagesPerDatabase=20` and `maxEnriched=200` (rows past the cap still show, without detail/coordinates, and the summary says "Showing X of N"). Never DOB/physical description/aliases, retains nothing (`raw` empty). Detail links are taken from the results hrefs. Count wording seen live: "N matches found in M pages.", "N matches found.", "1 match.". Fixtures are fictional but mirror the markup; if Idaho changes markup, update parser + fixtures together.
- Registry findings are shown live only: `ScanController` strips them before saving history (tested). Never cache.
- Failure policy: a failing sub-check becomes an INFO "… unavailable" finding (breach/domain); an inconclusive site probe
  is counted, never treated as "not found".
- Tests: `./gradlew testDebugUnitTest` (domain, MockWebServer source tests, Roborazzi). 200+ tests at last count.
- Robolectric on JDK 21 needs the `--add-opens/--add-exports` jvmArgs already in `app/build.gradle.kts`.
- **Quota meter** (`data/net/Quota.kt`): `QuotaInterceptor` in `buildHttpClient` counts requests to keyed hosts (`Metered`: HIBP, LeakCheck, Veriphone, Twilio, FEC, VirusTotal) per local day/month, last status, 429 time and `X-RateLimit-Remaining`; LeakCheck reports its body `quota`. Counts and codes only, saved in SharedPreferences `quota`. Shown under each saved key in System -> API keys.
- **Name -> username permutations** (`Variants.fromName`): a PERSON search gets a DORKS "likely usernames" finding (pivots) plus name dorks, shown on `PersonScreen`; not counted as matches.

## Security hardening (added 2026-10-28)
- Every request is held at a dead SOCKS port (`ProxyState.UNSET`) until the saved proxy setting is applied; `ReconApp.onCreate` reads it
  synchronously before any activity or worker runs. Tests call `directNetworkForTests()`.
- `USER_AGENT` is a common browser string (no tool name, no repo). HIBP alone gets `Recon-Android/0.2` (it asks clients to identify themselves).
- `LockGate` covers the UI while locked: the cover takes every touch and the content is dropped from the accessibility tree.
- Outside input (share, selected text, mailto:/tel:, clipboard shortcut) goes through `IncomingText.route` and only ever prefills the search box
  or the Lab's link box (`ScanController.prefill` is a StateFlow so a cold-start share isn't lost).
- `DbKey.load` distinguishes Missing from Unreadable. Unreadable never deletes or replaces anything: that session uses an in-memory database.
  An encrypted file with no saved key is renamed `recon.db.unopenable-<ts>`, never deleted.
- **OPSEC mode** (System → Privacy & network, `AppSettings.opsec`, mirrored to `data/net/Opsec`): no scan module contacts a target-controlled
  host (they ask third-party services), so it governs the three paths that can: the Lab's link inspector (refused without Tor/proxy),
  remote photos (`RemoteImage` waits for a tap via `LocalOpsecImages`), and opening links (`LinkOpener.openOrCopy`: Tor Browser only, else copied).
  Map tiles (OSM/Esri) are third-party and unaffected.

## Audit batch: rules to keep (added 2026-12-24)
- **A failed lookup is never an empty result.** Parsers throw on a page or answer they don't recognise (Idaho results, 800notes, Tor list, people sources that send errors with HTTP 200), so the source shows "… unavailable".
- One helper each: `DomainNames` (registrable domain), `InputDetector.handleQuery` (adds "@" when a handle would be detected as a domain/phone), `Response.textCapped` (16 MB limit; use it instead of `body.string()`), `Http.download` (large files).
- Finding ids repeat across scans: a finding opened from a saved scan must carry `?record=<scan id>`.
- Paid results live in `ScanController.paidRows`, laid over the session, so later scan events can't bring the offer back.
- Domain: `www.` names use the parent domain for mail records; SPF `redirect=` is followed; DMARC falls back to the organisational domain (`sp=`). A missing MX with an A/AAAA record still accepts mail (implicit MX).
- UI performance: read animation `State` inside the draw lambda, never in composition; `remember` anything derived from `findings`; long `FindingGroup`s start at 25 rows; off-screen map pins aren't composed; `ReconApp` collects only the armed count.
- Navigation: `NavHostController.back()` (ignores a second tap mid-transition) and `goTab` (Radar is not state-restored). PDFs/reports go through `ReconActions.buildFile` (off the main thread).
- Results with no scan behind them show "no longer available", never an empty (clean-looking) map. A running scan has a Stop button; swiping the re-scan sheet away only hides it.
- Text typed into a settings field is local state; the stored value must not be fed straight back into the field.

## Show what leaked (added 2026-12-24, requested by the user)
- Breach findings of an E-MAIL scan (HIBP records and `BREACH-leakcheck`) get a card (`ui/detail/LeakReveal.kt`) that shows the leaked values from the keyed LeakCheck v2 API.
  Only for an address the user has marked as their own (`OwnAddresses`: salted hashes in DataStore; in memory during a temporary session), and only after `AppLockPrompt`. Keep both gates; never offer it for
  phones, usernames or other people's addresses. Rows that name a different address are dropped.
- Values live only in `LeakRevealViewModel` and are dropped on close, on ON_STOP and when the target changes. `RevealedValue`/`RevealedLeak`/`LeakRevealState` are not data classes, so they never print a value.
  Never put them in a `Finding`, Room, saved state, clipboard, export, log or error message. The window is its own `Dialog` with `SecureFlagPolicy.SecureOn`.
- Each tap is a new LeakCheck query. Field names are from LeakCheck's docs: UNVERIFIED with a real key.

## Encrypted backup + evidence bundle (added 2026-10-28)
- Backups are always passphrase-encrypted (`BackupCrypto`: PBKDF2-HMAC-SHA256 600k + AES-256-GCM, header bound as AAD, `.recon` file).
  Import still reads old plaintext backups. There is no passphrase recovery.
- Case → Export → "Save evidence bundle (ZIP)" (`EvidenceBundle`): report.md, latest stored scan per target as JSON (registry/people excluded),
  manifest.json (capture times, SHA-256 per file) and `SHA256SUMS` (`sha256sum -c` compatible). `EvidenceBundle.verify` re-checks it.

## Home, action plan, breach feed (added 2026-12-24)
- **Action plan** (`ui/plan`, route `plan`): every fix across the latest scan of each target, To do / Done, opened from Home's standing card and the Log. `data/ActionPlan` is the one
  source for Home, Log and plan. `CheckupFix.items` point at `finding/<id>?record=<scan id>`; "Mark done" writes `HandledRepository`. A fix is done only when every target is handled.
  Marks and ticked steps are keyed on target + finding (`HandledRepository.keyOf(target, f)`); `keyOf(f)` is only for breach-dialog review marks and for `carryOver`, which moved older shared marks once.
  Advice that spans breaches (passkeys, stealer logs) is not `closable`: it clears when the breaches behind it are handled. Marking never changes a score.
- **Breach feed** (`ui/breaches`, route `breaches`): HIBP's public `/breaches` list (no key; verified live: 1,059 entries, 1.1 MB), kept in memory for an hour. `BreachFeedBuilder` matches it on the phone
  with accounts/domains in saved scans, so nothing about the user is sent. Wording must stay "account found there", never "your account was breached". archive.org hits are ignored (copies of other sites).
- Home has no "New case" button (it is on Cases). `Exposure.fixFirst` gives password advice only for BREACH findings. Areas (ZIP/address/name) show counts everywhere, never "Clean".
- Findings rows: severity tag on the title line, `TagRow` = 3 tags, risky first, then "+N". Results header: one save button (PDF/JSON menu). Registry verification sits after the records.

## Clean up, finding page, System parts (added 2026-12-24)
- **Clean up** (`ui/cleanup`, route `cleanup`, row on Home): *Accounts* lists what username/e-mail scans found (`AccountCleanup`, pure; the latest scan that ran IDENTITY per target) with
  Keep / I closed it / Not mine; a closed account a later scan still finds says "Still showing". *Data brokers* is a checklist (`Brokers`) with asked/removed dates and "check again" (30/90 days).
  Links only: Recon never fills in or sends an opt-out. `CloseGuides` holds official help pages found by search in December 2026; a site without one gets a web search that names the service, never the account.
  The broker addresses come from published guides and were NOT opened from here: re-check them now and then. Radaris and PeekYou are left out (sources conflict).
  `CleanupRepository` stores hashes only (target + site) and ignores writes in a temporary session.
- **Finding page** (`FindingDetail`): `Section`/`Divider` are shared with `BreachDetail`; copy/share in the header, one Save menu (evidence PDF, JSON), raw data closed by default. The made-up "weight" ring is gone: don't bring back a number the score doesn't use.
- **System** = four parts (`SysPart`: Privacy, Sources, Data, App). Other screens open a part with `openSystem(part)` in `ReconApp`. API keys live under Sources: texts say "System → Sources".
- **Home**: `pastMatches` lists saved targets while typing; tapping one opens its last scan (areas and names, which are never stored, run again).
- Lab: icon tiles, Paste/Clear on the text boxes, first screenshots (`16*`).

## Several targets, target history, results redesign (added 2026-12-24)
- **Scan several** (Radar "List" → `ScanSeveralDialog`): `TargetList.parse` (pure) turns a pasted list into at most 25 targets and says what it skipped and why; areas and names never run in a batch, and
  spaces only separate things that are unmistakably targets, so a person's name can't turn into two username searches. It runs through `ScanController.rescanAll(inputs, fresh = true)`; paid lookups still never run.
  Batch rows carry `ScanDiff.recordId` (null when nothing was saved) and open that scan.
- **Target history** (`ui/log/TargetHistoryScreen`, route `HistoryRoute`): every saved scan of one target from History (`TargetHistory`, pure). Opened from a Log row's sparkline and the "since last scan" card.
  Wording is "Not in this scan", never "removed"; a scan with a failed source lists nothing as missing, and the scan after it says its new rows may be old.
- **Results**: score row, then Exposed / Info / Clean count cells that open the list they count (those filters leave out findings that aren't `scorable`, so the numbers match), then two tiles (Breach report, Lead graph). `ui/results/FindingsList.kt` is the one findings list (phone and wide): search over title/detail/tags/facts
  (`matching`), By source / By risk, and an "Other sources" panel that keeps failed, still running and empty apart. Links, notes and offers carry no severity tag. `ModuleCard`, `FindingRow`, `SeverityChip` and the skeletons are gone.
- **Registry list**: legend and expand/collapse are icon buttons beside the count (find them by content description); the legal notice and the summary share one panel right above the records. The rules for both are unchanged.
- **Cases**: on a phone the link graph shows on the Targets tab only. The notebook and Evidence Studio have a normal back header.
- `RiskTag` / `RecordsTag` (`ui/log/LogScreen.kt`) are the only tags for a scan's score or an area's count. `SignalTextArea` is the shared multi-line paste box.
- **Password maker** (`PasswordMaker`, Lab → Password): `SecureRandom`, no look-alike characters, held in memory only, copied with `sensitiveClip`.

## Watchlist page, What's out there, password check-up (added 2026-12-24)
- **Watchlist** (`ui/watch`, route `watch`, opened from the row on Cases and from a watch notification): watched targets + a log of alerts. Room v7 table `watch_event` (`MIGRATION_6_7`, newest 200 kept, follows the
  retention setting, deleted with its watch). `WatchChecker` writes an alert only when it also moves the baseline. Alerts that were new stay marked while the page is open.
  The notification uses `IncomingText.ACTION_WATCHLIST`, which only opens the page. Adding and removing watches lives here, not on Cases.
- **What's out there** (`ui/known`, route `known`, tile on Home): `ExposureProfiles` (pure) turns the latest scan of each target around: which kinds of detail leaked and where, and what public profiles show. `KnownData` leaves
  out targets marked "Not mine" and closed accounts in Clean up. It contacts nobody and shows kinds of leaked data, never leaked values. Areas and names never count.
- **Password check-up** (`ui/passwords`, route `passwords`, from Lab → Password): reads a password manager's CSV export (`PasswordExport`, header names decide; anything without a password column is refused).
  `PasswordAudit.reduce` turns passwords into hashes right after reading; only 5-character prefixes are sent (`PwnedPasswords.countHash`); nothing is saved, logged or shown. A failed lookup is "couldn't be checked", never fine.
  Two addresses of one registrable domain sharing a password is not reuse. The export file is only deleted after the user confirms. `SavedLogin`/`AuditLogin` are not data classes on purpose.
- **Dialogs** (`ui/signal/Dialogs.kt`): use `SignalAlert` for confirmations and `FormDialog` + `FormBody` for anything with fields (scrolls, stays above the keyboard). Don't use Material's `AlertDialog` directly.
- **Breach report** = `BreachReportScreen` (All / New / To secure). **Welcome** and the launch gate (`StartupScreen`) are full-screen; nothing else may show before the privacy settings load.
- Cases top: arrange (sort, compact, watchlist row) is a dialog; search shows from four cases on. Home's radar shrinks (never below 300dp) so the cards under it fit.

## Backups carry progress, deletion letters, key tests (added 2026-12-24)
- **Backups** also hold what was marked done, ticked steps, Clean up choices, "Not mine" targets, the broker checklist (`ProgressStore`, `BProgress`: hashes, a state and a time) and watch alerts. The file version stays 2: older apps skip
  the new fields. "Import new only" never changes a choice made here; a merge follows the later one. Rows without the stored shape are dropped. NEVER add `OwnAddresses` (it unlocks leaked values), keys or settings.
- **Deletion letters** (`domain/DeletionRequest`, `ui/cleanup/RequestDialog`): written on the phone from what the user types, nothing saved. Recon sends nothing: `LinkOpener.composeMail` opens the user's mail app (Recon itself is left out of
  the chooser; in OPSEC mode the letter is copied instead). The user picks the law; never guess where they live. "Find where to send it" searches for the company only.
- `AccountChoice.ASKED` = a request is out: the account waits (`AccountGroup.waiting`) until a scan no longer finds it. Requests are due again after 30 days, removals after 90 (`CleanupView.due`, shown on Home's tile).
  Opt-in daily `CleanupReminderWorker` (no network) mentions each due item once; the notification gives a number, never a company name. Its tap uses `IncomingText.ACTION_CLEANUP` -> `ScanController.openPage`.
- **Test key** (`data/net/KeyCheck`, System → Sources): only on a tap, only free requests, never a paid lookup. Only HTTP 401/403 means a bad key; everything else is "couldn't be tested". No test for LeakCheck (no free check known).
  What each service answers to a wrong key was verified live (401; FEC 403; Veriphone at `/v3/credits`). GitHub's couldn't be, and success answers are from the docs.
- Results: the briefing card leaves out the counts and per-module lines the page already shows (`Briefing.modules` is for reports only); its "Start with" row opens the findings it is about.

## Search saved results, breach search, new-breach alert (added 2026-12-24)
- **Log search** also looks inside the latest saved scan of each target (`LogSearch`, pure; `HitRow`), and says which line matched. It reads History only while something is typed. Links, failures, registry and name records never show.
- **Breach feed**: search over the whole public list (`BreachFeed.search`), and an opt-in daily alert (`data/watch/FeedAlert.kt`) for a breach published since the last check at a service where a saved scan found an account.
  It asks HIBP's tiny `/latestbreach` first and downloads the list only when that is newer (`AppSettings.feedSeen`). A failed check, a blocked notification or a session-only database leaves `feedSeen` alone, so nothing is skipped.
  The notification gives a number, never a service or account name; its tap (`IncomingText.ACTION_BREACHES`) only opens the page. Targets marked "Not mine" don't count, on the page either.

## Lab redesign, photo cleaner, guides (added 2026-12-24)
- **Lab** opens on one box ("Is this safe?"): `LabRouter.detect` (pure) picks the tool for pasted text (link, message, headers, code); the button names what it found. A link is only put in the link tool, never followed on its own.
  Tools are `LabTool`; each has a back header (system back returns to the box). `LabActions` / `LabIncoming` are its only wiring. `key(tool, opened)` starts a tool afresh each time.
- **Clean a photo** (`domain/PhotoCleaner`, pure; `data/lab/PhotoClean`): copies the compressed picture byte for byte and keeps only what is on an allow list (JPEG segments, PNG/WebP chunks), so unknown data goes too, as do trailing
  data and hidden previews. The orientation is the only tag written back. Other kinds (HEIC) are saved again as JPEG. The result is read again before it is offered; anything that can't be read is refused, never called clean.
  Checked on real JPEG/PNG/WebP files: pixel-identical. Android can hide the GPS tag from Recon, and the screen says so. Files are named `photo.<ext>` (original names hold dates).
  Sharing uses the app's only `FileProvider` (`<package>.share`, `cache/share`, one file, deleted at the next start). A picture shared INTO Recon opens here (`IncomingText.photo`: `content://` only, never Recon's own provider).
- **Guides** (`domain/Guides`, `ui/guides`, routes `guides`, `guides/{id}`): what to do after a scam link, hacked account, leaked card/SSN, SIM swap, payment or lost phone. US advice and official links only (FTC, FCC, IRS, USA.gov; looked up December 2026).
  Ticks are stored by position in `HandledRepository` (`guideKey`, so they are in backups): only ADD steps at the end. Opened from the Lab, a scam verdict, the action plan, and a breach that leaked ID or card numbers (`Guides.forLeak`).

## Phone check-up, Home redesign (added 2026-12-24)
- **Phone check-up** (`domain/PhoneCheck` pure; `data/phone/PhoneInspector`, `PhoneCheckStore`; `ui/phone`, route `phone`, tile on Home): screen lock, age of the security patch, USB debugging, and apps that can read the
  screen (accessibility), read notifications, are a device admin or the keyboard, hide their icon, or came from outside a known store. System apps are left out. Needs `QUERY_ALL_PACKAGES` (a hidden app is what narrower queries miss).
  The app list is never saved, logged or sent. "I know it" and "new since last time" are hashes of app + powers, so an app that gains a power comes back. Not in backups. A failed read never says "all clear".
  "Compare my apps" downloads HIBP's public list on a tap and matches package names to breached domains on the phone (`PhoneCheck.breached`); wording stays "the service was breached".
  Checked on a real Android system only by `DeviceTest.phoneCheckReadsTheRealDevice` (emulator in the PR checks).
- Stalkerware safety: the page and the guide `spied` say to get advice BEFORE removing anything, since removal can tip off whoever installed it (FTC). Keep that first.
- **Home**: `HomeStatus` feeds eight fixed tiles (lit when there is something to do; the guides are the last one); Name/Address/Photo/List are lookups. The radar takes the height that is left (never below 210dp) and its text never goes under 9sp.

## Two-step sign-in, registry record page (added 2026-12-24)
- **Two-step sign-in** (`domain/TwoStep` pure; `ui/twostep`, route `twostep`, tile on Home and a row on the action plan): which accounts to lock first, from the latest scan of each target (mailbox, then breach, then found account).
  It contacts nobody and can't see whether a service has it on: the user marks On / Not used. Links are the services' own help pages, looked up December 2026: re-check them now and then.
  Marks sit with the ticked steps (`HandledRepository.setTwoStep`, hash of the service id + `TwoStepChoice` position), so they are in backups: never rename or reuse an id, and only add choices at the end.
- **Registry record page**: `Finding.registryRecord()` (`domain/RegistryRecord`) takes the detail text apart for display (address, status, offenses, notes). Every line it doesn't know lands in `notes`, so nothing is dropped.
  If the adapter's wording changes, change this parser with it. Still neutral, live only, never stored.
