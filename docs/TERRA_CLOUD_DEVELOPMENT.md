# TERRA Cloud — development integration
**Status:** development only. Do not publish the new APK or actual geographic content while authorization and provider/licensing review remain unresolved. Public Android release stays v0.5.42.

## Server
- Supabase PostgreSQL project eu-west-1; private schema `terra_catalog` is inaccessible to anon and authenticated.
- Four empty pack drafts, eight category templates. No user accounts, GPS, routes, journal, or media upload.
- Exposed read-only tables `public.terra_cloud_manifest` and `public.terra_cloud_pack_payload`. Anon/authenticated SELECT is explicit; no writes. Release pointer / row RLS hides payloads unless the enabled manifest lists the pack ID and matching version.
- Current manifest: schema 1, version 0, enabled=false, packs=[]; zero public payload rows. The empty manifest is reachable in principle; no real catalog distribution is enabled.
- Migrations in `supabase/migrations` reproduce the server schema; already applied on the current hosted database; don't run these a second time manually. Automatic RLS trigger migration assumes the event trigger helper exists on the hosted project.
- No private or service-role key in the repository/app. The app accepts only modern Supabase publishable keys and sends no user coordinates or identifiers to this endpoint. The provider can receive normal HTTP/network metadata including IP and the selected pack ID.

## Local emulator test (Windows, Android Studio)
1. Download the source archive from this draft branch and extract it. Open the extracted directory (contains settings.gradle.kts) in Android Studio.
2. Append `terraCloudDev=true` to the project's existing gradle.properties; sync Gradle using JDK 17 and build/run the **debug** variant on the Pixel emulator. This test build has application ID com.terraunlocked.cloudtest and label TERRA Cloud Dev; the released app and its data are separate. Public APK updater is disabled in the dev build.
3. In Supabase Dashboard > Project Settings > API Keys, copy the **publishable** key (sb_publishable_ prefix). Never enter a database password, service role key, or sb_secret_ key.
4. In the test app: Settings > Data > Backup / Data > EXPERIENCE PACKS / CLOUD > Connect to TERRA Cloud. Paste the publishable key. Current expected status: CLOUD / CONNECTED — NO PUBLISHED PACKS, and dialog title "Connected · publishing paused".
5. Press Sync catalog now; switch Offline ON and repeat: it must not make new requests. Switch back OFF. Restart the app; persisted manifest should be available and automatic foreground refresh occurs if due.
6. No plaintext APK/AAB upload or new GitHub Release is part of this PR. If a one-time recipient certificate is present, CI verifies the isolated debug APK and uploads only an authenticated AES-256-GCM CMS encrypted artifact for private delivery. The decryption key stays outside GitHub.

## V1 protocol, no live editorial access
Manifest GET:
`/rest/v1/terra_cloud_manifest?id=eq.catalog&select=schema_version,catalog_version,enabled,packs`.
It contains a single row, version >=0 and up to 250 metadata entries; each :: id (UUID), country_code (ISO2), name, description, objective_count (0–1500). Each version is immutable once visible. An enabled manifest must increment version for any payload change. Withdrawal disables the manifest or removes a pack in a new version.
Pack GET:
`/rest/v1/terra_cloud_pack_payload?catalog_version=eq.VERSION&pack_id=eq.UUID&select=payload`.
Payload: id (same UUID), country_code (same ISO2), destinations (up to 1500), experiences (up to 200).
Each destination: id UUID, name, category_slug, latitude, longitude, description, source_url HTTPS, source_license, attribution, minimum_zoom (0–24). Each experience: id UUID, name, description, destination_ids (ordered UUIDs from that same pack). Parser rejects invalid coordinates, unsupported schemas, unresolved references, oversized data and invalid licenses/links. The app downloads no photo binary yet; the separate destination/media tables are for future authorized content.
A valid payload must match the manifest objective count. Publish materialized validated snapshots only, never grant API permissions on editor tables. Future Studio publisher must verify approved content, sources and media permissions and use a single transaction for payloads and manifest pointer. No publisher is implemented or enabled yet.

## Client constraints
- Development-only feature; production and Play builds remain unchanged apart from compiled inactive code. A fixed HTTPS Supabase endpoint, no redirects, publishable key only, existing TerraNetwork Offline gate.
- Automatic index check on foreground startup/resume at most every 30 minutes after success (five-minute cooldown on failure); manual refresh. One installed pack at a time in private local cache; version change updates that pack, failed requests retain the last successful snapshot, confirmed disabled/removed pack clears it. User-selected pinned destinations remain local with a stable cloud_ UUID and source link even when a pack is replaced. Automatic live refresh is foreground only, not persistent socket or background service.
- Pack browser, experience list, objectives / map interactions, same existing GPS/photo proof rules. Current disabled feed means real map content is not present and no field test has been conducted; synthetic parser tests cover protocol only.
- Future: authenticated TERRA Studio editor, explicit content publisher, ability to install multiple packs, incremental pack revisions, data licensing and regulatory permission, Android emulator/physical-device QA.
