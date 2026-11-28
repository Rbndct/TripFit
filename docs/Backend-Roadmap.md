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
- **Supabase Postgres Database Schema**: Created canonical tables (`cities`, `places`, `trips`, `itinerary_items`, `expenses`) with foreign keys, indexes, and Row-Level Security (RLS) policies on all 5 tables, lines 81-121 of the migration ([supabase/migrations/20261102000001_initial_schema.sql](../supabase/migrations/20261102000001_initial_schema.sql)).
- **Android Network Plumbing**: Built [RemoteDataSource.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/RemoteDataSource.java) and [SupabaseApi.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/SupabaseApi.java) via Retrofit + Gson, with graceful offline fallbacks. Used in `TripRepositoryImpl` and tested. (Status: done)
- **Secrets Plumbing**: Wired `SUPABASE_URL` and `SUPABASE_ANON_KEY` from `local.properties` into `BuildConfig`. (Status: done)
- **ORS Edge Proxy** (exists, deploy unverified): Supabase Edge Function ([supabase/functions/ors-proxy/index.ts](../supabase/functions/ors-proxy/index.ts)) to proxy OpenRouteService requests securely. Whether it is deployed is not verifiable from the repo.

### Phase 1: Ingestion Pipeline & Seed Cities (Status: exists, unverified live)
- **Python ETL Pipeline**: Implemented standalone Python pipeline ([pipeline/](../pipeline/)) with adapters for Nominatim, Overpass, OpenTripMap, Wikidata, and Wikivoyage.
- **Cross-Referencing & Enrichment**: Deduplication using Wikidata ID and geographic proximity ($\le 50\text{m}$); automated `is_hidden_gem` classification based on MediaWiki sitelink counts.
- **Test coverage**: Only `nominatim`, `clean`, `dedupe`, and `normalize` have tests. `overpass`, `opentripmap`, `wikidata`, `wikivoyage`, and `enrich` have none.
- **Automated Workflow**: Configured scheduled GitHub Actions job ([.github/workflows/ingest.yml](../.github/workflows/ingest.yml)) running weekly for seed cities (**Tokyo, JP** and **Manila, PH**). The workflow passes `SUPABASE_URL`, `SUPABASE_SERVICE_KEY`, `ORS_API_KEY`, and `OPENTRIPMAP_API_KEY`. No successful scheduled run is verifiable from the repo.

### Phase 2: Offline-First Client Persistence & Search (Status: partial)
- **Room SQLite Local Database**: `TripFitDatabase` v1. The DAOs for trips, itinerary items, places, and cities are used by `TripRepositoryImpl`. `ExpenseDao` is defined (`TripFitDatabase.java:44`) but unused; expenses persist via `PrototypeStore`.
- **Persistent App Store**: `PrototypeStore` (SharedPreferences + Gson) persisting expenses, per-stop costs, budget limits, travel modes, journal notes, companions, and votes across app restarts. (Status: done, tested)
- **Unified Repository**: `TripRepositoryImpl` coordinating Room, `PrototypeStore`, and `RemoteDataSource` with main-thread callback delivery.

### Phase 3: OpenRouteService Matrix Integration (Status: built, not wired)
- **ORS Edge Proxy Integration**: Built [OrsDataSource.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/OrsDataSource.java) and [OrsApi.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/OrsApi.java) with typed DTOs ([OrsProxyRequest](../app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/dto/OrsProxyRequest.java), [OrsMatrixResponse](../app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/dto/OrsMatrixResponse.java)) for Matrix API calls through Supabase Edge Function `ors-proxy`. Only `fetchMatrixSync` exists; there is no directions call, and there is no call site in `app/src/main`. `toOrsProfile` (`OrsDataSource.java:58-67`) maps TRANSIT and WALK to `foot-walking` via the default branch because ORS has no transit profile; this mapping is untested. Wiring is follow-up work.
- **Unit Testing**: Added [OrsDataSourceTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/data/OrsDataSourceTest.java) covering matrix response parsing.

### Phase 4: Open-Meteo Weather & Live Currency Sync (Status: weather built, not wired; currency done)
- **Open-Meteo Weather API**: Built [OpenMeteoDataSource.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/OpenMeteoDataSource.java) and [OpenMeteoApi.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/OpenMeteoApi.java) querying keyless daily weather forecasts (`weathercode`, `temperature_2m_max`, `precipitation_probability_max`). No call site in `app/src/main`; `WeatherActivity` reads a manually chosen forecast from `PrototypeStore`. Wiring is follow-up work.
- **Live Exchange Rates**: Live Frankfurter ECB rates sync in [CurrencyRepository.java](../app/src/main/java/com/itismob/s01/group01/tripfit/data/CurrencyRepository.java) initialized at startup via `startCurrencyRates` in [TripFitApp.java](../app/src/main/java/com/itismob/s01/group01/tripfit/TripFitApp.java), with consumers in `BudgetActivity` and others. (Status: done, tested)
- **Unit Testing**: Added [OpenMeteoDataSourceTest.java](../app/src/test/java/com/itismob/s01/group01/tripfit/data/OpenMeteoDataSourceTest.java).

### Phase 5: Authentication & Calendar Event Generation (Status: auth partial; .ics export done)
- **Login (no real auth)**: [LoginActivity.java](../app/src/main/java/com/itismob/s01/group01/tripfit/LoginActivity.java) has form validation, but any non-empty email and password passes, and the Google button opens a hardcoded account-chooser dialog. There is no `BuildConfig.DEBUG` bypass in `LoginActivity`; only a debug-source-set `DebugLauncherActivity` exists.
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
./gradlew testDebugUnitTest            # Run 253 unit tests (34 test classes, 0 failures, 0 skipped, measured 2026-11-28)
./gradlew lintDebug                    # Check Android lint
./gradlew assembleDebug                # Build debug APK
```

### Python Ingestion Pipeline
```bash
pip install -r pipeline/requirements.txt
python -m unittest discover -s pipeline/tests -t .    # Run 19 pipeline unit tests (measured, all pass)
python -m pipeline.main --cities "Tokyo,JP" "Manila,PH" # Ingest city data locally
```

---

## 5. Not verifiable from the repo

- Supabase migration applied to the live project, and live RLS behavior.
- `ors-proxy` Edge Function deploy and the `ORS_API_KEY` function secret.
- GitHub Action secrets (`SUPABASE_URL`, `SUPABASE_SERVICE_KEY`, `ORS_API_KEY`, `OPENTRIPMAP_API_KEY`) and a successful scheduled run.
- Live ingest output.
