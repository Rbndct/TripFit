# Auth fixtures: PROVISIONAL

These JSON files are **hand-authored** from the documented Supabase Auth (GoTrue) response shapes.
They are **not** real captures. Slice S0 (a human step against the live project) has not happened yet.

All tokens and ids are obviously fake. Never put a real token, key or password here.

After S0:

1. Replace each file with a sanitized real capture (fake tokens, fake emails, same structure).
2. Re-run `./gradlew testDebugUnitTest` and fix any parser or error mapping that the real shapes break.

The `err_legacy_invalid_grant.json` file covers the older `{"error","error_description"}` body shape;
keep it even after real captures arrive, if the live project can still produce it.
