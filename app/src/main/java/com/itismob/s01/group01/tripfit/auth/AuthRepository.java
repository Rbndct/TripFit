package com.itismob.s01.group01.tripfit.auth;

import androidx.annotation.Nullable;

import com.google.gson.stream.MalformedJsonException;
import com.itismob.s01.group01.tripfit.BuildConfig;
import com.itismob.s01.group01.tripfit.data.AppExecutors;
import com.itismob.s01.group01.tripfit.data.remote.AuthApi;
import com.itismob.s01.group01.tripfit.data.remote.SupabaseKey;
import com.itismob.s01.group01.tripfit.data.remote.dto.AuthCredentialsRequest;
import com.itismob.s01.group01.tripfit.data.remote.dto.IdTokenRequest;
import com.itismob.s01.group01.tripfit.data.remote.dto.AuthErrorDto;
import com.itismob.s01.group01.tripfit.data.remote.dto.AuthSessionDto;
import com.itismob.s01.group01.tripfit.data.remote.dto.AuthUserDto;
import com.itismob.s01.group01.tripfit.data.remote.dto.RefreshRequest;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Email/password authentication against Supabase Auth, following the {@code CurrencyRepository}
 * pattern: its own single-thread network executor and callbacks delivered on the main thread.
 *
 * <p>Rules this class enforces:
 * <ul>
 *   <li>The user's access token is sent only to logout and to the profile lookup
 *       ({@link #fetchUserBlocking}, used to name the calendar), never to sign-in, sign-up or refresh.</li>
 *   <li>Expiry is {@code now + clamp(expires_in)} from the injected clock, not the server's {@code expires_at}.</li>
 *   <li>The local session is cleared only when the refresh token is proven dead
 *       ({@link AuthError#SESSION_INVALID}); offline, 5xx, conflicts and config problems keep it.</li>
 *   <li>Sign-out always clears the local session first, then revokes it on the server best-effort.</li>
 *   <li>Passwords, tokens and request bodies are never logged or put in messages.</li>
 *   <li>Every callback is delivered exactly once, even when the store or the work throws.</li>
 *   <li>A sign-in or sign-up that saved a session tells {@link SessionEvents} (never a refresh).</li>
 * </ul>
 *
 * <p>Concurrency: one process-wide lock ({@link #SESSION_LOCK}) serialises every session mutation
 * (save after sign-in/sign-up/refresh, clear on sign-out/dead refresh), across all instances.
 * Network calls run outside it. A refresh commits its result only if the stored refresh token is
 * still the one the refresh started with (compare-and-set), so a sign-out or a sign-in of another
 * user during an in-flight refresh is never undone. Refresh calls are additionally single-flight
 * ({@link #REFRESH_LOCK}): a caller that queued behind another refresh adopts its result instead of
 * spending the already-rotated refresh token again.
 */
public class AuthRepository implements TokenRefresher, AuthService {

    private static final int TIMEOUT_SEC = 15;
    private static final int CALL_TIMEOUT_SEC = 30;
    /** No auth response is legitimately larger; bounds memory use against a hostile or broken server. */
    private static final long MAX_BODY_BYTES = 64L * 1024L;
    private static final long MIN_EXPIRES_IN_SEC = 1L;
    private static final long MAX_EXPIRES_IN_SEC = 86_400L;

    /** Guards every read-modify-write of the stored session. Static: shared by all instances. */
    private static final Object SESSION_LOCK = new Object();
    /** Makes refresh single-flight across instances. Never taken while holding {@link #SESSION_LOCK}. */
    private static final Object REFRESH_LOCK = new Object();

    /** Its own thread: a slow auth call must not stall the shared diskIO executor used by the database. */
    private static final Executor NETWORK = Executors.newSingleThreadExecutor();

    /** What a sign-up produced: a saved session, or "check your email" (no session). */
    public static final class SignUpOutcome {
        private final Session session;

        private SignUpOutcome(@Nullable Session session) {
            this.session = session;
        }

        /** The "confirm your email" outcome (no session). Public so fakes can build one. */
        public static SignUpOutcome checkEmail() {
            return new SignUpOutcome(null);
        }

        /** The "account created and signed in" outcome. Public so fakes can build one. */
        public static SignUpOutcome signedIn(Session session) {
            return new SignUpOutcome(Objects.requireNonNull(session, "session"));
        }

        public boolean isCheckEmail() {
            return session == null;
        }

        /** The saved session, or null when {@link #isCheckEmail()}. */
        @Nullable
        public Session getSession() {
            return session;
        }

        @Override
        public String toString() {
            return "SignUpOutcome{" + (session == null ? "checkEmail" : "signedIn") + "}";
        }
    }

    /** Raw outcome of one HTTP exchange: exactly one of body or error is set. */
    private static final class Reply {
        final AuthSessionDto body;
        final AuthError error;
        final AuthErrorDto errorBody;

        Reply(@Nullable AuthSessionDto body, @Nullable AuthError error, @Nullable AuthErrorDto errorBody) {
            this.body = body;
            this.error = error;
            this.errorBody = errorBody;
        }
    }

    @Nullable
    private final AuthApi api;
    private final String apiKey;
    @Nullable
    private final String keyAuthorization;
    private final SessionStore store;
    private final LongSupplier clockMs;
    private final Executor network;
    private final Executor mainThread;
    @Nullable
    private final SessionEvents sessionEvents;

    public AuthRepository(SessionStore store) {
        this(store, null);
    }

    /** {@code sessionEvents} hears about every sign-in or sign-up that saved a session. */
    public AuthRepository(SessionStore store, @Nullable SessionEvents sessionEvents) {
        this(defaultHttpClient(), BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY, store,
                System::currentTimeMillis, NETWORK, AppExecutors.getInstance().mainThread(), sessionEvents);
    }

    /**
     * Test seam: a client + base URL (MockWebServer), injected clock (ms) and executors.
     * A missing or unsafe URL or key leaves the API null, so every network call fails fast with
     * {@link AuthError#UNKNOWN} instead of throwing from the constructor.
     */
    AuthRepository(OkHttpClient httpClient, @Nullable String supabaseUrl, @Nullable String apiKey,
                   SessionStore store, LongSupplier clockMs, Executor network, Executor mainThread) {
        this(httpClient, supabaseUrl, apiKey, store, clockMs, network, mainThread, null);
    }

    AuthRepository(OkHttpClient httpClient, @Nullable String supabaseUrl, @Nullable String apiKey,
                   SessionStore store, LongSupplier clockMs, Executor network, Executor mainThread,
                   @Nullable SessionEvents sessionEvents) {
        this.sessionEvents = sessionEvents;
        this.store = store;
        this.clockMs = clockMs;
        this.network = network;
        this.mainThread = mainThread;
        this.apiKey = SupabaseKey.usable(apiKey);
        this.keyAuthorization = SupabaseKey.anonBearer(apiKey);
        HttpUrl base = this.apiKey.isEmpty() ? null : parseBaseUrl(supabaseUrl);
        this.api = base == null ? null : buildApi(hardenClient(httpClient), base);
    }

    // ---- public API ----

    /** The stored session, or null. Blocking disk/Keystore work: call off the main thread. */
    @Nullable
    @Override
    public Session currentSession() {
        return store.get();
    }

    @Override
    public void signIn(String email, String password, @Nullable AuthResult.Callback<Session> callback) {
        run(callback, () -> signInBlocking(email, password));
    }

    @Override
    public void signInWithIdToken(String idToken, String rawNonce,
                                  @Nullable AuthResult.Callback<Session> callback) {
        run(callback, () -> signInWithIdTokenBlocking(idToken, rawNonce));
    }

    @Override
    public void signUp(String email, String password, @Nullable AuthResult.Callback<SignUpOutcome> callback) {
        run(callback, () -> signUpBlocking(email, password));
    }

    /**
     * Clears the local session, then revokes it on the server best-effort. Delivers success when the
     * local clear worked (even if the revoke failed). If the store cannot clear after one retry it
     * delivers {@link AuthError#UNKNOWN} so the UI does not claim the user is signed out; the
     * server revoke is still attempted.
     */
    public void signOut(@Nullable AuthResult.Callback<Void> callback) {
        run(callback, this::signOutBlocking);
    }

    /** Async refresh; the rotated token is saved before the callback runs. */
    public void refresh(@Nullable AuthResult.Callback<Session> callback) {
        run(callback, () -> refreshBlocking(null));
    }

    /**
     * Synchronous refresh for the backup worker. Equivalent to {@link #refreshBlocking(String)}
     * without a stale token.
     *
     * <p><b>Never call from the main thread</b>: it blocks on the network and on disk/Keystore I/O.
     * There is no {@code Looper} guard because that cannot be exercised on the plain JVM without
     * Robolectric; the contract is documented instead.
     */
    public AuthResult<Session> refreshBlocking() {
        return refreshBlocking(null);
    }

    /**
     * Synchronous refresh for the OkHttp Authenticator. Pass the access token the failed request
     * carried: if the stored session already holds a different one, another caller refreshed in the
     * meantime and the stored session is returned with no network call (single-flight for
     * concurrent 401s). Otherwise the refresh runs; concurrent callers queue and adopt its result.
     * A refresh token may be used once, and the rotated one is saved before this returns.
     *
     * <p><b>Never call from the main thread</b>: it blocks on the network and on disk/Keystore I/O.
     * There is no {@code Looper} guard because that cannot be exercised on the plain JVM without
     * Robolectric; the contract is documented instead.
     *
     * @param staleAccessToken the rejected access token, or null to refresh unconditionally
     */
    @Override
    public AuthResult<Session> refreshBlocking(@Nullable String staleAccessToken) {
        try {
            return doRefresh(staleAccessToken);
        } catch (RuntimeException e) {
            return AuthResult.failure(AuthError.UNKNOWN);
        }
    }

    /**
     * The signed-in user's server profile ({@code GET /auth/v1/user}), for the display name only.
     * Best effort: no session, a failed refresh, any HTTP or parse failure gives null. A token
     * that is about to expire is refreshed first.
     *
     * <p><b>Never call from the main thread</b>: it blocks on the network and on disk/Keystore I/O.
     */
    @Nullable
    public AuthUserDto fetchUserBlocking() {
        try {
            Session session = api == null ? null : readSession();
            if (session != null && session.needsRefresh(clockMs.getAsLong() / 1000L)) {
                AuthResult<Session> refreshed = refreshBlocking(session.accessToken);
                session = refreshed.isSuccess() ? refreshed.getData() : null;
            }
            if (session == null) {
                return null;
            }
            Response<AuthUserDto> response = api.getUser(apiKey, "Bearer " + session.accessToken).execute();
            if (response.isSuccessful()) {
                return response.body();
            }
            ResponseBody error = response.errorBody();
            if (error != null) {
                error.close();
            }
            return null;
        } catch (IOException | RuntimeException e) {
            return null; // the name is a nicety: callers fall back to the email
        }
    }

    // ---- blocking implementations ----

    private AuthResult<Session> doRefresh(@Nullable String staleAccessToken) {
        Session first = readSession();
        if (first == null) {
            return AuthResult.failure(AuthError.SESSION_INVALID);
        }
        if (isNewerThan(first, staleAccessToken)) {
            return AuthResult.success(first);
        }
        synchronized (REFRESH_LOCK) {
            Session current = readSession();
            if (current == null) {
                return AuthResult.failure(AuthError.SESSION_INVALID);
            }
            if (!current.refreshToken.equals(first.refreshToken) || isNewerThan(current, staleAccessToken)) {
                return AuthResult.success(current); // another caller rotated it while we queued
            }
            if (api == null) {
                return AuthResult.failure(AuthError.UNKNOWN);
            }
            Reply reply = execute(api.refresh(apiKey, keyAuthorization, new RefreshRequest(current.refreshToken)), true);
            return commitRefresh(current, reply);
        }
    }

    /** Applies a refresh outcome only if the stored session is still the one the refresh started from. */
    private AuthResult<Session> commitRefresh(Session started, Reply reply) {
        synchronized (SESSION_LOCK) {
            Session now = store.get();
            if (reply.error != null) {
                if (reply.error == AuthError.SESSION_INVALID && now != null
                        && now.refreshToken.equals(started.refreshToken)) {
                    clearWithRetry();
                }
                return AuthResult.failure(reply.error);
            }
            if (now == null) {
                return AuthResult.failure(AuthError.SESSION_INVALID); // signed out while in flight
            }
            if (!now.refreshToken.equals(started.refreshToken)) {
                // Someone else changed the session in flight: keep theirs, never overwrite.
                return now.userId.equals(started.userId)
                        ? AuthResult.success(now)
                        : AuthResult.<Session>failure(AuthError.SESSION_INVALID);
            }
            return saveSession(reply.body, started.userId, started.email);
        }
    }

    private AuthResult<Session> signInBlocking(String email, String password) {
        if (api == null) {
            return AuthResult.failure(AuthError.UNKNOWN);
        }
        String cleanEmail = clean(email);
        Reply reply = execute(api.signInWithPassword(apiKey, keyAuthorization,
                new AuthCredentialsRequest(cleanEmail, password == null ? "" : password)), false);
        if (reply.error != null) {
            return AuthResult.<Session>failure(reply.error);
        }
        AuthResult<Session> saved = saveSession(reply.body, null, cleanEmail);
        if (saved.isSuccess()) {
            announceEstablished();
        }
        return saved;
    }

    private AuthResult<Session> signInWithIdTokenBlocking(@Nullable String idToken, @Nullable String rawNonce) {
        if (api == null) {
            return AuthResult.failure(AuthError.UNKNOWN);
        }
        if (isBlank(idToken) || isBlank(rawNonce)) {
            return AuthResult.failure(AuthError.GOOGLE_REJECTED); // nothing to exchange: no network call
        }
        Reply reply = execute(api.signInWithIdToken(apiKey, keyAuthorization,
                new IdTokenRequest(idToken, rawNonce)), false, true);
        if (reply.error != null) {
            return AuthResult.<Session>failure(reply.error);
        }
        // No typed email for Google: the server user object is the only source (null fallback), so a
        // response without an email fails closed in saveSession exactly like a partial password body.
        AuthResult<Session> saved = saveSession(reply.body, null, null);
        if (saved.isSuccess()) {
            announceEstablished();
        } else {
            revokeOrphan(reply.body.getAccessToken()); // the server made a session we cannot keep
        }
        return saved;
    }

    /** Best-effort logout of a server session that was never saved locally. Token is never logged. */
    private void revokeOrphan(@Nullable String accessToken) {
        if (api == null || isBlank(accessToken)) {
            return;
        }
        try {
            Response<ResponseBody> response = api.logout(apiKey, "Bearer " + accessToken).execute();
            ResponseBody body = response.body();
            if (body != null) {
                body.close();
            }
        } catch (IOException | RuntimeException ignored) {
            // best-effort: the original failure is what the caller must see
        }
    }

    private AuthResult<SignUpOutcome> signUpBlocking(String email, String password) {
        if (api == null) {
            return AuthResult.failure(AuthError.UNKNOWN);
        }
        String cleanEmail = clean(email);
        Reply reply = execute(api.signUp(apiKey, keyAuthorization,
                new AuthCredentialsRequest(cleanEmail, password == null ? "" : password)), false);
        if (reply.error != null) {
            if (reply.errorBody != null && AuthErrorMapper.isAlreadyRegistered(reply.errorBody)) {
                // Defensive: with email confirmation ON the server already answers 200 for existing emails.
                return AuthResult.success(new SignUpOutcome(null)); // no account enumeration
            }
            return AuthResult.failure(reply.error);
        }
        if (isBlank(reply.body.getAccessToken())) {
            return AuthResult.success(new SignUpOutcome(null)); // confirmation required: a bare user, no session
        }
        AuthResult<Session> saved = saveSession(reply.body, null, cleanEmail);
        if (!saved.isSuccess()) {
            return AuthResult.<SignUpOutcome>failure(saved.getFailure().getError());
        }
        announceEstablished();
        return AuthResult.success(new SignUpOutcome(saved.getData()));
    }

    /** After the save, outside {@link #SESSION_LOCK}: listeners must never run under the session lock. */
    private void announceEstablished() {
        if (sessionEvents != null) {
            sessionEvents.notifySessionEstablished();
        }
    }

    private AuthResult<Void> signOutBlocking() {
        Session session = null;
        boolean cleared;
        synchronized (SESSION_LOCK) {
            try {
                session = store.get();
            } catch (RuntimeException ignored) {
                // unreadable store: still try to clear it below
            }
            cleared = clearWithRetry(); // first, so a crash or failed call can never leave the user signed in
        }
        if (session != null && api != null) {
            try {
                Response<ResponseBody> response = api.logout(apiKey, "Bearer " + session.accessToken).execute();
                ResponseBody body = response.body();
                if (body != null) {
                    body.close();
                }
            } catch (IOException | RuntimeException ignored) {
                // best-effort revoke: the local session is already gone (or reported as not cleared)
            }
        }
        return cleared ? AuthResult.<Void>success(null) : AuthResult.<Void>failure(AuthError.UNKNOWN);
    }

    // ---- helpers ----

    /** Runs the work on the network executor and always delivers one result on the main executor. */
    private <T> void run(@Nullable AuthResult.Callback<T> callback, Supplier<AuthResult<T>> work) {
        network.execute(() -> {
            AuthResult<T> result;
            try {
                result = work.get();
            } catch (RuntimeException e) {
                result = AuthResult.failure(AuthError.UNKNOWN);
            }
            deliver(callback, result);
        });
    }

    @Nullable
    private Session readSession() {
        synchronized (SESSION_LOCK) {
            return store.get();
        }
    }

    private static boolean isNewerThan(Session session, @Nullable String staleAccessToken) {
        return staleAccessToken != null && !staleAccessToken.equals(session.accessToken);
    }

    /** Must be called holding {@link #SESSION_LOCK}. One retry; returns whether the store ended up cleared. */
    private boolean clearWithRetry() {
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                store.clear();
                return true;
            } catch (RuntimeException ignored) {
                // retry once, then report
            }
        }
        return false;
    }

    private Reply execute(Call<AuthSessionDto> call, boolean refreshGrant) {
        return execute(call, refreshGrant, false);
    }

    private Reply execute(Call<AuthSessionDto> call, boolean refreshGrant, boolean idTokenGrant) {
        try {
            Response<AuthSessionDto> response = call.execute();
            if (response.isSuccessful()) {
                AuthSessionDto body = response.body();
                return body == null ? new Reply(null, AuthError.UNKNOWN, null) : new Reply(body, null, null);
            }
            AuthErrorDto errorBody = AuthErrorDto.parse(readErrorBody(response));
            return new Reply(null, idTokenGrant
                    ? AuthErrorMapper.mapIdToken(response.code(), errorBody)
                    : AuthErrorMapper.map(response.code(), errorBody, refreshGrant), errorBody);
        } catch (MalformedJsonException e) {
            // Gson reports bad JSON as an IOException; that is a server problem, not a lost connection.
            return new Reply(null, AuthError.UNKNOWN, null);
        } catch (IOException e) {
            return new Reply(null, AuthError.OFFLINE, null);
        } catch (RuntimeException e) {
            return new Reply(null, AuthError.UNKNOWN, null); // e.g. a malformed 200 body
        }
    }

    /** The body is already capped at {@link #MAX_BODY_BYTES} by the client's interceptor. */
    private static String readErrorBody(Response<?> response) {
        ResponseBody errorBody = response.errorBody();
        if (errorBody == null) {
            return "";
        }
        try {
            return errorBody.string();
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * Builds a {@link Session} from a grant response and saves it; fails closed on a partial body.
     * A refresh response may omit the user, so the current session's id and email fill the gaps.
     */
    private AuthResult<Session> saveSession(AuthSessionDto dto, @Nullable String fallbackUserId,
                                            @Nullable String fallbackEmail) {
        AuthUserDto user = dto.getUser();
        String userId = user != null && !isBlank(user.getId()) ? user.getId() : fallbackUserId;
        String email = user != null && !isBlank(user.getEmail()) ? user.getEmail() : fallbackEmail;
        if (isBlank(dto.getAccessToken()) || isBlank(dto.getRefreshToken()) || isBlank(userId) || isBlank(email)) {
            return AuthResult.failure(AuthError.UNKNOWN);
        }
        // Expiry from the device clock plus the server's relative lifetime, so clock skew is harmless.
        long lifetimeSec = Math.max(MIN_EXPIRES_IN_SEC, Math.min(dto.getExpiresIn(), MAX_EXPIRES_IN_SEC));
        long expiresAtSec = clockMs.getAsLong() / 1000L + lifetimeSec;
        Session session = new Session(dto.getAccessToken(), dto.getRefreshToken(), expiresAtSec, userId, email);
        synchronized (SESSION_LOCK) {
            try {
                store.save(session);
            } catch (RuntimeException e) {
                return AuthResult.failure(AuthError.UNKNOWN);
            }
        }
        return AuthResult.success(session);
    }

    private <T> void deliver(@Nullable AuthResult.Callback<T> callback, AuthResult<T> result) {
        if (callback != null) {
            mainThread.execute(() -> callback.onResult(result));
        }
    }

    /**
     * Validates the base URL: https only (the manifest forbids cleartext); no query, fragment or
     * credentials. Returns the URL without trailing slashes, or null when unusable.
     */
    @Nullable
    static HttpUrl parseBaseUrl(@Nullable String supabaseUrl) {
        if (supabaseUrl == null) {
            return null;
        }
        String trimmed = supabaseUrl.trim().replaceAll("/+$", "");
        HttpUrl url = trimmed.isEmpty() ? null : HttpUrl.parse(trimmed);
        if (url == null || url.query() != null || url.fragment() != null
                || !url.username().isEmpty() || !url.password().isEmpty()) {
            return null;
        }
        return url.isHttps() ? url : null;
    }

    /**
     * No redirects (credentials must not be replayed to another target), a whole-call deadline,
     * and every response body capped at {@link #MAX_BODY_BYTES}.
     */
    static OkHttpClient hardenClient(OkHttpClient client) {
        return client.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
                .addInterceptor(chain -> {
                    okhttp3.Response response = chain.proceed(chain.request());
                    ResponseBody original = response.body();
                    if (original == null) {
                        return response;
                    }
                    ResponseBody capped = response.peekBody(MAX_BODY_BYTES);
                    original.close();
                    return response.newBuilder().body(capped).build();
                })
                .build();
    }

    private static AuthApi buildApi(OkHttpClient httpClient, HttpUrl base) {
        return new Retrofit.Builder()
                .baseUrl(base.newBuilder().addPathSegments("auth/v1/").build())
                .client(httpClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(AuthApi.class);
    }

    private static OkHttpClient defaultHttpClient() {
        // No logging interceptor: auth bodies carry the password and tokens.
        return new OkHttpClient.Builder()
                .connectTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
                .readTimeout(TIMEOUT_SEC, TimeUnit.SECONDS)
                .build();
    }

    private static String clean(@Nullable String email) {
        return email == null ? "" : email.trim();
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.trim().isEmpty();
    }
}
