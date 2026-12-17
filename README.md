# Recon

Personal on-device OSINT toolkit for Android (Kotlin, Jetpack Compose, Material 3 Expressive). Lookups run from the phone itself,
optionally through Tor (Orbot) or a SOCKS5 proxy. History, cases and API keys stay on the device, encrypted at rest.
See `CLAUDE.md` for design decisions, architecture and process.

Modules: breach (HIBP, LeakCheck), username sweep (~340 sites), email intel, domain (DNS, RDAP, crt.sh, Wayback, look-alikes),
phone, IP/network, crypto wallets, GitHub, photo metadata, people (open sources), the Idaho offender registry, and the Lab
(link inspector, QR, message checks, VirusTotal).

Screenshots (phone and Pixel Fold unfolded, dark and light) are in `docs/screenshots/`.

## Exposure intelligence

Open **Results → Exposure intelligence** after a breach hit. Expand an event to see its provider, date, field categories and recommended actions. HIBP lists categories across the entire breach. Public LeakCheck categories apply to the whole search. Keyed LeakCheck can attribute fields to a source and confirm a masked match for the identifier you supplied. Recon saves the match flag and field names without saving the leaked values. Earlier scans have no match flag and may list only the first 60 sources.

Reports with the same normalized source name and date are grouped as possible duplicates. The breach review score uses up to 60 points for the most sensitive category, four per event excluding compilation-only events (up to 20), and 20 for a recent event within two years. This heuristic is separate from the overall scan score. Change alerts appear on the next comparable scan of the same target. They indicate new reports or additional categories, which can come from older incidents.

**Mark secured** tracks an event separately for each search and set of categories. It does not change the provider's record or the score. Temporary sessions disable tracking.

## Source health and link safety

Open **System → Sources → Source health & activity** for the latest result, elapsed time, and session totals. The dashboard observes module runs and HTTP activity from the shared clients. A completed module can contain partial findings. HTTP errors can include expected missing resources. Green checks in CI cannot guarantee that a provider is reachable from your phone. Counts stay in memory and include no queries, destination names entered by users, response bodies or credentials. Clear the activity panel to reset it.

In **Lab → QR**, inspecting a link previews its host locally. **Check domain only** uses external domain services. **Follow link** contacts the destination. The Wayback option in Evidence Studio opens the external archive in a browser or follows the app's Tor/copy preference. Only submit public URLs. Query strings, private hosts and links to the Idaho registry are rejected by the archive shortcut.

## Organizing cases

On **Cases**, select **Customize** to sort by recent activity, case name or review count. Choose whether to display target totals and the watchlist. Hiding the watchlist leaves scheduled checks running. Use **Review** or **Unscanned** alongside search to narrow the list.

In **Cases → Customize**, enable compact cards or shortcuts for creating cases, adding watches and reviewing changes. On wide screens drag the divider between the list and case details. For automatic locking use **System → Privacy & network**. Encrypted app backups and per-case notebook backups remain separate.

### Private notebook

Inside a case, open **Notes → Private notebook**. Record a source or citation, add the evidence and context, and mark it **Unverified**, **Supported** or **Disputed**. These manual assessments belong to individual entries. They never change a scan's risk score. Search entries by source or text and combine the search with a rating filter.

Notebook entries require the encrypted database and a regular session. They stay separate from ordinary notes and are excluded from ordinary reports, evidence ZIPs and regular app backups. Deleting a case, clearing app data or uninstalling the app permanently removes its notebook. Ordinary notes remain part of full reports and backups.

**Review & compare** lets you select one entry to explore related entries or two to compare side by side. Select a connection to compare it. Matches reflect shared labels, citations or recorded hashes. They are not independent corroboration. Prefix words with `#` for tags or `/` for folder labels, such as `#meeting /minutes`. Bookmark adds `#star`. Make task adds `[ ]` and completed tasks start with `[x]`. These markers are part of the encrypted text and travel with its backup. Oldest first displays an entry timeline by original capture time.

**Review selected PDF** is an explicit exception to private export exclusion. It produces a separate **unencrypted** document with the selected source labels, ratings, timestamps and text. Review the preview and remove sensitive content before saving. Suggested masks are heuristics for some contact and ID formats. They can miss secrets, names, addresses and other sensitive details.

### Evidence Studio

Go to **Cases → select a case → Notes → Private notebook → Evidence Studio**.

- **Capture page text** requests a direct public HTTPS page through Recon’s network settings. It saves a reviewable excerpt with the original URL, capture time and hash of the response body. Script-rendered content, redirects and pages over 2 MB are unsupported. A hash alone cannot prove authorship or recover the original page. For a visual record, import a screenshot from your browser.
- **Open image or PDF** previews a local image or one PDF page at a time. Photos show available camera, time and GPS-presence information. Drag to mask an area, then save a flattened PNG using the system picker. The copy has a maximum dimension of 2200 pixels. The original stays intact. Check your saved copy before sharing.
- **Extract text** runs [English OCR](docs/ocr/README.md) locally on the masked page. Check the draft, enter a useful source label and save it to search later in the notebook. Each saved entry holds an excerpt and a PNG hash. The image itself is only exported if you choose to save a PNG.
- **Back up notebook** writes a separate password-encrypted file for this case. Keep the passphrase safe. To move entries to another phone, open the destination case and use **Restore notebook**. Confirm the entry count before merging. Exact duplicates are skipped. The file limit is 16 MiB. Regular app backups still exclude private notebooks.

A file citation records the exact original SHA-256, separate from the SHA-256 of a rendered PNG. Paste a trusted digest to compare. Matching file hashes identify exact repeats among saved notebook entries in this case. Re-encoded images can have different hashes. A software tag is an editing clue, not proof of manipulation. Search uses saved OCR text from individual pages. Original files are not indexed in the background.

### Registry

**Map legend** includes independent brightness adjustments for street and satellite. Expand individual rows to read details inline. A record's detail page also offers verification and correction guidance.

Registry results now distinguish partial coverage from a confirmed empty result, show when the registry responded, and separate mapped, unmapped and approximate locations. Response time does not establish when the underlying records were updated. Registry findings remain live-only.

After acknowledging the legal notice, choose **Verify with Idaho** to repeat the lookup on the official state site. The link contains no search details. **Spot an error?** explains where to report a discrepancy. Times use your device’s local time zone.

**Map legend → Pin display** saves your preferred registry view. **Smart spread** starts with individual pins. Tap an overlap to spread nearby pins, then tap a pin to select it. Thin lines connect pins to their original map positions. Large sets open a list. **Classic** keeps every pin fixed. **Grouped** shows numbered clusters. Pins that overlap at one zoom level can represent different addresses.

Use the full-screen icon in the registry header to expand the map. Tap **Results** to show or hide the list. Tap a row to select it, or use its arrow for details. On phones, **Expand list** gives the regular results view more space. Unfolded screens keep the list beside the map.

The top map control switches between OpenStreetMap streets and Esri satellite imagery. The choice applies across maps. If the background fails to load, the registry list and pins still work. Street requests identify Recon and its version, and the tile provider can see the viewed area. Recon keeps up to 12 MiB of street tile data in memory, observes HTTP expiry and revalidates stale tiles when possible. Closing the app process clears this cache. Registry photos stay separate.

## Reviewing and sharing a case

Open **Cases → Changes → Review** to see the latest stored scan per target with increased risk, more exposures or a newly observed finding. A first scan appears only if it has exposures. A newer unchanged scan replaces the earlier flag. Count-only records stay out of Review. This view uses saved snapshots and makes no network requests.

- **Share counts only** sends totals without names, timestamps, findings or notes. This works even when global redaction is off.
- **Share filtered timeline** includes only the displayed events. With redaction on it sends counts only. Full case reports can contain notes and identifiers.
- Evidence ZIPs preserve distinct scans even when their filenames would collide. The manifest and checksums detect inconsistencies. They cannot establish who created a bundle or confirm that source claims are true.

## Build

Requires **JDK 21** and the Android SDK (platform `android-37.2`, build-tools 37).

```
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug lintDebug testDebugUnitTest
./gradlew recordRoborazziDebug     # re-record docs/screenshots
```

Pull requests run `.github/workflows/ci.yml`: a gitleaks secret scan, build, lint (any warning not in `app/lint-baseline.xml`
fails) and the unit tests. Actions are pinned to commit SHAs, and Dependabot proposes updates weekly.

Every push to `main` publishes `Recon.apk` to the rolling `latest` pre-release. The repo is public, so the in-app updater needs
no token. It installs an update only if the APK is signed with the same certificate as the installed app.

Each build is also kept as its own release, `v0.1.<build>` (the build number is the workflow run number and the app's versionCode).
The updater reads only the rolling `latest` release. A manual "Build APK" run from another branch (`gh workflow run build.yml --ref <branch>`)
publishes a test build: it moves `latest` too, and its versioned copy is a pre-release.

## Release signing

Release builds are signed with a private key kept in GitHub Actions secrets. There is no fallback key: if any secret is missing,
the release workflow stops with an error naming it and publishes nothing. Debug builds use the standard local debug key.

One-time setup, on your own computer (`keytool` ships with any JDK, including Android Studio's). Keep the `.jks` file and its
password somewhere safe and never commit them: every future update must be signed with this key.

```
keytool -genkeypair -v -storetype PKCS12 -keystore recon-release.jks -alias recon -keyalg RSA -keysize 4096 -validity 10000
base64 -w0 recon-release.jks | gh secret set RELEASE_KEYSTORE_B64 -R PeytonRingling/OSINT-Tool
gh secret set RELEASE_KEYSTORE_PASSWORD -R PeytonRingling/OSINT-Tool   # paste the keystore password
gh secret set RELEASE_KEY_PASSWORD -R PeytonRingling/OSINT-Tool        # paste the same password (PKCS12 uses one password)
gh secret set RELEASE_KEY_ALIAS -R PeytonRingling/OSINT-Tool -b recon
gh secret list -R PeytonRingling/OSINT-Tool                            # expect the four RELEASE_* names
```

On macOS use `base64 -i recon-release.jks | gh secret set ...`. Set the secrets before the first push to `main` that carries this
workflow, or that build fails at "Load release key".

Android won't install an update signed with a different key, so the switch needs one manual reinstall: export a backup in Recon
(System → Data → Backup → Export), uninstall Recon, install `Recon.apk` from the `latest` release, then import the backup and re-enter
your API keys (backups never contain keys). Until you do, the old app's in-app update fails at install time, which is harmless.
After the reinstall, in-app updates from the `latest` release work as before.
