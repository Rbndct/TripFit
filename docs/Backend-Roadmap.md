# Trippings — Backend & Data Pipeline Roadmap

**Last Updated:** November 2026  
**Target Platform:** Android (Java 11, minSdk 24, compile/targetSdk 37)  
**Backend Infrastructure:** Supabase Postgres (Free Tier) + PostgREST + Edge Functions + Python ETL Pipeline  

---

## 1. Overview & Architecture

Trippings (formerly TripFit) uses an offline-first, client-driven architecture backed by a free, zero-ops backend stack. The system is designed to keep heavy, rate-limited third-party API processing off user devices while providing instant offline trip management.

```
          FREE DATA SOURCES                   OUR BACKEND (Supabase Free Tier)                 ANDROID CLIENT (Java 11)
┌───────────────────────────────────┐   ┌─────────────────────────────────────────┐   ┌────────────────────────────────────┐
│ Nominatim (Geocoding / BBox)      │   │  Supabase Postgres DB                   │   │  TripRepositoryImpl                │
│ Overpass (OpenStreetMap POIs)     │──►│   cities, places, trips, items, expenses│──►│   Room SQLite (Offline DB)         │
│ OpenTripMap (Rated Attractions)   │   │  PostgREST Auto-Generated REST API      │   │   PrototypeStore (SharedPreferences) │
│ Wikidata / Wikipedia (Popularity) │   │  ORS Edge Function Proxy (Secret Key)   │   │  Retrofit + OkHttp                 │
│ Wikivoyage (Travel Guides)        │   │  GitHub Actions Ingestion ETL (Python)  │   │  No API keys shipped in APK        │
└───────────────────────────────────┘   └─────────────────────────────────────────┘   └────────────────────────────────────┘
```

---

## 2. Implementation Status & Roadmap Phases

### Phase 0: Foundations & Core Schema (Status: done in repo; live apply unverified)
- **Supabase Postgres Database Schema**: Created canonical tables (`cities`, `places`, `trips`, `itinerary_items`, `expenses`) with foreign keys, indexes, and Row-Level Security (RLS) policies on all 5 tables, lines 81-121 of the migration ([supabase/migrations/20261026034613_initial_schema.sql](../supabase/migrations/20261026034613_initial_schema.sql)).
- **Android Network Plumbing**: Built [RemoteDataSource.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/RemoteDataSource.java) and [SupabaseApi.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/SupabaseApi.java) via Retrofit + Gson, with graceful offline fallbacks. Used in `TripRepositoryImpl` and tested. (Status: done)
- **Secrets Plumbing**: Wired `SUPABASE_URL` and `SUPABASE_ANON_KEY` from `local.properties` into `BuildConfig`. (Status: done)
- **ORS Edge Proxy** (exists, deploy unverified): Supabase Edge Function ([supabase/functions/ors-proxy/index.ts](../supabase/functions/ors-proxy/index.ts)) to proxy OpenRouteService requests securely. Whether it is deployed is not verifiable from the repo.

### Phase 1: Ingestion Pipeline & Seed Cities (Status: exists, unverified live)
- **Python ETL Pipeline**: Implemented standalone Python pipeline ([pipeline/](../pipeline/)) with adapters for Nominatim, Overpass, OpenTripMap, Wikidata, and Wikivoyage.
- **Cross-Referencing & Enrichment**: Deduplication using Wikidata ID and geographic proximity ($\le 50\text{m}$); automated `is_hidden_gem` classification based on MediaWiki sitelink counts.
- **Test coverage**: Every adapter now has offline tests with fixtures. Known latent bug: `enrich.enrich` raises `KeyError` for a place with no `sources_json` (adapters always set it, so it does not occur in the pipeline).
- **Automated Workflow**: Configured scheduled GitHub Actions job ([.github/workflows/ingest.yml](../.github/workflows/ingest.yml)) running weekly for seed cities (**Tokyo, JP** and **Manila, PH**). The workflow passes `SUPABASE_URL`, `SUPABASE_SERVICE_KEY`, `ORS_API_KEY`, and `OPENTRIPMAP_API_KEY`. No successful scheduled run is verifiable from the repo.

### Phase 2: Offline-First Client Persistence & Search (Status: partial)
- **Room SQLite Local Database**: `TripFitDatabase` v2. The DAOs for trips, itinerary items, places, and cities are used by `TripRepositoryImpl`. The unused expense DAO and entity were removed (migration 1→2 drops the `expenses` table); expenses persist via `PrototypeStore`.
- **Persistent App Store**: `PrototypeStore` (SharedPreferences + Gson) persisting expenses, per-stop costs, budget limits, travel modes, journal notes, companions, and votes across app restarts. (Status: done, tested)
- **Unified Repository**: `TripRepositoryImpl` coordinating Room, `PrototypeStore`, and `RemoteDataSource` with main-thread callback delivery.

### Phase 3: OpenRouteService Matrix Integration (Status: done, verified on emulator)
- **ORS Edge Proxy Integration**: [OrsDataSource.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/OrsDataSource.java) and [OrsApi.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/OrsApi.java) with typed DTOs ([OrsProxyRequest](../app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/dto/OrsProxyRequest.java), [OrsMatrixResponse](../app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/dto/OrsMatrixResponse.java)) call the Matrix API through Supabase Edge Function `ors-proxy`. Only `fetchMatrixSync` exists; there is no directions call. TRANSIT and null modes return no profile and are never sent to ORS, because ORS has no transit profile.
- **Wiring**: [TravelTimeRepository.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/TravelTimeRepository.java) fetches one matrix per (day, mode) and [TravelPrefetcher.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/TravelPrefetcher.java) prefetches it. [OptimizeActivity.java](../app/src/main/java/com/itismob/s01/group01/tripfit/OptimizeActivity.java) and [MainActivity.java](../app/src/main/java/com/itismob/s01/group01/tripfit/MainActivity.java) trigger the prefetch. [LegTimes.java](../app/src/main/java/com/itismob/s01/group01/tripfit/prototype/LegTimes.java) holds per-leg times, and [RoutePreview.java](../app/src/main/java/com/itismob/s01/group01/tripfit/prototype/RoutePreview.java) has lookup overloads that use them. Stop order always uses estimates, and transit keeps estimates.
- **Unit Testing**: [OrsDataSourceTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/data/OrsDataSourceTest.java), [LegTimesTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/prototype/LegTimesTest.java), [RoutePreviewLegTimesTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/prototype/RoutePreviewLegTimesTest.java), [TravelTimeRepositoryTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/data/TravelTimeRepositoryTest.java), and [TravelPrefetcherTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/data/TravelPrefetcherTest.java).

### Phase 4: Open-Meteo Weather & Live Currency Sync (Status: done)
- **Open-Meteo Weather API**: [OpenMeteoDataSource.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/OpenMeteoDataSource.java) and [OpenMeteoApi.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/OpenMeteoApi.java) query keyless daily forecasts (`weathercode`, `temperature_2m_max`, `precipitation_probability_max`) with `forecast_days=16`.
- **Wiring**: [WeatherRepository.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/WeatherRepository.java) fetches and caches forecasts; [WeatherCodes.java](../app/src/main/java/com/itismob/s01/group01/tripfit/prototype/WeatherCodes.java) maps Open-Meteo codes to app conditions, [WeatherSource.java](../app/src/main/java/com/itismob/s01/group01/tripfit/prototype/WeatherSource.java) tags each day's origin, and [WeatherMerge.java](../app/src/main/java/com/itismob/s01/group01/tripfit/prototype/WeatherMerge.java) merges live data into stored days. [WeatherActivity.java](../app/src/main/java/com/itismob/s01/group01/tripfit/WeatherActivity.java) fetches on open and labels each day Live, Sample, or Your pick. Days past the 16-day window stay sample. Only Tokyo and Manila resolve coordinates; an unknown city makes no request.
- **Live Exchange Rates**: Live Frankfurter ECB rates sync in [CurrencyRepository.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/CurrencyRepository.java) initialized at startup via `startCurrencyRates` in [TripFitApp.java](../app/src/main/java/com/itismob/s01/group01/tripfit/TripFitApp.java), with consumers in `BudgetActivity` and others. (Status: done, tested)
- **Unit Testing**: [WeatherRepositoryTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/data/WeatherRepositoryTest.java), [WeatherCodesTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/prototype/WeatherCodesTest.java), [WeatherSourceTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/prototype/WeatherSourceTest.java), [WeatherMergeTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/prototype/WeatherMergeTest.java), [PrototypeStoreWeatherTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/prototype/PrototypeStoreWeatherTest.java), [DemoCatalogCoordsTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/prototype/DemoCatalogCoordsTest.java), [OpenMeteoDataSourceTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/data/OpenMeteoDataSourceTest.java), and [OpenMeteoDataSourceForecastTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/data/OpenMeteoDataSourceForecastTest.java).

### Phase 5: Authentication, Trip Backup & Calendar Event Generation (Status: auth and backup built on branch feat/auth-trip-backup; SQL applied and RLS-checked live on 2026-12-01; Google sign-in verified live; backup upload verified on the device side 2026-12-02, server row not yet checked; Google Calendar sync built, not device-verified; .ics export done)
Design and decisions are in [ADR-001-authentication.md](ADR-001-authentication.md). On 2026-12-01 the two migrations below were applied to the live Supabase project and checked there (see Verified). Google sign-in has been exercised against the live project (a Google-provider user exists in `auth.users`, 2026-12-01). On 2026-12-02 a real trip and its edits reached `BACKED_UP` on the device (see [Plan-Backup-and-Calendar-Verification.md](Plan-Backup-and-Calendar-Verification.md), which also lists what is left); the server row and email sign-in have not been checked.

**Built in the repo (branch feat/auth-trip-backup):**
- Real email and password sign-up and sign-in over Supabase Auth REST, an encrypted `SessionStore`, single-flight token refresh, launch routing, sign-out, and an expired-session path back to Login (ADR tasks 2-7). The Google chooser stub is gone. Google sign-in (ADR task 10) is built over Credential Manager and the Supabase ID-token grant, and verified live on 2026-12-01: a real emulator sign-in created a Google-provider user in the live `auth.users`. The Supabase Google provider is enabled live and the Android and Web OAuth clients exist; `GOOGLE_WEB_CLIENT_ID` is read from `local.properties`, and the button is hidden when it is blank. If old Play services rejects the button request (NoCredentialException), the provider retries once with the Google ID option.
- Local trips are scoped to the signed-in owner (Room owner column). `PrototypeStore` documents are keyed by trip id and global to the device.
- Opt-in, per-user, upload-only trip backup (ADR task 11): a consent switch with a disclosure on Profile, a WorkManager upload worker, and a `trip_documents` migration. Archive and restore of trips replaces delete; it is a flag in the trip document that is uploaded with it.
- SQL, applied live on 2026-12-01: `supabase/migrations/20261129000001_auth_rls_hardening.sql` (ADR task 9), `20261129000002_trip_documents.sql`, and pgTAP files `supabase/tests/database/trips_rls.test.sql` (plan 6) and `trip_documents_rls.test.sql` (plan 33). `trip_documents` grants authenticated only select, insert and update (no DELETE grant or policy), rejects anonymous JWTs on insert and update, caps rows at 100 per user and docs at 1 MB, and sets `updated_at` and tombstones on the server.

**Verified (measured on 2026-12-01):**
- `./gradlew compileDebugJavaWithJavac compileDebugAndroidTestJavaWithJavac testDebugUnitTest lintDebug` after the Google sign-in work: 1428 unit tests, 0 failures, and `lintDebug` succeeds with 30 reported issues (the figure in `docs/Lint-Triage.md` is 29; the difference was not investigated). The latest run, after the Google ID-option fallback, is 1433 unit tests with 0 failures. The instrumented suite figure below predates the Google work and was not re-run.
- Instrumented suite on the TripFit_Lite emulator (API 34): 178 of 178 passed, including `ArchiveTripFlowTest` and `SignOutFlowTest`.
- Auth, `SessionStore`, refresh and backup logic run against fakes and mock web servers only.
- Local SQL (2026-12-01): all four migrations replay cleanly twice with `supabase db reset`, and all 39 pgTAP assertions pass (`trips_rls` 6 of 6, `trip_documents_rls` 33 of 33), run through `psql` in the DB container because `supabase test db` fails on a broken `pg_prove` image (`exec format error`, most likely a truncated pull during a disk-full incident). `supabase db lint` reported no schema errors.
- Live SQL (2026-12-01): both migrations applied to the live project and checked: `trips.user_id` is NOT NULL with default `auth.uid()`; 4 policies each on `trips`, `itinerary_items` and `expenses`, all `authenticated`-only; `trip_documents` has RLS on, only select, insert and update for `authenticated`, nothing for `anon` or `public`, 3 policies, 4 triggers, and trigger functions not callable through the API. The live migration history now matches the repo versions. Security advisors: 0 findings. Performance advisors: 1 warning (`auth_rls_initplan` on the `trip_documents` insert and update policies, probably the linter's pattern match on `auth.jwt()->>...` inside `(select ...)`) and 5 informational unused-index notes on tables with no traffic. Rollback SQL is in `supabase/rollback/`.
- Live RLS simulation (2026-12-01): one database block that always rolls back created two fake users and ran 50 checks as the `authenticated`, `anon` and no-subject roles; all 50 passed (cross-user access on `trip_documents`, `trips`, `itinerary_items` and `expenses`, the 100-row and 1 MB caps, anonymous-JWT rejection, server-set `updated_at`, terminal tombstones, public read of `cities` and `places`). Afterwards every user and app table was back to 0 rows. This impersonates JWT claims inside Postgres; it did not use real signed tokens over PostgREST.

**NOT verified / not done:**
- `supabase test db` itself has not run (broken `pg_prove` image); the pgTAP files were run through `psql` instead. Not tested: two parallel inserts racing the 100-row cap, the `auth.users` delete cascade, and `TRUNCATE` or `TRIGGER` privileges, which `anon` and `authenticated` still hold by default on the older tables (RLS does not cover them and PostgREST does not expose TRUNCATE; revoking them is a candidate follow-up migration).
- No live end-to-end run from the app: no real sign-up, sign-in, refresh or backup upload against the project. The live RLS check was done by SQL impersonation, not over REST with signed tokens.
- ADR task 1 (dashboard settings) is only partly confirmed. Read from the public auth settings endpoint on 2026-12-01: email confirmation on, anonymous sign-ins off, Google provider enabled, sign-ups open. Not confirmed or recorded: password policy, refresh-token rotation, session time-box. SMTP is the default mailer with a 2 emails per hour project limit. `supabase/config.toml` has no `[auth]` section.
- The auth test fixtures are provisional, written from documentation and not checked against live responses.
- Not built: `ors-proxy` per-user auth (ADR task 8). Google sign-in (task 10) works end to end on the emulator (user row confirmed live); the new Espresso tests (`LoginGoogleFlowTest`) were compiled but not run, and the logcat token-leak check is still pending. "Newer `updated_at` wins" is not implemented (last upload wins), and no UI sets `deleted_at`. Restore from backup is out of scope.

**Ordered conditions before the live migration apply (S1) and the live test (S9). Status on 2026-12-01: 1 to 6 done (2 via `psql`, see Verified); 7 partly done (RLS simulation passed, real Google sign-in passed, backup upload not yet).**
1. Fix the migration list so it matches the renamed versions `20261026034613` and `20261026034906` (the repo files were renamed from `20261102...`; check the live migration history and repair it if it differs).
2. Run `supabase test db` green on a local stack (needs Docker). Fix any SQL or pgTAP error first.
3. In the dashboard, confirm anonymous sign-ins are disabled and email confirmation is on, and record those settings (and the rest of task 1) in this repo.
4. Re-confirm the live `trips` table has 0 rows (the hardening migration deletes rows with a null `user_id`).
5. Apply the hardening migration, then `trip_documents`.
6. Run the Supabase security and performance advisors and address what they report.
7. S9 live test, with throwaway accounts on a mailbox the tester controls: two-account RLS checks over REST (A cannot read, update or delete B's rows), the 100-row and 1 MB cap checks, a denial check with the anon key, a logcat check that no tokens or trip contents are logged, backup consent on for account A and off for account B, then cleanup of the test rows and users.

- **Calendar iCalendar (.ics) Export**: Exporting standard `.ics` files with UTC event times, locations, and folded text in [CalendarSyncActivity.java](../app/src/main/java/com/itismob/s01/group01/tripfit/CalendarSyncActivity.java) (lines 55, 171-190); formatting lives in `prototype/TripExport.java:142-163` and is tested in `TripExportTest`.

### Phase 6: Secondary City Ingestion & Group/Journal Support (Status: partial)
- **Secondary Target Cities**: Configured in `pipeline/config.py` (Osaka, Kyoto, Cebu City, Bangkok, Singapore, Hanoi, Kuala Lumpur). These are not in `OfflineData.java`.
- **Local Group & Journal Persistence**: [GroupActivity.java](../app/src/main/java/com/itismob/s01/group01/tripfit/GroupActivity.java) (companions, votes, cost splitting) & [JournalActivity.java](../app/src/main/java/com/itismob/s01/group01/tripfit/JournalActivity.java) (persistable photo URIs and memory notes). (Status: done) Covered by instrumented tests in `GroupJournalScreenTest`; there is no JVM test for photo-URI persistence.

---

## 3. Environment Variables & Secrets Reference

| Variable | Scope | Purpose | Where Stored |
| --- | --- | --- | --- |
| `SUPABASE_URL` | Android App & Pipeline | Supabase PostgREST base endpoint | `local.properties` / GitHub Secrets |
| `SUPABASE_ANON_KEY` | Android App & ORS Proxy | Public publishable key (RLS-gated) | `local.properties` / GitHub Secrets |
| `SUPABASE_SERVICE_KEY` | Pipeline Only | Admin key to write `cities` & `places` (bypasses RLS) | GitHub Secrets (Never in APK) |
| `ORS_API_KEY` | Edge Proxy & ingest workflow | OpenRouteService API key | Supabase Function Secret and GitHub Secrets (Never in APK) |
| `OPENTRIPMAP_API_KEY` | Pipeline Only (Optional) | OpenTripMap attraction ratings key | GitHub Secrets (Optional) |

---

## 4. Verification & Testing Commands

### Android Application
```bash
./gradlew compileDebugJavaWithJavac   # Check Java compilation
./gradlew testDebugUnitTest            # Run unit tests (1369 at last measurement)
./gradlew lintDebug                    # Check Android lint
./gradlew assembleDebug                # Build debug APK
```

Instrumented tests: 178 passed, 0 failed (TripFit_Lite emulator, API 34, 2026-12-01).

### Python Ingestion Pipeline
```bash
pip install -r pipeline/requirements.txt
python -m unittest discover -s pipeline/tests -t .    # Run 44 pipeline unit tests (measured, all pass)
python -m pipeline.main --cities "Tokyo,JP" "Manila,PH" # Ingest city data locally
```

---

## 5. Not verifiable from the repo

- Live RLS behaviour with real signed tokens over REST. The auth and `trip_documents` SQL was applied and checked on 2026-12-01 (see Phase 5).
- The Supabase Auth dashboard settings other than those read from the public settings endpoint (task 1 in ADR-001).
- `ors-proxy` Edge Function deploy and the `ORS_API_KEY` function secret.
- GitHub Action secrets (`SUPABASE_URL`, `SUPABASE_SERVICE_KEY`, `ORS_API_KEY`, `OPENTRIPMAP_API_KEY`) and a successful scheduled run.
- Live ingest output.
- `ors-proxy` (version 3) is deployed with `ORS_API_KEY` set and verified: a valid matrix request returns durations, and `directions`, a bad profile, fewer than 2 or more than 25 points, an out-of-range latitude, non-JSON, an oversize body and a missing JWT are all rejected. The ORS host moved from the deprecated `api.openrouteservice.org` (HTTP 410) to `api.heigit.org/openrouteservice`. The rate limit is per function instance and best-effort. 
- A day stored as Live keeps its Live label when later viewed offline.
