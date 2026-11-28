# ADR-001: Real authentication with Supabase Auth

Status: Proposed (design only, no code). Date: 2026-11-29.

## Context
- `LoginActivity` accepts any non-empty email and password, and the Google button opens a hardcoded chooser. Both go straight to `HomeActivity`.
- `ProfileActivity` has a Sign out action that only returns to Login. There is no session.
- The Supabase schema already assumes real users: `trips.user_id` references `auth.users`, and RLS policies on `trips`, `itinerary_items` and `expenses` check `auth.uid()`. `cities` and `places` are public-read.
- The app is offline-first. Trips live in `PrototypeStore` and Room. Edge function `ors-proxy` runs with `verify_jwt = true`, so today the app can only call it with the anon key.
- Retrofit and OkHttp are already dependencies. Java 11, minSdk 24, no Compose.

## Options
1. **Supabase Auth, email and password, called over REST (GoTrue) with the existing Retrofit/OkHttp.** No new SDK. Small surface. We own token storage and refresh.
2. **supabase-kt / supabase-java SDK.** Handles refresh and sessions. The official SDK is Kotlin-first and adds a large dependency to a Java-only app.
3. **Firebase Auth.** Easy Google sign-in, but a second backend that RLS cannot read, so every policy would need a custom JWT bridge.
4. **Keep it fake (status quo).** Fine for a demo, but any sync would write rows no user owns.

## Decision
Option 1. Email and password first. Google sign-in comes later through Supabase's OAuth with the Android credential manager, and the hardcoded chooser goes away now.

- **Endpoints:** `POST /auth/v1/signup`, `/auth/v1/token?grant_type=password`, `/auth/v1/token?grant_type=refresh_token`, `/auth/v1/logout`. Only the anon (publishable) key ships in the app.
- **Session storage:** access token, refresh token and expiry in `EncryptedSharedPreferences` (Keystore-backed), behind a small `SessionStore` interface so unit tests use an in-memory fake. The tokens never go in logs, `PrototypeStore` documents, or backups (`allowBackup` rules exclude the file).
- **Refresh:** an OkHttp `Authenticator` refreshes once on 401 or when the token is within 60 s of expiry, then retries. A failed refresh clears the session and returns to Login.
- **Sign out:** call `/logout` best-effort, always clear local tokens, return to Login with a cleared back stack.
- **RLS mapping:** requests carry `Authorization: Bearer <access token>`, so `auth.uid()` is the signed-in user and the existing policies apply unchanged. New trips set `user_id` from the session's user id. No policy changes are needed.
- **Offline-first:** local data stays usable with no network. Launch reads the stored session and goes straight to Home, and an expired access token does not block the app. Only sync and the ORS proxy need a valid token. Signing in the first time needs a connection. Guest or sample trips stay local and are claimed (their `user_id` set) after the first sign-in.
- **Account scoping:** local trip documents are keyed by user id after sign-in so a second account on one device does not see the first one's trips.
- **Email confirmation:** keep it on in Supabase. The app shows "check your email" after sign-up.

## Threat notes
| Threat | Mitigation |
|---|---|
| Token theft from the device | Keystore-encrypted storage, backups excluded, short access-token lifetime, refresh-token rotation on. |
| Secrets in the APK | Only the anon key ships. Never the service-role key. The ORS key stays server-side. |
| Credential stuffing or brute force | Supabase Auth rate limits plus the password policy (min 8 characters) set in the dashboard. The app never stores the password. |
| Cleartext or MITM | HTTPS only (`usesCleartextTraffic=false`). No custom trust managers. Certificate pinning is optional and out of scope. |
| Leaking tokens in logs | The OkHttp logging interceptor must redact `Authorization` and never log auth request bodies. |
| One account reading another's data | RLS already scopes by `auth.uid()`. Add a test that a second user gets zero rows. |
| Session left after sign-out | Clear tokens and the per-user caches. Test the back stack. |
| Weak input handling | Validate email format and password length client-side. The server stays the source of truth. |

## Ordered implementation tasks
1. Enable email auth and confirmation, set the password policy and token rotation in the Supabase dashboard. Record it in the roadmap.
2. Add `SessionStore` (interface, encrypted implementation, in-memory fake) with unit tests.
3. Add `AuthRepository` and the Retrofit `AuthApi` (sign up, sign in, refresh, sign out). Test it with a mock web server.
4. Add the OkHttp interceptor and `Authenticator`, with log redaction. Test refresh-once-on-401.
5. Rewire `LoginActivity`: real sign-in and sign-up, error messages for bad credentials and offline, remove the Google chooser stub.
6. Launch routing: stored session goes to Home, otherwise Login. Wire `ProfileActivity` sign-out and the account card to the real user.
7. Scope local trip data by user id, and claim existing local trips on first sign-in.
8. Send the bearer token to `ors-proxy` and sync, and set `trips.user_id` from the session.
9. Add an RLS test with two users, and a lint and security pass.
10. Google sign-in via Supabase OAuth with the credential manager.

## Consequences
Real accounts and working RLS, with no new heavy dependency. The cost is that we maintain token refresh and storage ourselves. The app gets a small required online step on first sign-in.
