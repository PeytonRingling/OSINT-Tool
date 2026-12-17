# Recon

Personal on-device OSINT toolkit for Android (Kotlin, Jetpack Compose, Material 3 Expressive). Lookups run from the phone itself,
optionally through Tor (Orbot) or a SOCKS5 proxy. History, cases and API keys stay on the device, encrypted at rest.
See `CLAUDE.md` for design decisions, architecture and process.

Modules: breach (HIBP, LeakCheck), username sweep (~340 sites), email intel, domain (DNS, RDAP, crt.sh, Wayback, look-alikes),
phone, IP/network, crypto wallets, GitHub, photo metadata, people (open sources), the Idaho offender registry, and the Lab
(link inspector, QR, message checks, VirusTotal).

Screenshots (phone and Pixel Fold unfolded, dark and light) are in `docs/screenshots/`.

## Organizing cases

On **Cases**, select **Customize** to sort by recent activity, case name or review count. Choose whether to display target totals and the watchlist. Hiding the watchlist leaves scheduled checks running. Use **Review** or **Unscanned** alongside search to narrow the list.

### Private notebook

Inside a case, open **Notes → Private notebook**. Record a source or citation, add the evidence and context, and mark it **Unverified**, **Supported** or **Disputed**. These manual assessments belong to individual entries. They never change a scan's risk score. Search entries by source or text and combine the search with a rating filter.

Notebook entries require the encrypted database and a regular session. They stay separate from ordinary notes and are excluded from reports, evidence ZIPs and all backups. Deleting a case, clearing app data or uninstalling the app permanently removes its notebook. Ordinary notes remain part of full reports and backups.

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
