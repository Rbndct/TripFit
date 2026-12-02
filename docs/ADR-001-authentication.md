# ADR-001: Real authentication with Supabase Auth, and optional trip backup

Status: Accepted. Implemented on branch feat/auth-trip-backup (tasks 2-7, 9 (migrations applied live on 2026-12-01 and checked, see Backend-Roadmap), 11). Task 1 (Supabase dashboard settings) and live verification pending. Task 8 (ors-proxy per-user auth) is out of scope and not done. Task 10 (Google sign-in) is built on this branch and a real sign-in on the emulator created a Google-provider user in the live `auth.users` (2026-12-01 18:54, seen in the Supabase dashboard). Backup upload, sign-out and the Espresso tests are still unverified. Date: 2026-11-29.

## Context
- `LoginActivity` accepts any non-empty email and password, and the Google button opens a hardcoded chooser. Both go straight to `HomeActivity`.
- `ProfileActivity` has a Sign out action that only returns to Login. There is no session.
- The proposal's backlog lists **Google Sign-In** as a High item ("reuses the Calendar connection, no separate account"). It does not list cross-device trip sync, and it says no heavy backend is built in-house. "Calendar sync" means pushing events to Google Calendar.
- The Supabase schema already assumes real users: `trips.user_id` references `auth.users`, and RLS policies on `trips`, `itinerary_items` and `expenses` check `auth.uid()`. `cities` and `places` are public-read. The server `trips` table has no `updated_at`, no delete marker, and `user_id` is nullable.
- The app is offline-first. Each trip is one JSON document (`TripDoc`) in `PrototypeStore`, richer than the server tables (group, journal, weather and more). Room holds the catalog cache only.
- Edge function `ors-proxy` runs with `verify_jwt = true`, so today the app can only call it with the anon key.
- Retrofit and OkHttp are already dependencies. Java 11, minSdk 24, no Compose. The app supports only Tokyo and Manila.

## Options
1. **Supabase Auth, email and password, called over REST (GoTrue) with the existing Retrofit/OkHttp.** No new SDK. Small surface. We own token storage and refresh.
2. **supabase-kt / supabase-java SDK.** Handles refresh and sessions. The official SDK is Kotlin-first and adds a large dependency to a Java-only app.
3. **Firebase Auth.** Easy Google sign-in, but a second backend that RLS cannot read, so every policy would need a custom JWT bridge.
4. **Keep it fake (status quo).** Fine for a demo, but any backup would write rows no user owns.

## Decision
Option 1. Email and password first, because it needs no OAuth setup and unblocks everything else. **Google sign-in stays in scope** (it is a High backlog item) and is the last auth task, through Supabase's Google provider. The hardcoded chooser goes away now.

- **Endpoints:** `POST /auth/v1/signup`, `/auth/v1/token?grant_type=password`, `/auth/v1/token?grant_type=refresh_token`, `/auth/v1/logout`.
- **Client key:** only the publishable key (`sb_publishable_...`) ships in the app. Supabase documents it as safe to expose when RLS is on, and says the legacy `anon` and `service_role` keys stop working at the end of 2026, so use the publishable key from the start. The secret and `service_role` keys never ship.
- **Session storage:** access token, refresh token and expiry in encrypted app-private storage behind a small `SessionStore` interface, so unit tests use an in-memory fake. The tokens never go in logs or `PrototypeStore` documents. **Today the manifest sets `allowBackup="true"` and both `backup_rules.xml` and `data_extraction_rules.xml` are unedited templates**, so app-private storage is auto-backed-up. Task 2 must exclude the token file in both rule files (or set `allowBackup=false`). Keystore keys are not restored on a new device, so the app must treat unreadable restored ciphertext as "signed out". The encryption primitive is an open item: `EncryptedSharedPreferences` (androidx.security-crypto) may be deprecated, so task 2 starts with a check, and the fallback is an Android Keystore AES key wrapping the tokens directly.
- **Refresh:** an OkHttp `Authenticator` refreshes once on 401 or when the token is within 60 s of expiry, then retries. Refresh runs single-flight (one lock), and the new refresh token is persisted before the retry, because Supabase may rotate it and concurrent refreshes would trip reuse detection. Only an invalid-grant response (400 or 401 from the refresh call) clears the session and returns to Login. A network error never signs the user out.
- **Sign out:** call `/logout` best-effort, always clear local tokens, return to Login with a cleared back stack.
- **RLS mapping:** requests carry `Authorization: Bearer <access token>`, so `auth.uid()` is the signed-in user and the existing policies apply unchanged.
- **Offline-first:** local data stays usable with no network. Launch reads the stored session and goes straight to Home, and an expired access token does not block the app. Only backup and the ORS proxy need a valid token. Signing in the first time needs a connection. Guest or sample trips stay local and are claimed (assigned to the user) after the first sign-in.
- **Account scoping:** local trips in Room carry an owner column, and the trip lists, counts and trip screens are filtered by the signed-in user, so a second account on one device does not see the first one's trips. The `PrototypeStore` documents (stops detail, expenses, journal and so on) are keyed by trip id only, not by user, and are global to the device. They are reached only through an owned trip, and trip ids are random UUIDs that are never shown. See Implementation notes.
- **Email confirmation:** keep it on. The app shows "check your email" after sign-up. Turning it off would let anyone register an address they do not own. Supabase's built-in mailer is rate-limited and meant for trials, so the demo needs a custom SMTP sender or a pre-confirmed demo account.

## Sync decision
Cross-device sync is **not** a proposal requirement, so it is optional and built last. If built, it is **upload-only trip backup**, not two-way sync.

- **Source of truth:** the device. The server copy is a backup and a read-only mirror for a future restore.
- **Shape (as written in `20261129000002_trip_documents.sql`, applied live on 2026-12-01):** a `trip_documents` table with primary key `(user_id, trip_id)`, `user_id uuid not null default auth.uid()` referencing `auth.users` with `on delete cascade`, `doc jsonb not null`, a `schema int not null` column (check `>= 1`, the snapshot schema version), `updated_at timestamptz not null` and `deleted_at timestamptz`. Checks: `doc` is a JSON object and `octet_length(doc::text) <= 1000000`. RLS is on, with only select, insert and update policies `to authenticated` on `user_id = (select auth.uid())`. The insert and update policies also reject a JWT with `is_anonymous = true`. There is **no DELETE grant and no delete policy**: the client has no delete path, which also stops a delete-then-reinsert from reviving a tombstone and freeing a slot under the row cap. Privileges are revoked from `public`, `anon` and `authenticated` first, then select, insert and update are granted to `authenticated`.
- **Server-owned columns and limits (triggers):** `updated_at` is always set from the server clock. `user_id` is immutable. At most 100 rows per user (tombstones count), enforced with a per-user advisory lock. A `deleted_at` set from NULL is stamped with the server clock and the doc is wiped to `{}`. Tombstones are terminal: a later update cannot clear `deleted_at` or restore the doc, and such attempts are silently ignored, not raised. Per-user storage is bounded only by 100 rows x 1 MB (about 100 MB), and email confirmation must stay on.
- Mapping `TripDoc` onto `trips`, `itinerary_items` and `expenses` would lose the group, journal and weather data, so the normalized tables stay unused. Local trip ids must be UUIDs so an upload is an idempotent upsert.
- **Conflict rule (as built):** the whole trip is the unit and the **last upload to arrive wins**. `updated_at` is set by the server on every write and is not compared by anything, so "newer `updated_at` wins" is **not implemented**. With upload-only and a single editing device this is enough for a course app. Field-level merge is out of scope.
- **Trigger:** upload after a trip is saved, debounced, and retry on the next launch when offline. Never block the UI on it.
- **Deletes (as built):** the app has no local hard delete, so "a local delete sets `deleted_at`" is **not implemented**. The user archives a trip instead (see Implementation notes), and archiving does not touch `deleted_at`. The repository's `markDeleted` call exists and is unit-tested but no UI uses it. Because the server grants no DELETE, tombstones are the only server-side removal short of deleting the account.
- **Restore (two-way):** deferred. Revisit only if the course scope requires a second device.
- If sync is cut for time, record "offline-only by design" here and keep only the auth tasks.

## Threat notes
| Threat | Mitigation |
|---|---|
| Token theft from the device | Encrypted app-private storage, backups excluded, a short access-token lifetime (Supabase default 1 hour), refresh-token rotation on. |
| Stolen refresh token used forever | Set a session time-box and an inactivity timeout in the Supabase Auth settings. Sign-out clears local state. |
| Secrets in the APK | Only the publishable key ships. Never a secret or `service_role` key. The ORS key stays server-side. |
| Credential stuffing or brute force | Supabase Auth rate limits plus a password policy (minimum 8 characters) set in the dashboard. The app never stores the password. |
| Cleartext or MITM | HTTPS only. The manifest sets neither `usesCleartextTraffic` nor a network security config today, and the platform default at targetSdk 37 is cleartext-off, so task 4 sets `usesCleartextTraffic="false"` explicitly. No custom trust managers. Certificate pinning is optional and out of scope. |
| Leaking tokens in logs | The debug interceptor is `Level.BASIC` today, which is safe. Release builds use `Level.NONE`. If the level is ever raised, redact `Authorization` and `apikey`, and never use `BODY` on auth calls (they carry the password and tokens). |
| One account reading another's data | RLS scopes by `auth.uid()`. Add a test that a second user gets zero rows. |
| Rows with no owner, or moved to another owner | `trips.user_id` is nullable today, and the existing update policies have no `with check`, so a user could set `user_id` to someone else's or repoint `itinerary_items.trip_id`. Before any client writes to these tables, a migration backfills or deletes null rows, sets `user_id not null default auth.uid()`, and adds `with check` to every update policy. New tables start with both. |
| Session left after sign-out, or guest data inherited by a second account | Sign-out clears tokens, per-user caches and the pending upload queue. Guest trips are claimed once and then marked claimed, so a second account cannot inherit them. Test the back stack. |
| Fake accounts through sign-up | Keep email confirmation on. |
| Weak input handling | Validate email format and password length client-side. The server stays the source of truth. |
| Backup writes after sign-out or by the wrong user | Upload only while a session exists, and take `user_id` from the server default `auth.uid()`, never from the client. |

## Open items to verify before implementation
These were not confirmed from primary documentation during this design:
- The exact request and response shape of the password and refresh-token grants, and the refresh-token reuse-interval defaults.
- Whether a publishable key passes `ors-proxy`'s `verify_jwt = true` check. It is not a JWT, so the function may need `verify_jwt = false` plus its own check. Today the function never reads the token: `verify_jwt` only proves the JWT is validly signed, so the legacy anon JWT and any user JWT both pass, and its rate limiter keys on `x-forwarded-for`. Sending a signed-in token adds no protection unless the function calls `auth.getUser()` (or checks `role` and `sub`) and rate-limits per user. The current client sends `SUPABASE_ANON_KEY` from `local.properties`, and the legacy anon key stops working at the end of 2026, so this must be settled before then.
- The current Supabase rate-limit numbers. `supabase/config.toml` has no `[auth]` section, and task 1 has not been done or recorded anywhere in the repo, so the dashboard settings (email confirmation on, anonymous sign-ins off, password policy, rate limits, SMTP) are neither reproducible nor verified. Record them in the roadmap or add an `[auth]` section.
- The current status of `EncryptedSharedPreferences` and the recommended Keystore pattern.

## Ordered implementation tasks
1. In the Supabase dashboard: enable email auth and confirmation, set the password policy, refresh-token rotation, a session time-box and inactivity timeout, and SMTP for the demo. Record the settings in the roadmap. Resolve the three open items above first.
2. Add `SessionStore` (interface, encrypted implementation, in-memory fake) with unit tests. Exclude the token file in `backup_rules.xml` and `data_extraction_rules.xml`, and handle unreadable restored ciphertext as signed out.
3. Add `AuthRepository` and the Retrofit `AuthApi` (sign up, sign in, refresh, sign out). Test it with a mock web server.
4. Add the OkHttp interceptor and `Authenticator` (single-flight refresh), with log redaction, `Level.NONE` in release and `usesCleartextTraffic="false"` in the manifest. Test refresh-once-on-401 and that a network error does not sign out.
5. Rewire `LoginActivity`: real sign-in and sign-up, error messages for bad credentials and offline, remove the Google chooser stub.
6. Launch routing: stored session goes to Home, otherwise Login. Wire `ProfileActivity` sign-out and the account card to the real user.
7. Scope local trip data by user id, and claim existing local trips on first sign-in. Make local trip ids UUIDs.
8. Send the bearer token to `ors-proxy`, settle the `verify_jwt` question, and make the function check the user (`auth.getUser()`) and rate-limit per user. Move the client to the publishable key before the legacy anon key is retired.
9. Add the migration that fixes `trips.user_id` and the update-policy `with check` gaps, then an RLS test with two users, then a lint and security pass.
10. Google sign-in through Supabase's Google provider with the Android credential manager. Use the nonce and ID-token flow, and lock down the redirect URL allowlist. Status: built on this branch (Credential Manager provider, ID-token exchange with a hashed nonce, error mapping, hidden button when `GOOGLE_WEB_CLIENT_ID` is blank). The button flow falls back once to the Google ID option when old Play services (for example 23.18.18) answers NoCredentialException. Verified live on 2026-12-01: a real emulator sign-in created a Google-provider row in the live `auth.users` (confirmed in the dashboard). Also covered by unit tests and MockWebServer tests; the Espresso tests were compiled but not run. Not yet checked: logcat for token leaks, sign-out, and a second sign-in.
11. Optional, only if sync stays in scope: the `trip_documents` migration (applying it live needs approval), the upload worker with a debounce and a retry, and the soft delete.

## Consequences
Real accounts and working RLS, with no new heavy dependency. The cost is that we maintain token refresh and storage ourselves. The app gets a small required online step on first sign-in. Trip backup is optional, one-way and last-write-wins at trip level, which keeps the server small and the offline-first behavior unchanged.

## Implementation notes
Recorded while building account scoping (slice S7). They describe what the code does today and which gaps are accepted for now.

- **Local data is in the device owner's Google auto-backup, by design.** Local trips (Room) and the `PrototypeStore` documents are not excluded from Android backup. Only the session tokens and the backup queue state are excluded (`backup_rules.xml`, `data_extraction_rules.xml`). The guest-claim flag and the last-sample-user marker travel with the trip data on purpose. Restoring onto another device is out of scope and untested.
- **First sign-in wins the guest claim.** Trips with no owner (made before accounts existed) go to the first account that signs in on the device, once. Any later account inherits nothing. The device's first user is trusted to be its owner. A restore onto a new device keeps the flag, so it does not reopen the claim.
- **Defense in depth is deferred.** Trip lists, counts and the trip screens are owner-scoped, but item-level DAO reads and the repository write paths (update, delete, reorder by item id) are not checked against the signed-in user. Trip and item ids are random UUIDs that are never shown, so another account's id is not guessable from the UI. Add an ownership assertion to the write paths and scope the item reads if that assumption stops holding.
- **Global settings are not per user.** Home currency, the travel buffer and the per-stop `itemDetails` maps live in one device-wide document. The sample trip is reset on sign-out and when a different user's session is established, with a fixed seed currency, so those settings never leak into it. Other trips keep using the shared settings.
- **Photo URI permissions are not released on sign-out.** Journal photos use persisted read grants, which stay in place after sign-out. The photos are hidden with their trip, not revoked.
- **The signed-in user id is cached in memory.** Trip reads run on the disk executor and read an in-memory holder, filled once at launch on the auth executor and updated when a session is established, a sign-out starts or the session dies. Until the first fill the holder reads as signed out (fail closed) after a bounded wait.

Recorded while building the backup switch (slice S8e).

- **Backup is opt-in and off by default, per signed-in user.** Turning it on on Profile shows a disclosure first: what is uploaded (trip stops, notes, journal text, expenses and budget, group member names), what is not (the photo files themselves; only a device-local link to each is in the document), that it is stored under the user's account, and that turning it off does not delete what was already backed up. Cancel leaves it off. Turning it on queues every owned trip once.
- **Turning backup off does not delete the server copy.** No server-side delete path exists yet. Off stores the choice first, then cancels queued and running jobs and clears that user's local queue and status records. The Profile text says so. A delete-my-backup action is future work.
- **The consent flag is excluded from backup.** It lives in its own preferences file (`tripfit_backup_settings`, listed in `LocalOnlyPrefs`), excluded from `backup_rules.xml` and from both `cloud-backup` and `device-transfer` in `data_extraction_rules.xml` (`BackupRulesTest` enforces it). A restored flag would switch uploads on for an account on another device that never agreed. The flag fails closed: a missing key, a corrupt value or a storage error all read as off.
- **The WorkManager database is excluded from backup** (`androidx.work.workdb` and its `-wal` and `-shm` files, in all three rule sections), because queued job inputs hold user and trip ids.
- **Restore remains out of scope.** Uploads stay one-way.
- **An upload already in flight when backup is switched off may still finish.** The switch stores the choice first and cancels queued and running jobs, but an upload that has already left the device cannot be recalled. Once the choice is off the uploader writes no status, clears nothing it should not, and the worker queues no follow-up.
- **Consent persists across sign-out and sign-in for the same user.** It is keyed by user id and is not cleared by sign-out, so signing back in as the same account finds backup still on. Another account starts off. Sign-out still drops every queue and cancels every job.
- **Stale per-user consent keys stay on the device.** A user who turned backup on and never turned it off keeps a small flag keyed by their id in `tripfit_backup_settings` after they stop using the app on this device. Turning it off removes the key. The file is local-only and excluded from backup.
- **The disclosure copy must track the snapshot.** `TripSnapshotMapperTest` pins the exact key set of the uploaded document and `BackupDisclosureCopyTest` checks the dialog names every kind of data in it. Adding a field means updating both.

Recorded while building archive and restore.

- **Archive instead of delete.** There is no hard delete in the app. A user can archive a trip, which hides it from the Home list, and restore it from Profile, Archived trips. Archiving never deletes data, never touches Room rows and never cancels backup. The sample trip cannot be archived.
- **The flag lives in the trip's `TripDoc` meta** (`archived`, default false; older documents without it load as false), so there is no Room schema change and no migration. It is per trip id, and trips are already owner-scoped. Editing a trip's details keeps the flag.
- **It is included in the backup.** Archiving is a normal user write through `DocumentStore.saveTrip`, so it notifies the backup listener and rides along in the snapshot as one additive key (`doc.meta.archived`). The snapshot schema stays 1. The disclosure copy now names "whether a trip is archived", and the pinned key-set test and the disclosure test were updated with it.
- **The server `deleted_at` column and `markDeleted` exist but are not wired to any UI.** Archive does not set them. A server-side delete, and a delete-my-backup action, remain future work.

Recorded in the final review pass (slice S10).

- **Task 11 SQL status (2026-12-01).** The `trip_documents` migration and both pgTAP files (`trip_documents_rls.test.sql`, plan 33, and `trips_rls.test.sql`, plan 6) ran locally: 39 of 39 assertions passed, through `psql` in the DB container because `supabase test db` fails on a broken `pg_prove` image. Both migrations were then applied to the live project, and a rolled-back live simulation passed 50 of 50 RLS checks. Not yet done: a backup upload from the app (Google sign-in itself is now verified), and a test of two parallel inserts racing the row cap.
- **Local ownership is split.** Room trips are filtered by an owner column. `PrototypeStore` documents are keyed by trip id and shared device-wide, so isolation between two accounts on one device rests on trip ids not being guessable, not on a per-user key.
- **Archive and `deleted_at`.** Archive is a flag in the trip document (`meta.archived`) that is uploaded with the snapshot. It is the only user-facing way to remove a trip from view. Nothing sets `deleted_at` from the app.
- **Home's empty message** comes from one `LiveData<HomeEmptyState>` derived from the same trip split as the lists, so archiving the last visible trip goes straight to "all archived" and never flashes "no trips".
