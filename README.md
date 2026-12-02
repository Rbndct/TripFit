<div align="center">

# Trippings

**Smart itinerary planner for Android: route optimization, day-by-day planning, calendar sync and budget tracking in one app.**

![Platform](https://img.shields.io/badge/platform-Android-3DDC84?logo=android&logoColor=white)
![Language](https://img.shields.io/badge/language-Java%2011-ED8B00?logo=openjdk&logoColor=white)
![Min SDK](https://img.shields.io/badge/minSdk-24-blue)
![Target SDK](https://img.shields.io/badge/targetSdk-37-blue)
![Backend](https://img.shields.io/badge/backend-Supabase-3FCF8E?logo=supabase&logoColor=white)
![Status](https://img.shields.io/badge/status-UI%20prototype-orange)

ITISMOB (Mobile Development) term project · De La Salle University, College of Computer Studies

</div>

> Click any section below to expand it.

## Table of Contents

- [About the Project](#about)
- [Project Status](#status)
- [Features](#features)
- [Built With](#built-with)
- [Getting Started](#getting-started)
- [Usage](#usage)
- [Project Structure](#project-structure)
- [Data Pipeline](#data-pipeline)
- [Testing](#testing)
- [Documentation](#documentation)
- [Team](#team)

---

<a name="about"></a>
<details open>
<summary><strong>About the Project</strong></summary>

<br>

Travelers plan trips across a map app, a spreadsheet, a currency converter, blog posts and their calendar. Trippings folds those into one pipeline:

```
add stops → optimize the route → split into days → sync to calendar → track the budget
```

Existing apps solve only pieces of this: Google Trips is discontinued, TripIt only organizes bookings already made, and Wanderlog and Google My Maps list places without sequencing them or accounting for budget.

</details>

<a name="status"></a>
<details>
<summary><strong>Project Status</strong></summary>

<br>

The app is a **clickable UI prototype**. Every backlog feature has a screen and every button leads somewhere.

| Layer | State |
|---|---|
| Trips, stops, day/position, booked times, durations | **Saved** on-device in Room (SQLite) |
| Place search | Supabase REST, with a bundled offline fallback (Tokyo, Manila) |
| Expenses, budget setup, transport modes, journal, votes, calendar-sync status | **Persisted** on-device in `PrototypeStore` (SharedPreferences + Gson) |
| Prices, distances, weather, exchange rates, Discover suggestions | **Demo data** (`prototype/MockData` / `DemoCatalog`) |
| Google Sign-In | Built (Credential Manager and Supabase ID-token exchange); verified on an emulator against the live project (user row created). Needs `GOOGLE_WEB_CLIENT_ID`, otherwise the button is hidden |
| Calendar push | Google Calendar sync built (one "Trippings - <name>" calendar, `calendar.app.created` scope); unit-tested, not yet verified on a device. `.ics` export unchanged. See `docs/Plan-Backup-and-Calendar-Verification.md` |

</details>

<a name="features"></a>
<details>
<summary><strong>Features</strong></summary>

<br>

| Backlog item | Screen |
|---|---|
| Google Sign-In (verified on emulator) | Login |
| Add destination (search or map pin) | Add Destination, Map Picker |
| Route optimization | Optimize (booked stops stay locked) |
| Duration per stop, booked lock-in, smart buffer | Stop Detail |
| Day-by-day itinerary | Itinerary (day tabs) |
| Per-leg transport mode | Itinerary (transport chip on each stop) |
| Discover suggested itinerary | Discover (famous spots and hidden gems) |
| Calendar sync | Calendar Sync |
| Budget setup, running tracker, currency conversion | Budget, Budget Setup |
| Budget-aware food and activity suggestions | Suggestions |
| Weather-aware rescheduling | Itinerary (rain banner, swap to indoor stops) |
| Trip summary export | Trip Summary (real PDF and text share) |
| Group trip mode | Group Trip (invite code, votes, cost split) |
| Photo / journal log | Journal |

</details>

<a name="built-with"></a>
<details>
<summary><strong>Built With</strong></summary>

<br>

| Area | Technology |
|---|---|
| Language | Java 11 (Gradle Kotlin DSL build scripts) |
| UI | Android Views: AppCompat, Material 3, ConstraintLayout, RecyclerView (no Jetpack Compose) |
| Architecture | ViewModel + LiveData, repository pattern |
| Local storage | Room (SQLite) |
| Networking | Retrofit + OkHttp |
| Maps | osmdroid (OpenStreetMap) |
| Backend | Supabase (Postgres, REST, Edge Functions) |
| Data ingestion | Python 3.11 |
| Testing | JUnit 4, Espresso |

</details>

<a name="getting-started"></a>
<details>
<summary><strong>Getting Started</strong></summary>

<br>

### Prerequisites

- Android Studio (recent stable) with the Android SDK
- An emulator or device running Android 7.0 (API 24) or later
- JDK 17+ for Gradle

### Installation

1. Clone the repository:
   ```bash
   git clone https://github.com/Rbndct/TripFit.git
   cd TripFit
   ```
2. Create `local.properties` in the repo root. Android Studio adds `sdk.dir` for you; add the Supabase values:
   ```properties
   SUPABASE_URL=https://<your-project>.supabase.co
   SUPABASE_ANON_KEY=<anon key>
   GOOGLE_WEB_CLIENT_ID=<Google OAuth WEB client id, ending in .apps.googleusercontent.com>
   ```
   `local.properties` is git-ignored. With the Supabase values left blank, the app still runs and place search falls back to the bundled offline data. `GOOGLE_WEB_CLIENT_ID` is the **Web** OAuth client (not the Android one), the same one configured in Supabase's Google provider; with it blank the "Continue with Google" button and its "or" divider are hidden.
3. Build and install:
   ```bash
   ./gradlew installDebug
   ```
   Or open the project in Android Studio and press **Run**.

</details>

<a name="usage"></a>
<details>
<summary><strong>Usage</strong></summary>

<br>

1. **Sign in.** In debug builds either sign-in button goes straight to Home; a sample "Tokyo Trip" is created on first launch.
2. **Create a trip** with **New Trip**: pick a city, dates and home currency, then add stops yourself or let **Discover** suggest them.
3. **Build the itinerary.** Switch days with the tabs, tap a stop to edit it, and tap the transport chip to change how you get to the next stop.
4. **Use the toolbar** to optimize the route or open the budget; the overflow menu holds Suggestions, Discover, Calendar Sync, Trip Summary, Group Trip and Journal.

</details>

<a name="project-structure"></a>
<details>
<summary><strong>Project Structure</strong></summary>

<br>

```
TripFit/
├── app/                  Android app
│   └── src/
│       ├── main/         app source and resources
│       ├── debug/        debug-only screen launcher (never in release builds)
│       └── test/         JUnit unit tests
├── pipeline/             Python place-data ingestion
├── supabase/             database migrations and the ors-proxy Edge Function
├── docs/                 proposal, backlog, API plan, developer handoff
└── .github/workflows/    weekly ingestion job
```

App code lives in `app/src/main/java/com/itismob/s01/group01/tripfit/`:

| Looking for | Where |
|---|---|
| A screen | `<Name>Activity.java` in the package root, e.g. `BudgetActivity.java` |
| Shared screen base (navy toolbar, insets) | `ScreenActivity.java` |
| Screen state | `viewmodel/` |
| Lists, dialogs, custom views | `ui/` |
| Database (Room entities, DAOs) | `data/local/` |
| Supabase API calls | `data/remote/`, `data/RemoteDataSource.java` |
| Single entry point for data | `data/TripRepository.java` |
| Logic and demo data for features without a backend yet | `prototype/` |
| Layouts, strings, colors (light and dark) | `app/src/main/res/` |

</details>

<a name="data-pipeline"></a>
<details>
<summary><strong>Data Pipeline</strong></summary>

<br>

The app's place search reads from a Supabase `places` table. `pipeline/` fills that table, one city at a time:

```
geocode city → fetch places from 4 sources → normalize → merge duplicates → enrich → clean → upsert to Supabase
```

| Source | Used for |
|---|---|
| Nominatim | City center and bounding box |
| Overpass (OpenStreetMap) | Attractions, restaurants and shops inside the city |
| OpenTripMap | Rated attractions (optional; skipped if no key) |
| Wikidata | Places plus the popularity signal behind "hidden gem" |
| Wikivoyage | Travel-guide listings for the city |

### Running it

It runs automatically every **Monday at 03:00 UTC** through `.github/workflows/ingest.yml`, and on demand from the repo's **Actions** tab. To run it locally:

```bash
pip install -r pipeline/requirements.txt
export SUPABASE_URL=https://<your-project>.supabase.co
export SUPABASE_SERVICE_KEY=<service role key>
export OPENTRIPMAP_API_KEY=<key>        # optional
python -m pipeline.main --cities "Tokyo,JP" "Manila,PH"
```

### Keys

| Key | Where it lives | Never in |
|---|---|---|
| `SUPABASE_SERVICE_KEY` | Pipeline only (GitHub secret) | The app |
| `OPENTRIPMAP_API_KEY` | Pipeline only (GitHub secret) | The app |
| OpenRouteService key | `ors-proxy` Edge Function | The app |
| `SUPABASE_ANON_KEY` | The app (`local.properties`), read-only access | — |
| `GOOGLE_WEB_CLIENT_ID` | The app (`local.properties`); a public identifier, not a secret | — |
| Google OAuth client secret (`client_secret_*.json`) | Supabase dashboard only | The repo and the app |

</details>

<a name="testing"></a>
<details>
<summary><strong>Testing</strong></summary>

<br>

```bash
./gradlew testDebugUnitTest          # unit tests (budget math, route ordering, scheduling, currency, input parsing)
./gradlew lintDebug                  # Android lint
./gradlew connectedAndroidTest       # instrumented tests (needs an emulator or device)
```

Pipeline tests:

```bash
python -m unittest discover -s pipeline/tests -t .
```

</details>

<a name="documentation"></a>
<details>
<summary><strong>Documentation</strong></summary>

<br>

| Document | Contents |
|---|---|
| [`docs/TripFit-Proposal-and-Backlog.md`](docs/TripFit-Proposal-and-Backlog.md) | Proposal, scope, 19-item backlog, sprint plan |
| [`docs/API-Integration-Plan.md`](docs/API-Integration-Plan.md) | Backend architecture and phases |
| [`docs/api-terms.md`](docs/api-terms.md) | Usage terms of the free APIs |
| [`PRODUCT.md`](PRODUCT.md) | Product brief |

</details>

<a name="team"></a>
<details>
<summary><strong>Team</strong></summary>

<br>

| Name |
|---|
| Cris Jemuel T. Dela Cruz |
| Raphael Benedict C. Maagma |
| Kevin Mathew V. Mariposa |
| Julia Kirsten G. Palomo |

Built for ITISMOB: Mobile Development, Department of Information Technology, College of Computer Studies, De La Salle University.

</details>
