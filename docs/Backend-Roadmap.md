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

### ✅ Phase 0: Foundations & Core Schema (COMPLETED)
- **Supabase Postgres Database Schema**: Created canonical tables (`cities`, `places`, `trips`, `itinerary_items`, `expenses`) with foreign keys, indexes, and Row-Level Security (RLS) policies ([supabase/migrations/20261102000001_initial_schema.sql](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/supabase/migrations/20261102000001_initial_schema.sql)).
- **Android Network Plumbing**: Built [RemoteDataSource.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/data/RemoteDataSource.java) and [SupabaseApi.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/SupabaseApi.java) via Retrofit + Gson, with graceful offline fallbacks.
- **Secrets Plumbing**: Wired `SUPABASE_URL` and `SUPABASE_ANON_KEY` from `local.properties` into `BuildConfig`.
- **ORS Edge Proxy**: Deployed Supabase Edge Function ([supabase/functions/ors-proxy/index.ts](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/supabase/functions/ors-proxy/index.ts)) to proxy OpenRouteService Matrix and Directions requests securely.

### ✅ Phase 1: Ingestion Pipeline & Seed Cities (COMPLETED)
- **Python ETL Pipeline**: Implemented standalone Python pipeline ([pipeline/](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/pipeline/)) with adapters for Nominatim, Overpass, OpenTripMap, Wikidata, and Wikivoyage.
- **Cross-Referencing & Enrichment**: Deduplication using Wikidata ID and geographic proximity ($\le 50\text{m}$); automated `is_hidden_gem` classification based on MediaWiki sitelink counts.
- **Automated Workflow**: Configured scheduled GitHub Actions job ([.github/workflows/ingest.yml](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/.github/workflows/ingest.yml)) running weekly for seed cities (**Tokyo, JP** and **Manila, PH**).

### ✅ Phase 2: Offline-First Client Persistence & Search (COMPLETED)
- **Room SQLite Local Database**: `TripFitDatabase` v1 with `TripDao`, `PlaceDao`, `CityDao`, `ItineraryItemDao`, and `ExpenseDao`.
- **Persistent App Store**: `PrototypeStore` (SharedPreferences + Gson) persisting expenses, per-stop costs, budget limits, travel modes, journal notes, companions, and votes across app restarts.
- **Unified Repository**: `TripRepositoryImpl` coordinating Room, `PrototypeStore`, and `RemoteDataSource` with main-thread callback delivery.

### ✅ Phase 3: OpenRouteService Matrix & Directions Integration (COMPLETED)
- **ORS Edge Proxy Integration**: Built [OrsDataSource.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/data/OrsDataSource.java) and [OrsApi.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/OrsApi.java) with typed DTOs ([OrsProxyRequest](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/dto/OrsProxyRequest.java), [OrsMatrixResponse](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/dto/OrsMatrixResponse.java)) executing Matrix API calls through Supabase Edge Function `ors-proxy`.
- **Unit Testing**: Added [OrsDataSourceTest.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/test/java/com/itismob/s01/group01/tripfit/data/OrsDataSourceTest.java) covering matrix response parsing.

### ✅ Phase 4: Open-Meteo Weather & Live Currency Sync (COMPLETED)
- **Open-Meteo Weather API**: Built [OpenMeteoDataSource.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/data/OpenMeteoDataSource.java) and [OpenMeteoApi.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/data/remote/OpenMeteoApi.java) querying keyless daily weather forecasts (`weathercode`, `temperature_2m_max`, `precipitation_probability_max`).
- **Live Exchange Rates**: Live Frankfurter ECB rates sync in [CurrencyRepository.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/data/CurrencyRepository.java) initialized at startup in [TripFitApp.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/TripFitApp.java).
- **Unit Testing**: Added [OpenMeteoDataSourceTest.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/test/java/com/itismob/s01/group01/tripfit/data/OpenMeteoDataSourceTest.java).

### ✅ Phase 5: Authentication & Calendar Event Generation (COMPLETED)
- **Login Session & Bypass**: Configured [LoginActivity.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/LoginActivity.java) with `BuildConfig.DEBUG` login bypass and form validation.
- **Calendar iCalendar (.ics) Export**: Exporting standard `.ics` files with UTC event times, locations, and folded text in [CalendarSyncActivity.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/CalendarSyncActivity.java).

### ✅ Phase 6: Secondary City Ingestion & Group/Journal Support (COMPLETED)
- **Secondary Target Cities**: Configured `pipeline/config.py` and `OfflineData.java` for secondary SEA cities (Osaka, Kyoto, Cebu City, Bangkok, Singapore, Hanoi, Kuala Lumpur).
- **Local Group & Journal Persistence**: [GroupActivity.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/GroupActivity.java) (companions, votes, cost splitting) & [JournalActivity.java](file:///C:/Users/Lenovo/AndroidStudioProjects/TripFit/app/src/main/java/com/itismob/s01/group01/tripfit/JournalActivity.java) (persistable photo URIs and memory notes).

---

## 3. Environment Variables & Secrets Reference

| Variable | Scope | Purpose | Where Stored |
| --- | --- | --- | --- |
| `SUPABASE_URL` | Android App & Pipeline | Supabase PostgREST base endpoint | `local.properties` / GitHub Secrets |
| `SUPABASE_ANON_KEY` | Android App & ORS Proxy | Public publishable key (RLS-gated) | `local.properties` / GitHub Secrets |
| `SUPABASE_SERVICE_KEY` | Pipeline Only | Admin key to write `cities` & `places` (bypasses RLS) | GitHub Secrets (Never in APK) |
| `ORS_API_KEY` | Edge Proxy Only | OpenRouteService Matrix & Directions API key | Supabase Function Secret (Never in APK) |
| `OPENTRIPMAP_API_KEY` | Pipeline Only (Optional) | OpenTripMap attraction ratings key | GitHub Secrets (Optional) |

---

## 4. Verification & Testing Commands

### Android Application
```bash
./gradlew compileDebugJavaWithJavac   # Check Java compilation
./gradlew testDebugUnitTest            # Run 251 unit tests
./gradlew lintDebug                    # Check Android lint
./gradlew assembleDebug                # Build debug APK
```

### Python Ingestion Pipeline
```bash
pip install -r pipeline/requirements.txt
python -m unittest discover -s pipeline/tests -t .    # Run 19 pipeline unit tests
python -m pipeline.main --cities "Tokyo,JP" "Manila,PH" # Ingest city data locally
```
