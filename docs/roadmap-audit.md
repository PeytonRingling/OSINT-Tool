# Recon review after 0.1.67

This review covers the Android app, test fixtures, dependency catalog and recent workflow history. No live registry data or real investigation subjects were used.

## Findings addressed

- The QR and message handoff ran a redirect trace immediately. Inspection now displays the parsed host locally. Network actions require a separate tap. Large QR photos are decoded at bounded dimensions off the UI thread.
- A long unbroken text block could exceed the PDF page and be clipped. The writer now paginates at complete layout lines.
- Original file hashes and rendered-page hashes serve different purposes. Evidence Studio labels them separately and checks against saved entries. A matching digest alone cannot establish a claim or a chain of custody.
- Source status lacked a single session view. The new dashboard distinguishes module completion from HTTP observations, including denied or rate-limited tile responses. It does not store raw request URLs or exception messages.
- Pan and zoom previously used stale viewport dimensions after resizing. The gesture handlers now track changed bounds, honor touch slop and avoid recomputing sorted coordinate strings during movement.
- Registry detail verification and correction guidance now appear alongside approximate-position warnings. Record details can be expanded in the results list. Registry records remain excluded from case reports and bundles.

## Existing capabilities retained

Case target graphs and change timelines, English OCR, separate encrypted case-notebook transfers, password-protected app backups, device authentication with configurable lock delay, and the privacy check were already available. The new connections view links notebook entries within one case using shared citations, file hashes or labels. Folder labels are flat. Search includes saved text only. External archive browsing uses the Wayback Machine. Source assessments are transparent user judgments with citation cues.

## Follow-up maintenance

Of 45 directly versioned library entries, 44 were checked against Google or Maven Central and the OCR library against its upstream release. The following newer stable versions were available at review time. This comparison excludes plugins, transitive dependencies and versions selected by the Compose BOM.

| Library | Pinned | Available |
| --- | --- | --- |
| AndroidX Core KTX | 1.19.1 | 1.20.0 |
| libphonenumber | 9.0.45 | 9.0.46 |
| geocoder | 3.45 | 3.46 |
| carrier | 2.45 | 2.46 |

Keep the three phone metadata packages aligned when upgrading. Validate AndroidX against the compile SDK. The project pins Kotlin for Hilt metadata compatibility. Review the older Node runtime actions and setup-java v4 before the next workflow maintenance update. Weekly Dependabot updates are configured.

The most recent scheduled site check succeeded after an earlier startup failure. This is limited to its configured fixtures and services. Use the in-app health panel for current device observations. The review did not exercise every live integration, biometric hardware, camera, storage provider or proxy. Verify these on a phone before relying on them.
