# ADR-001: Real authentication with Supabase Auth, and optional trip backup

Status: Proposed (design only, no code). Date: 2026-11-29.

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
- **Account scoping:** local trip documents are keyed by user id after sign-in, so a second account on one device does not see the first one's trips.
- **Email confirmation:** keep it on. The app shows "check your email" after sign-up. Turning it off would let anyone register an address they do not own. Supabase's built-in mailer is rate-limited and meant for trials, so the demo needs a custom SMTP sender or a pre-confirmed demo account.

## Sync decision
Cross-device sync is **not** a proposal requirement, so it is optional and built last. If built, it is **upload-only trip backup**, not two-way sync.

- **Source of truth:** the device. The server copy is a backup and a read-only mirror for a future restore.
- **Shape:** a new `trip_documents` table (`trip_id uuid primary key`, `user_id uuid not null default auth.uid()`, `doc jsonb not null`, `updated_at timestamptz not null`, `deleted_at timestamptz`) with RLS written as separate select, insert, update and delete policies `to authenticated`, each with `using` and `with check` on `user_id = (select auth.uid())`, so a client cannot write a row for another user. The key is `(user_id, trip_id)`, and a `check (octet_length(doc::text) <= 1000000)` caps the size. Mapping `TripDoc` onto `trips`, `itinerary_items` and `expenses` would lose the group, journal and weather data, so the normalized tables stay unused. Local trip ids must be UUIDs so an upload is an idempotent upsert.
- **Conflict rule:** the whole trip is the unit, and the newer `updated_at` wins. With upload-only and a single editing device this is rare, and it is enough for a course app. Field-level merge is out of scope.
- **Trigger:** upload after a trip is saved, debounced, and retry on the next launch when offline. Never block the UI on it.
- **Deletes:** a local delete sets `deleted_at` on the server rather than removing the row.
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
- The current Supabase rate-limit numbers. `supabase/config.toml` has no `[auth]` section, so the dashboard settings in task 1 are not reproducible from the repo. Record them in the roadmap or add an `[auth]` section.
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
10. Google sign-in through Supabase's Google provider with the Android credential manager. Use the nonce and ID-token flow, and lock down the redirect URL allowlist.
11. Optional, only if sync stays in scope: the `trip_documents` migration (applying it live needs approval), the upload worker with a debounce and a retry, and the soft delete.

## Consequences
Real accounts and working RLS, with no new heavy dependency. The cost is that we maintain token refresh and storage ourselves. The app gets a small required online step on first sign-in. Trip backup is optional, one-way and last-write-wins at trip level, which keeps the server small and the offline-first behavior unchanged.
