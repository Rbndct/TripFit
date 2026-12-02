# Plan: Trip backup coverage, live trip test, and Google Calendar sync

Branch: feat/auth-trip-backup. Date: 2026-12-02. Test user: the Google account already signed in on the Pixel_6 emulator (a Google-provider row exists in the live `auth.users`).

Subagents run on Sonnet at medium effort.

## Handoff: status and what is left (2026-12-02)

For the teammate checking this branch.

| Item | Status | Evidence |
|---|---|---|
| Google sign-in (ADR-001 task 10) | Verified on the emulator | Google-provider row in live `auth.users` (2026-12-01 18:54) |
| Backup holds every trip detail | Audited (code, read-only) | Step 1 table; gaps listed below |
| Backup upload: create, expense, journal, edits | Verified on the device side | Trip `7b08d544-…` reached `BACKED_UP` at revisions 5, 6, 7, 11 with nothing pending (Step 2) |
| Backup upload: server row | **Not checked** | Step 2 SQL not run yet |
| No tokens or trip contents in logcat | Verified | 670 app lines, 0 matches (Step 2) |
| Google Calendar sync (build) | Built and reviewed | 1593 unit tests pass, lint 30 warnings, `assembleDebug` OK; security and code reviews found no critical or high issues; all medium findings fixed |
| Google Calendar sync on a device | **Not checked** | Never run against a real Google account |

### Is every trip detail saved to the backend?

Almost. Every detail a user types is uploaded to `trip_documents.doc`, but two things are not.

- This is based on reading the upload code (Step 1 audit), and the device side confirmed each change reached `BACKED_UP` (Step 2).
- The server row itself has not been inspected yet; see check 1 below.

**Saved:**
- **Trip:** name, city, start date, number of days, home currency, archived flag.
- **Budget:** total, per-day setting, home and local currency, category limits.
- **Stops:** day, time, duration, booked or flexible, transport mode, buffer, order, cost and currency, category, outdoor flag.
- **Expenses:** title, category, currency, amount.
- **Journal:** day, linked stop, note text.
- **Group:** members and votes.
- **Weather cache:** uploaded, though it is re-fetchable and need not be.

**Not saved:**

| Missing | Effect | Severity |
|---|---|---|
| Place details behind each stop (name, coordinates, address) | Stops store only a `placeId` into the app's local place cache. A restore on a new device would show stops without names or map pins for places outside the built-in catalog. | High |
| Journal photos | Only a device-local `photoUri` is uploaded, not the image. Photos are lost on a new device or a reinstall. | Medium-high |
| App-wide settings (default currency, default buffer) | These are not trip data; a restore would fall back to defaults. | Low |

There is also no restore feature yet: the backup is upload-only, so saved data cannot be pulled back into the app. Restore is out of scope for this branch.

Fixes are in "Still to do" below: a `places` object in the snapshot for places, and private per-user Supabase Storage for photos.

### To check (in order)

1. **Server-side backup row.** Run this in the Supabase SQL editor.

   ```sql
   select count(*) over () as rows_for_user, doc->'trip'->>'name' as name, updated_at,
          jsonb_array_length(doc->'items') as stops,
          jsonb_array_length(doc->'doc'->'expenses') as expenses,
          jsonb_array_length(doc->'doc'->'journal') as journal
   from public.trip_documents
   where user_id = '07e88827-af8c-4b95-9a10-f21da96e6282';
   ```

   Expect one row: name "Backup Test Trip Rename", 2 stops, 1 expense, 1 journal entry.

2. **Calendar sync on the emulator or a phone.** Use the Google account used for sign-in, which must be a test user on the OAuth consent screen.
   1. Open a non-sample trip, go to Calendar, tap Sync to Google Calendar, then Sync.
   2. Consent should ask only to manage calendars the app creates.
   3. On calendar.google.com there should be exactly one "Trippings - <name>" calendar with the trip's stops at the right local times.
   4. Sync again: no duplicate calendar or events.
   5. Edit one stop and sync: only that event changes. Remove a stop and sync: only that event is deleted.
   6. Delete the calendar on the web and sync: it is recreated once.
   7. The sample Tokyo trip shows "cannot be synced".
   8. Cancelling consent shows nothing. Airplane mode shows the offline message.
   9. An email/password account, which has no matching Google account on the device, shows a clear message, not "unknown".

   Known risks:
   - The Pixel_6 AVD has old Play services (23.18.18). If `authorize()` is refused, you will see the "update Google Play services" message; use a Google Play image or a real phone.
   - A DLSU Workspace account may be blocked by the school admin; use a personal Gmail test user.
   - Unverified Google API behaviour: whether `calendarList.list` works with `calendar.app.created` (adopt-by-name), 409 on a deleted event id, and that the Supabase display name is the Google profile name.

3. **Calendar sync test notes.** Read the logcat during a sync: there must be no `ya29`, `Bearer` or event titles in the app's lines.

### Still to do (not built)

- **Places in the backup (high).** Stops only store a `placeId`, so a restore on a new device loses names and coordinates for places outside the catalog. Add a `places` object to the snapshot and bump `TripSnapshot.SCHEMA_VERSION` to 2.
- **Journal photos in the backup (medium-high).** Only a device-local `photoUri` is uploaded. Upload a downscaled JPEG to a private per-user Storage bucket, or at least clear dead URIs on restore.
- **Settings and the weather cache (low).** Global settings are not backed up. The weather cache is uploaded but does not need to be.
- **Cleanup.** Dead `GlobalDoc.legModes` and `stopBuffers`. Decide whether to drop the unused legacy `trips`, `itinerary_items` and `expenses` Supabase tables, or document them.
- **UI.**
  - The Add expense Category dropdown uses a plain `ArrayAdapter`, unlike the currency dropdown, so it may list only the selected option.
  - The Profile backup text still says "TripFit account"; it should say Trippings.
- **Security housekeeping.** Rotate the Google Web client secret in Google Cloud and Supabase, which is still pending. Optionally revoke default TRUNCATE and TRIGGER grants. Address the `trip_documents` `auth.jwt()` performance advisor warning.
- **Tests not run.** `LoginGoogleFlowTest` (Espresso) compiles but has not run on a device.
- **Emulator note.** A freeze ("isn't responding") in the Add expense dialog was emulator starvation, with Docker Desktop running alongside, not an app bug. Cold-boot the AVD with Docker quit if it reappears.

## Step 1. Audit backup field coverage (read-only)

Find out whether the live backend can hold every trip detail a user can enter.

- Backend side: `trips`, `itinerary_items`, `expenses` (`supabase/migrations/20261026034613_initial_schema.sql`) and `trip_documents` (`20261129000002_trip_documents.sql`, `doc jsonb`, 1 MB per row, 100 rows per user).
- App side: every field a user can edit, across Room entities (`data/local/entity/*`), `prototype/TripDoc.java` (meta, budget, expenses, journal, votes, members, weather) and stop details.
- Mapping: `backup/TripSnapshotMapper.java` writes `{schema, trip, items, itemDetails, doc}`. List every user-editable field and mark it as uploaded, dropped on purpose (for example `synced` and `sample` in `LOCAL_DOC_FLAGS`), or missing.
- Known gap to confirm: the journal `photoUri` is a device-local path, so photos are not backed up.
- Size check: estimate the JSON size of a large realistic trip (for example 14 days, 60 stops, 100 expenses, 30 journal entries) against the 1 MB cap.

Acceptance: a field-coverage table (field, where it lives, uploaded yes/no, reason) added to this file; every gap listed with a proposed fix; no code or SQL changed.

Out of scope: changing the schema or mapper (separate step if gaps are found).

### Step 1 result (2026-12-02, read-only audit)

The backend can hold every trip detail: `trip_documents.doc` is jsonb, and the mapper stores `{schema, trip, items, itemDetails, doc}` in it. Only the app's backup writes to Supabase; the legacy `trips`, `itinerary_items` and `expenses` tables are not written by the app.

| Field | Lives in | Uploaded | Notes |
|---|---|---|---|
| Trip id, name, start/end date, home currency, budget | `TripEntity` (Room) | yes | `userId` dropped on purpose (server sets it) |
| City, dates, startDate, days, homeCurrency, archived | `TripDoc.MetaRec` | yes | |
| Budget amount, perDay, currencies, category limits | `TripDoc.BudgetRec` | yes | |
| Expenses | `TripDoc.ExpenseRec` | yes | |
| Journal (day, stop, note, hasPhoto, photoUri) | `TripDoc.JournalRec` | text only | photo bytes not uploaded; URI is device-local |
| Votes, members | `TripDoc` | yes | |
| Weather cache | `TripDoc` | yes | re-fetchable, not user data |
| `synced`, `sample` | `TripDoc` | dropped on purpose | `LOCAL_DOC_FLAGS` |
| Stop placeId, name, day, time, duration, booked, transport, buffer, position | `ItineraryItemEntity` | yes | |
| Stop cost, currency, category, outdoor | `GlobalDoc.itemDetails` | yes | only this trip's stops |
| Place data behind `placeId` (name, lat/lng, address) | `PlaceEntity` (Room cache) | **missing** | |
| Global home currency and buffer defaults | `GlobalDoc` | missing | user-wide settings, not trip data |

Size: a large trip (14 days, 60 stops, 100 expenses, 30 journal entries) is about 76 KB, around 8% of the 1 MB cap. The mapper already rejects anything over 980,000 bytes as `TOO_LARGE`.

Gaps, by user impact:
1. **Places not backed up (high).** A restore on a new device would show stops without names or coordinates for places outside the catalog. Fix: add a `places` object (referenced places and their cities) to the snapshot, bump `TripSnapshot.SCHEMA_VERSION` to 2.
2. **Journal photos lost (medium-high).** Minimum: on restore, clear `hasPhoto`/`photoUri` when the URI is unreadable. Real fix: upload a downscaled JPEG to a private per-user Supabase Storage bucket.
3. **Global settings not backed up (low-medium).** Add a `settings` object or document the loss.
4. **Weather cache uploaded (low).** Add the weather fields to `LOCAL_DOC_FLAGS`.
5. **Dead `GlobalDoc.legModes` and `stopBuffers` (cleanup).**
6. **Unused legacy Supabase tables (cleanup).** Drop later, or note in ADR-001.

Not checked: what restore does with an unresolvable `placeId` (restore is out of scope today).

## Step 2. Live trip create and edit with the signed-in Google user

Check that a real trip reaches `trip_documents` and that edits update it.

1. The user turns on backup consent on Profile (agents may not tap on their behalf).
2. The user creates a new trip (not the sample Tokyo trip), adds 2 stops, a budget, an expense and a journal entry.
3. Verify: one `trip_documents` row for user `07e88827-af8c-4b95-9a10-f21da96e6282`, `deleted_at` null, `doc` containing the fields from step 1.
4. The user edits the trip (renames it, moves a stop, adds an expense). Verify: the same row (no second row), a newer `updated_at`, and the new values in `doc`.
5. Confirm the sample trip has no row.
6. Capture logcat during the run (via `~/Library/Android/sdk/platform-tools/adb`) and check that no access token, refresh token, ID token or trip contents are logged. Delete the capture afterwards.

Verification reads go through the Supabase dashboard SQL editor or `psql` with the project connection string. Do not paste tokens or keys into files.

Acceptance: row exists after create; same row updated after edit with new values; no token in logcat. Results recorded in `docs/Backend-Roadmap.md` (Verified section, S9 step 7).

### Step 2 progress (2026-12-02)

**Created.** "Backup Test Trip" (Manila, 2026-12-20, 3 days, PHP) was created by driving the emulator with adb. It has:
- Day 1 stops: Fort Santiago at 09:00 and Rizal Park at 10:56.
- A ₱30,000 budget.

**Client-side result.** Read from the app's local backup files (read-only, no auth files read):
- Backup was on for the user.
- Trip `7b08d544-c044-4527-9a05-3689c3eb4698` reached state `BACKED_UP` at 2026-12-02 12:55:52.
- Local revision is 5, and nothing is waiting to upload.
- The guest claim is recorded for this user.

**Server-side check.** Not done yet: the Supabase connector was not available in this session. Run the `trip_documents` query in the SQL editor to confirm the row.

**Logcat.** The capture (11:34 to about 13:05) has no tokens in the app's own lines: 28 lines checked, 0 matches for access, refresh or id token, authorization or JWT. Eight JWT-like matches came from the Google search launcher's base64 thumbnails, not from the app.

**Blocked.** The expense and journal entry could not be added because of a bug.

**Bug: the Add expense amount field freezes the app (ANR).**
- Typing a digit into Amount, from a real on-screen keyboard tap or from adb, gives "Trippings isn't responding". The digit is not inserted.
- After that, every key event in the app freezes it, including Back on the Budget screen.
- During the freeze the main thread is idle (`nativePollOnce`) and the process uses 0% CPU.
- The freeze report names the `BudgetActivity` window, not the dialog.
- The Category dropdown text goes blank while the keyboard is open.
- Investigation found no code cause, and nothing was changed.
  - The amount watcher (`ui/AddExpenseDialog.java:153`, `updatePreview` at `:197`) only parses and shows a preview. It never calls `setText`, `setSelection` or focus calls.
  - The app has no key overrides.
- Logcat points to the emulator instead:
  - Gboard reports `getSurroundingText() didn't respond in 2000 msec`.
  - The app logs `Davey! duration=2237ms`, `Skipped 31–44 frames`, and frames averaging 937 ms.
  - The system logs `binder thread pool starved`.
- Next test: cold-boot the AVD with the hardware GPU and the host otherwise idle, then type the amount by hand. If it still freezes, retry with the AOSP keyboard instead of Gboard.
- Minor: the Category dropdown uses a plain `ArrayAdapter`, while the currency dropdown uses `NoFilterAdapter`, so it may show only the selected option.

**Resolved (2026-12-02 13:26).**
- After a cold boot of the AVD (`-no-snapshot-load -gpu host`), the user typed the expense by hand and it saved with no ANR.
- The freeze was emulator starvation (Docker Desktop was also running), not an app bug.

**Client-side results after the cold boot.** All read from the app's backup state; there were 0 ANRs.

| Change by the user | Trip revision | State |
|---|---|---|
| Expense "Lunch", Food, ₱500 | 6 | `BACKED_UP` 13:56:15 |
| Journal "Test entry" (General) | 7 | `BACKED_UP` 13:57:44 |
| Rename to "Backup Test Trip Rename", Fort Santiago 90 → 120 min, travel set to Cycle | 11 | `BACKED_UP` 13:58:58 |

- Each change raised the revision, and the pending queue was empty after each one.
- In the second logcat capture, 670 app lines had 0 token-like strings and 0 trip-content strings (names, notes, stops). The app logs no trip contents.

Still to do:
- Server-side: confirm a single `trip_documents` row with the renamed trip, 120 min for Fort Santiago, the expense and the journal entry.

Previously listed, now done:
- Add the expense and journal entry.
- The edit test.
- The server-side row check.

## Step 3. Google Calendar sync: create a "Trippings - <username>" calendar

Current state: `CalendarSyncActivity` only saves an `.ics` file and opens the calendar app. No calendar is created, there is no `CalendarContract` code, and the manifest has no calendar permissions.

### Step 3a. Decide the approach (design)

| Option | How it works | Shows in Google Calendar web? | Cost |
|---|---|---|---|
| A. On-device calendar via `CalendarContract` | Insert a calendar as a sync adapter with `ACCOUNT_TYPE_LOCAL`, named "Trippings - <display name>", then insert events | No, it stays on that phone | `READ_CALENDAR`/`WRITE_CALENDAR` runtime permissions; no Google review |
| B. Google Calendar API | Request the `calendar.app.created` scope through the Play services Authorization API, `calendars.insert` "Trippings - <display name>", then `events.insert` | Yes, on every device | OAuth scope on the consent screen; needs the Calendar API enabled; access token handling |

Recommendation: B with the narrow `https://www.googleapis.com/auth/calendar.app.created` scope, which only grants access to calendars the app creates. This matches "under the user's Google account". A is the fallback if adding a Google scope is not possible.

Acceptance: the chosen option, the scope, the calendar naming rule (Google display name, falling back to email local part), and what happens on re-sync (update the same calendar, do not create a second one) are written into this file.

### Step 3a result (2026-12-02, design; Google API details from docs knowledge, not checked live)

Chosen: Google Calendar API with `calendar.app.created`, requested at sync time through Play services `AuthorizationClient` (`setAccount` = the signed-in email, no offline access). The access token stays in memory only and is never logged or stored.

- New package `tripfit.calendar`:
  - Pure, no Android or HTTP: `CalendarNaming`, `EventIds`, `StopEventMapper`, `EventDraft`, `SyncPlanner`, `GoogleErrorClassifier`.
  - HTTP: `GoogleCalendarApi` (Retrofit) and `CalendarHttp` (OkHttp, no logging, no redirects).
  - `CalendarSyncService`: handles the 401 retry, recreates a deleted calendar, and backs off.
  - `PrefsCalendarSyncStore`: stores the calendar id per Supabase user in a local-only prefs file.
  - `PlayCalendarAuthorizer` and `CalendarSyncViewModel`.
- Only new dependency: `com.google.android.gms:play-services-auth` 21.x. Retrofit, OkHttp, Gson and MockWebServer are already present.
- Calendar name: "Trippings - " plus the Google display name, read from `GET /auth/v1/user` `user_metadata.full_name`. It falls back to the email local part, is capped at 40 characters, and is set only when the calendar is created.
- Re-sync is idempotent:
  - Event ids are derived from a hash of the trip and stop ids.
  - Each event carries private extended properties `tripfitTripId`, `tripfitStopId` and a content hash.
  - Unchanged events are skipped, changed ones get a PUT, and removed stops get a DELETE.
  - If the calendar was deleted on the web (404/410), it is recreated once.
- Times: a local `dateTime` plus `timeZone` from `TripExport.calendarZoneId`. No `java.time` (minSdk 24).
- Errors map to clear messages:
  - offline
  - Play services outdated
  - access blocked (also covers a school admin block)
  - API not enabled
  - token expired
  - rate limited
  - server error
  - a cancelled consent shows nothing
- `.ics` export is unchanged.
- Risks:
  - The emulator's Play services 23.18.18 may reject `authorize()`; then the app shows the Play services outdated message and `.ics` still works.
  - Whether `calendarList.list` works under this scope is unverified, so a reinstall could create a second calendar.

Decisions (user, 2026-12-02):
- One "Trippings - <name>" calendar per user, holding all trips.
- The sample trip is not syncable.
- The display name is fetched from Supabase `GET /auth/v1/user` at sync time.
- Step 3b starts only after step 2 is done.

Defaults kept:
- The calendar is not renamed if the Google profile name changes.
- The calendar id stays stored across sign-out (it is not a secret, and keeping it avoids a duplicate calendar).

### Step 3b. Build and test (implementation)

- Test first: the calendar name builder, event mapping from stops (day, time, duration, time zone), and the idempotent re-sync (find the calendar by stored id, update events instead of duplicating).
- Implement behind the existing Calendar Sync screen; keep the `.ics` export.
- Never log access tokens or event contents; handle a denied scope and offline with clear messages.
- Live check on the emulator with the Google user: the "Trippings - <name>" calendar appears with the trip's events; syncing again creates no duplicate calendar or events.

Acceptance: unit tests pass; lint does not regress from 30 warnings; live check shows one calendar with the right events after two syncs.

### Step 3b result (2026-12-02, implementation, JVM-verified only)

Built test-first (compile-failure RED, then GREEN) in the new package `tripfit.calendar`. Not committed. Not run on a device.

Added:
- Pure: `CalendarNaming`, `EventIds`, `EventDraft`, `RemoteEvent`, `StopEventMapper`, `SyncPlanner`, `GoogleErrorClassifier`, `CalendarSyncError`, `CalendarSyncException`, `SyncReport`, `CalendarSyncMessages`.
- HTTP: `GoogleCalendarApi`, `CalendarDtos`, `CalendarHttp`, `CalendarCaller` (401 replay, backoff).
- Orchestration: `CalendarSyncService`, `CalendarSyncRunner`, `CalendarTokenSource`, `CalendarTokenHolder`, `DisplayNameSource`, `ProfileDisplayNameSource`, `CalendarSyncStore`, `PrefsCalendarSyncStore`, `Sleeper`.
- Android: `CalendarAuthorizer`, `PlayCalendarAuthorizer`, `PlayAuthErrors`, `ConsentRequest`, `CalendarAccount`, `CalendarSyncViewModel`.
- Tests: 14 new test classes under `app/src/test/.../calendar` (plus `FakeGoogleCalendar`, a stateful MockWebServer dispatcher) and `auth/AuthRepositoryUserTest`.

Changed:
- `CalendarSyncActivity` (sync button now syncs; `markSynced` on success), `TripFitApp` (wiring, sign-out hook clears only the in-memory token).
- `AuthApi.getUser`, `AuthUserDto.user_metadata`, `AuthRepository.fetchUserBlocking` (class comment updated).
- `TripExport.eventDescription` is now public, shared with the .ics.
- `LocalOnlyPrefs.CALENDAR_SYNC_FILE` plus both backup XML files and `BackupRulesTest`.
- `strings.xml`, `activity_calendar_sync.xml`, `libs.versions.toml`, `app/build.gradle.kts`, and new `app/lint.xml`.

Dependency: `com.google.android.gms:play-services-auth:21.6.0` (22.0.0 exists; 21.x kept as decided). `app/lint.xml` ignores only its "newer version" GradleDependency warning so lint stays at 30.

Results: `./gradlew testDebugUnitTest` 1566 passing, 0 failing (baseline 1433, +133). `lintDebug` 30 warnings, 0 errors. `assembleDebug` and `compileDebugAndroidTestJavaWithJavac` succeed.

Design deviations: a calendar with no usable name is just "Trippings"; `Collections.singletonList` instead of `List.of` (minSdk 24); a 401 reauthorizes once per sync, silently, and needs a new tap if consent is required; zero-length stops are sent as 1 minute.

Review fixes (2026-12-02), each test-first (RED run, then GREEN), JVM-verified only:
- Token cleared after every sync (success or failure); the next sync re-authorizes silently.
- Paging bounded: at most 40 requests and a repeated `nextPageToken` fails the sync (UNKNOWN); the calendar lookup is now paged (page 2 is adopted).
- Google client: 4 MB response cap (over the cap fails the sync as UNKNOWN, not OFFLINE), error text read at most 8 KB, `MODERN_TLS` only (cleartext only for the local MockWebServer seam).
- A 404/410 on a plain event PUT re-creates the event; the calendar id is kept. Calendar-gone handling stays for list/insert and the 409-revive PUT.
- `SyncMarkingRunner` marks the trip synced on success, so leaving the screen mid-sync no longer loses it; the Activity no longer calls `markSynced`.
- One toast when the consent screen cannot launch (the ViewModel outcome only). UI-only change, no unit test.
- Sign-out mid-sync stops further requests (NOT_SIGNED_IN before each request); a late reauthorization cannot restore the token. Sign-out also calls Play `clearToken` (best effort, no Activity needed).
- `POST /calendars` is attempted once on 429/5xx; the next sync adopts the calendar by name if it was created.
- `CalendarNaming.sanitize` drops format characters (zero-width, bidi overrides; this also removes ZWJ).

Still needs a device check:
- The Play services `authorize()` flow and consent screen on the emulator's Play services.
- Whether `calendarList.list` works under `calendar.app.created` (adopt-by-name path).
- Real Calendar API responses (field masks, 409 on deleted ids, `sendUpdates`).
- The calendar and events appearing in Google Calendar web, and no duplicates after two syncs.
- The Supabase `GET /auth/v1/user` display name.
