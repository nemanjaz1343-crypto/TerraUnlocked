# TERRA release preparation — 19 December 2026

**Status: NOT READY FOR PUBLIC DISTRIBUTION.** Baseline v0.5.42 (933d484ce8ed9808fc120d789d78b971da212024). This is source preparation, not a new APK version or approval to publish. Keep v0.5.42 immutable; increment versionCode/versionName only when producing an authorized new release. Do not merge or publish until review and evidence gates are recorded.

## Changes in the preparation branch

- Persistent Offline preference before initialization. All 17 previously direct application HTTP connections now route through `TerraNetwork.open`; additionally check map SDK connection settings. Existing requests may finish, third-party SDKs and Android location services are independent. Offline is not a claim of zero network emissions or downloaded 3D maps.
- Search uses the viewed map centre rounded to two decimal places, not a precise GPS fix. Weather requests use a rounded coordinate; automatic path recovery is off until enabled, with explicit disclosure for manual recovery. Existing raw GPS/Journal remain local; no changes to tracking filters or data formats.
- Cached event feed remains visible on resume; its existing TTL controls automatic requests. The tile prefetch zoom delta is reduced to 1. Bulk raster area downloading has been removed because public OSM standard tiles do not support this use. No unfiltered raster fallback was activated. Real offline 3D maps require an independently approved and licensed vector source/package.
- Added explicit location tracking disclosure before requesting permission, a privacy/data settings dialog, visible map attribution, and disabled Android automatic app backup with data-extraction exclusions. User-initiated ZIP export remains available. Test device transfer/restore on real Android versions; OEM behavior may differ and previously made copies are not retroactively deleted.
- Separate distribution configuration: default GitHub builds keep existing updater and permission; `-PterraDistribution=play` excludes install-package permission and routes updates to Google Play only, targets API 36, and disables the free weather endpoint pending suitable commercial terms. Both builds keep `com.terraunlocked`. AGP 8.10.1 supports API 36 with Gradle 8.11.1. Build/signing verification is required. Android 16 edge-to-edge/resizing and native 16 KB page-size compatibility need real tests.

## Network and provider inventory (static source review; runtime verification pending)

| Host / component | Data sent or requested | Purpose and control |
|---|---|---|
| OpenFreeMap / OpenMapTiles; MapLibre | viewed tile coordinates, style and network metadata | 3D/vector map; map SDK offline flag, attribution |
| Mapzen/AWS elevation tiles | viewed terrain tile coordinates and network metadata | relief; MapLibre SDK |
| OSM / CyclOSM raster providers; osmdroid | tile coordinates, IP/metadata if accessed | no area prefetch; current filtered vector design is not an offline package |
| Overpass mirrors (`overpass.private.coffee`, `overpass-api.de`, `overpass.kumi.systems`) + OSM API | viewport/area, building or OSM object IDs; recovery sends visible region, not track/timestamps | nearby places, beach/footpath, mall, building and user-initiated/optional recovery |
| Photon (komoot) | entered search text; approximate viewed center | search; debounced and blocked by Offline |
| Open-Meteo | rounded coordinates, network metadata | weather; disabled for Play pending permitted provider terms |
| GitHub API/raw/CDN | release check, APK (standalone only), event feed, network metadata | updates and curated public events; Offline blocks requests |
| Ticketmaster | viewed area, optional user-supplied API key, network metadata | optional live events; provider terms and key controls need review |
| Google Maps short-link resolver | user-provided URL when selected; network metadata | link resolution; no scraping; HTTPS only |
| External source links and reporting | browser requests initiated by user | separate browser policies; never post GPS logs/backups in public issue tracker |
| Android/GMS fused location + GNSS | platform-dependent; system settings govern location assistance | GPS/position; app Offline is not airplane mode and cannot promise OS-level radio silence |

No developer analytics/advertising SDK is declared in the inspected Gradle dependency list. Transitive SDK traffic, crash reporting, provider redirects/retention and Android behavior still need packet-capture and dependency review. Do not claim zero collection or tracking based on this table.

## Provider readiness

- https://www.openstreetmap.org/copyright — attribution and ODbL; verify data redistribution and derivative-database obligations.
- https://operations.osmfoundation.org/policies/tiles/ — public standard tiles prohibit bulk/offline prefetch. No bulk downloads in the candidate.
- https://openfreemap.org/ — offers public online tiles and downloadable data; evaluate lawful UAE use, filtered vector coverage, device storage and terms before offline package integration.
- https://github.com/komoot/photon — public demo throttles extensive usage; plan production service or agreed capacity before scaling, with data retention review.
- https://open-meteo.com/en/terms — free API is non-commercial; Play build disables it until a suitable provider arrangement. Separate data attribution remains required.
- Overpass mirrors, terrain, event catalog/feeds, metro sources, Ticketmaster and optional user API key: verify current usage/redistribution, privacy, attribution, caching and commercial-use policies individually. Public access does not prove permission for distribution in a jurisdiction.

## Build and publication controls

- `gradle :app:testDebugUnitTest :app:assembleDebug` — standalone regression; do not distribute output.
- `gradle -PterraDistribution=play :app:testDebugUnitTest :app:bundleRelease` — local/CI unsigned store preflight; run `scripts/verify_play_manifest.py` on merged release manifest. No signed artifacts should be uploaded by the PR job.
- Preserve existing signing certificate for direct upgrades. Before Play enrollment, verify app signing key import or choose a documented separate migration; never place keys in the repo. Do not uninstall existing app before verifying a private ZIP backup. The same app ID alone is insufficient for an in-place update.
- Use real captures only. Native libraries need 16 KB page-size check; Android 16 visual/insets and background service testing on devices is mandatory.
- Google Play privacy policy URL (within listing and app), Data safety declaration, foreground services/background location declaration and screen recording are pending owner review. Verify requirements at https://support.google.com/googleplay/android-developer/answer/9799150 and https://support.google.com/googleplay/android-developer/answer/11926878.
- New personal Play Console accounts created after 13 November 2023 require at least 12 continuously opted-in testers for 14 days before applying for production access: https://support.google.com/googleplay/android-developer/answer/14151465 . Do not solicit testers or publish until regulatory/distribution clearance is confirmed.
- FGIC and local-authority applicability, data/3D licensing and appropriate UAE legal advice remain external release gates. Store availability of similar products is not clearance.

## Physical QA: mandatory evidence, not assertions

Use a disposable profile, not a personal GPS export. Export a baseline archive and check byte/hash manifests for notes/media and counts for records. Run the existing regression suites. Save logs privately, with redacted coordinates and no secrets.

| Test | Procedure / proposed acceptance | Evidence status |
|---|---|---|
| Upgrade | Same-signer update over older release; verify GPS history, Journal, media, pins, journeys, settings preserved | NOT RUN |
| Backup/restore | Export, legacy/current import, invalid ZIP, cancel, low storage and force-stop recovery; original test profile remains consistent | NOT RUN |
| GPS field | 30 min open sky, 30 min ordinary dense streets, 30 min locked screen; compare reference trace, longest gaps, accuracy, false reveals and battery | NOT RUN |
| Offline privacy | Toggle offline, relaunch, confirm persistence; track with no map network at OS level; compare DNS/HTTP/network counters with airplane mode; verify cached content and user-generated data | NOT RUN |
| Online/network | Inspect network with controlled test profile; record destinations/bytes and trigger, without recording precise coordinates; switch Wi-Fi/mobile; check optional recovery and rounded weather/search | NOT RUN |
| Map | 1x/10x/30x disposable history, pan/zoom/tilt, map rotation, objective focus; measure p50/p95/p99 frame times, startup and PSS; compare v0.5.42 baseline | NOT RUN |
| Battery | Fixed 30-minute route/device/screen/brightness; compare battery %/mAh and background reliability; no unverified battery claims | NOT RUN |
| Permissions | Android 10–16; grant/deny/revoke location, audio, notifications; stop from app and notification; no recording before consent | NOT RUN |
| Accessibility | TalkBack/Switch Access, 130%/200% font, outdoors/small screens, rotation/tablet and API 36 system bars; test both themes | NOT RUN |
| 16 KB | Play AAB native library alignment + actual 16 KB emulator/device verification | NOT RUN |
| First run | 5 new testers independently discover TRACK/LOCATE/Journal/STOP in 1 minute; collect friction | NOT RUN |
| Cohort | 12–15 participants, 14 days; anonymized feedback and regressions only | NOT STARTED |

## Release gates

No new public APK or production Play rollout before: successful CI; signed same-signer install/upgrade; recorded physical-device results and no critical P0/P1 defects; final privacy/legal/contact/provider review; CG/FGIC or competent-authority guidance and owner sign-off; Play account setup and applicable closed test. The test reports must distinguish actual measurements from proposed expectations.
