package com.itismob.s01.group01.tripfit.backup;

import android.util.Log;

import androidx.annotation.Nullable;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.itismob.s01.group01.tripfit.BuildConfig;
import com.itismob.s01.group01.tripfit.auth.Session;
import com.itismob.s01.group01.tripfit.auth.SessionEvents;
import com.itismob.s01.group01.tripfit.auth.SessionStore;
import com.itismob.s01.group01.tripfit.auth.TokenRefresher;
import com.itismob.s01.group01.tripfit.data.remote.SessionChangedException;
import com.itismob.s01.group01.tripfit.data.remote.SupabaseHttp;
import com.itismob.s01.group01.tripfit.data.remote.UserScope;
import com.itismob.s01.group01.tripfit.data.remote.dto.TripDocumentDeletion;
import com.itismob.s01.group01.tripfit.data.remote.dto.TripDocumentRow;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Objects;
import java.util.TimeZone;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.ResponseBody;
import okio.BufferedSource;
import retrofit2.Call;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Uploads one trip's backup snapshot, or marks it deleted, and reports what the attempt means as
 * an {@link UploadOutcome}. Blocking: call from a worker thread, never the main thread.
 *
 * <p>Nothing is sent unless a session exists and belongs to the user the work was prepared for,
 * and every request is tagged with that {@link UserScope} so a later account switch cannot send
 * it under another user's token. Neither tokens, snapshot JSON nor server error bodies are logged
 * or kept: only the PostgREST error code is read from a failed response.
 *
 * <p>Consent is checked first and at this lowest level: while {@code backupEnabled} is false
 * (or throws) every call answers {@link UploadOutcome#DISABLED} without touching the network.
 * The production default stays false until the per-user setting is wired in.
 *
 * <p>Retry-After is not honored here: WorkManager's backoff decides when to retry.
 */
public final class TripBackupRepository {

    /** PostgREST check_violation: the {@code doc} size cap on {@code trip_documents}. */
    private static final String CODE_CHECK_VIOLATION = "23514";
    /** Foreign key violation: the auth user behind this backup no longer exists. */
    private static final String CODE_FOREIGN_KEY = "23503";
    private static final String CODE_SERIALIZATION = "40001";
    private static final String CODE_DEADLOCK = "40P01";
    /** PostgREST schema-cache and missing-relation errors (PGRST2xx) happen during deploys. */
    private static final String CODE_SCHEMA_CACHE_PREFIX = "PGRST2";
    private static final int ERROR_PEEK_BYTES = 4096;
    private static final Pattern PG_ERROR_CODE = Pattern.compile("\"code\"\\s*:\\s*\"([0-9A-Za-z]{5,8})\"");
    private static final String PLACEHOLDER_BASE = "https://invalid.invalid";
    private static final String TAG = "TripBackup";
    /** Backup stays off until the real per-user setting is wired in (S8e). */
    private static final BooleanSupplier BACKUP_OFF = () -> false;

    private final TripBackupApi api;
    private final SessionStore sessionStore;
    private final LongSupplier clockMs;
    private final BooleanSupplier backupEnabled;
    private final Consumer<String> errorLog;

    TripBackupRepository(TripBackupApi api, SessionStore sessionStore, LongSupplier clockMs,
                         BooleanSupplier backupEnabled, Consumer<String> errorLog) {
        this.api = Objects.requireNonNull(api, "api");
        this.sessionStore = Objects.requireNonNull(sessionStore, "sessionStore");
        this.clockMs = Objects.requireNonNull(clockMs, "clockMs");
        this.backupEnabled = Objects.requireNonNull(backupEnabled, "backupEnabled");
        this.errorLog = Objects.requireNonNull(errorLog, "errorLog");
    }

    /**
     * The app's repository: the project URL only when it is https (credentials never go over
     * cleartext), the real interceptor and authenticator chain, the wall clock, and backup
     * disabled until the per-user setting exists.
     */
    public static TripBackupRepository create(SessionStore store, TokenRefresher refresher,
                                              SessionEvents events) {
        return create(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY, store, refresher, events,
                System::currentTimeMillis);
    }

    /**
     * The app's repository with the consent check supplied (the per-user setting, read at upload
     * time). Same https rule and interceptor chain as {@link #create(SessionStore, TokenRefresher, SessionEvents)}.
     */
    public static TripBackupRepository create(SessionStore store, TokenRefresher refresher,
                                              SessionEvents events, BooleanSupplier backupEnabled) {
        return create(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY, store, refresher, events,
                System::currentTimeMillis, backupEnabled);
    }

    /** Test seam: URL, key and clock injected; backup stays disabled. */
    static TripBackupRepository create(@Nullable String url, @Nullable String key, SessionStore store,
                                       TokenRefresher refresher, SessionEvents events, LongSupplier clockMs) {
        return create(url, key, store, refresher, events, clockMs, BACKUP_OFF);
    }

    /** Test seam: as above with the consent supplier injected. */
    static TripBackupRepository create(@Nullable String url, @Nullable String key, SessionStore store,
                                       TokenRefresher refresher, SessionEvents events, LongSupplier clockMs,
                                       BooleanSupplier backupEnabled) {
        // One https rule for the whole app: anything else resolves to a placeholder host.
        String safeUrl = SupabaseHttp.resolveBase(url).toString();
        OkHttpClient client = SupabaseHttp.userOrAnon(safeUrl, key, refresher, events);
        return new TripBackupRepository(apiFor(client, safeUrl), store, clockMs, backupEnabled,
                message -> Log.w(TAG, message));
    }

    /** Test seam: the Retrofit API over {@code client}. Nulls inside the document are preserved. */
    static TripBackupApi apiFor(OkHttpClient client, @Nullable String supabaseUrl) {
        String trimmed = supabaseUrl == null ? "" : supabaseUrl.trim().replaceAll("/+$", "");
        String root = HttpUrl.parse(trimmed) == null ? PLACEHOLDER_BASE : trimmed;
        return new Retrofit.Builder()
                .baseUrl(root + "/rest/v1/")
                .client(client)
                .addConverterFactory(GsonConverterFactory.create(new GsonBuilder().serializeNulls().create()))
                .build()
                .create(TripBackupApi.class);
    }

    /** Upserts the snapshot for {@code userId}'s trip. */
    public UploadOutcome uploadNow(@Nullable String userId, @Nullable TripSnapshot snapshot) {
        if (!isBackupEnabled()) {
            return UploadOutcome.DISABLED;
        }
        UploadOutcome blocked = sessionGuard(userId);
        if (blocked != null) {
            return blocked;
        }
        if (snapshot == null) {
            return UploadOutcome.INVALID;
        }
        if (!BackupEligibility.isEligible(snapshot.getTripId())) {
            return UploadOutcome.PERMANENT;
        }
        if (snapshot.getStatus() == TripSnapshot.Status.TOO_LARGE) {
            return UploadOutcome.TOO_LARGE;
        }
        JsonElement doc = snapshot.getStatus() == TripSnapshot.Status.OK ? parseObject(snapshot.getJson()) : null;
        if (doc == null) {
            return UploadOutcome.INVALID;
        }
        TripDocumentRow row = TripDocumentRow.of(snapshot.getTripId(), doc, snapshot.getSchema());
        UserScope scope = new UserScope(userId);
        return send(() -> api.upsert(row, scope), userId);
    }

    /**
     * Soft-deletes the server copy by PATCHing {@code {"deleted_at": <iso>}}. The timestamp is
     * only a hint: the SERVER owns the real value (a trigger stamps {@code now()}, wipes the doc
     * and makes the tombstone terminal). A PATCH that matches zero rows (for example because the
     * upload for this trip has not landed yet) still answers 204, which is reported as SUCCESS,
     * so the caller must chain a delete after any in-flight upload of the same trip (per-trip
     * unique work), or the row will be created later and never deleted.
     */
    public UploadOutcome markDeletedNow(@Nullable String userId, @Nullable String tripId) {
        if (!isBackupEnabled()) {
            return UploadOutcome.DISABLED;
        }
        UploadOutcome blocked = sessionGuard(userId);
        if (blocked != null) {
            return blocked;
        }
        if (!BackupEligibility.isEligible(tripId)) {
            return UploadOutcome.PERMANENT;
        }
        TripDocumentDeletion deletion = new TripDocumentDeletion(isoUtc(clockMs.getAsLong()));
        UserScope scope = new UserScope(userId);
        return send(() -> api.markDeleted("eq." + tripId, deletion, scope), userId);
    }

    /**
     * ISO-8601 UTC with milliseconds, e.g. {@code 2026-11-30T01:02:03.004Z}. Not
     * {@code java.time.Instant}: it needs API 26 and minSdk is 24. A new formatter per call,
     * because {@link SimpleDateFormat} is not thread-safe.
     */
    static String isoUtc(long epochMs) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        return format.format(new Date(epochMs));
    }

    @Override
    public String toString() {
        return "TripBackupRepository";
    }

    // ---- guards ----

    /** An unreadable setting behaves as off: consent is never assumed. */
    private boolean isBackupEnabled() {
        try {
            return backupEnabled.getAsBoolean();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** SIGNED_OUT unless the stored session exists and belongs to {@code userId}; else null. */
    @Nullable
    private UploadOutcome sessionGuard(@Nullable String userId) {
        Session session = currentSession();
        return userId == null || session == null || !userId.equals(session.userId)
                ? UploadOutcome.SIGNED_OUT : null;
    }

    @Nullable
    private Session currentSession() {
        try {
            return sessionStore.get();
        } catch (RuntimeException e) {
            return null; // an unreadable store behaves as signed out
        }
    }

    @Nullable
    private static JsonElement parseObject(@Nullable String json) {
        if (json == null) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(json);
            return parsed.isJsonObject() ? parsed : null;
        } catch (JsonParseException e) {
            return null;
        }
    }

    // ---- sending and mapping ----

    /** The call is built inside the try so a Retrofit parse error cannot escape into a worker. */
    private UploadOutcome send(Supplier<Call<ResponseBody>> call, String userId) {
        Response<ResponseBody> response;
        try {
            response = call.get().execute();
        } catch (IOException e) {
            return isSessionChanged(e) ? UploadOutcome.SIGNED_OUT : UploadOutcome.RETRYABLE;
        } catch (RuntimeException e) {
            // Class name only: the message can echo a token or trip content. Never PERMANENT,
            // so a bug here cannot silently drop a user's backup.
            errorLog.accept("backup request failed: " + e.getClass().getName());
            return UploadOutcome.RETRYABLE;
        }
        try {
            return map(response, userId);
        } finally {
            closeQuietly(response.body());
            closeQuietly(response.errorBody());
        }
    }

    private UploadOutcome map(Response<ResponseBody> response, String userId) {
        int code = response.code();
        if (response.isSuccessful()) {
            return UploadOutcome.SUCCESS;
        }
        if (code == 401) {
            // The authenticator already refreshed and retried once; a 401 that still arrives is
            // retryable only while this user's session survives (a dead refresh clears it).
            Session session = currentSession();
            return session != null && userId.equals(session.userId)
                    ? UploadOutcome.RETRYABLE : UploadOutcome.SIGNED_OUT;
        }
        if (code >= 300 && code < 400) {
            return UploadOutcome.PERMANENT; // redirects are never followed (credentials stay put)
        }
        String pgCode = errorCode(response.errorBody());
        if (code == 409) {
            return mapConflict(pgCode);
        }
        if (code == 413) {
            return UploadOutcome.TOO_LARGE;
        }
        // 402, 404 and PGRST2xx show up while the schema or table is being deployed.
        if (code == 402 || code == 404 || code == 408 || code == 429 || code >= 500
                || (pgCode != null && pgCode.startsWith(CODE_SCHEMA_CACHE_PREFIX))) {
            return UploadOutcome.RETRYABLE;
        }
        // Every other 4xx (400/403/422, PostgREST 22P05, ...) is permanent, except the size cap.
        return CODE_CHECK_VIOLATION.equals(pgCode) ? UploadOutcome.TOO_LARGE : UploadOutcome.PERMANENT;
    }

    private static UploadOutcome mapConflict(@Nullable String pgCode) {
        if (CODE_SERIALIZATION.equals(pgCode) || CODE_DEADLOCK.equals(pgCode)) {
            return UploadOutcome.RETRYABLE;
        }
        // The auth user is gone, so the row can never be stored.
        return CODE_FOREIGN_KEY.equals(pgCode) ? UploadOutcome.PERMANENT : UploadOutcome.RETRYABLE;
    }

    /** Only the PostgREST error code; the rest of the body can echo trip content and is dropped. */
    @Nullable
    private static String errorCode(@Nullable ResponseBody body) {
        if (body == null) {
            return null;
        }
        try {
            BufferedSource source = body.source();
            source.request(ERROR_PEEK_BYTES);
            long available = Math.min(source.getBuffer().size(), ERROR_PEEK_BYTES);
            Matcher matcher = PG_ERROR_CODE.matcher(source.getBuffer().clone().readUtf8(available));
            return matcher.find() ? matcher.group(1) : null;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static boolean isSessionChanged(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause() == t ? null : t.getCause()) {
            if (t instanceof SessionChangedException) {
                return true;
            }
        }
        return false;
    }

    private static void closeQuietly(@Nullable ResponseBody body) {
        if (body != null) {
            body.close();
        }
    }
}
