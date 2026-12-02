package com.itismob.s01.group01.tripfit.calendar;

import java.util.Collections;
import java.util.concurrent.TimeUnit;

import okhttp3.ConnectionSpec;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.ResponseBody;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Builds the Google Calendar client. Deliberately plain: no logging interceptor (requests carry
 * the access token and trip content), no redirects (the token must not follow a redirect to
 * another host), modern TLS only, and a 4 MB cap per response (event lists can be large, so the
 * auth client's smaller cap does not fit). A body over the cap fails the call.
 */
public final class CalendarHttp {

    public static final String BASE_URL = "https://www.googleapis.com/calendar/v3/";
    public static final String SEND_UPDATES_NONE = "none";
    static final String CALENDAR_LIST_FIELDS = "nextPageToken,items(id,summary)";
    static final String EVENT_FIELDS = "nextPageToken,items(id,extendedProperties/private)";

    static final long MAX_BODY_BYTES = 4L * 1024 * 1024;

    private static final int CONNECT_TIMEOUT_SEC = 15;
    private static final int READ_TIMEOUT_SEC = 20;
    private static final int CALL_TIMEOUT_SEC = 30;

    private CalendarHttp() {
    }

    public static GoogleCalendarApi create() {
        return create(HttpUrl.get(BASE_URL));
    }

    /** Test seam: a MockWebServer base URL (must end with "/"). */
    static GoogleCalendarApi create(HttpUrl base) {
        return new Retrofit.Builder()
                .baseUrl(base)
                .client(client(!base.isHttps()))
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(GoogleCalendarApi.class);
    }

    static OkHttpClient client() {
        return client(false);
    }

    /** {@code cleartext} is only for the local MockWebServer in tests. */
    private static OkHttpClient client(boolean cleartext) {
        return new OkHttpClient.Builder()
                .connectionSpecs(Collections.singletonList(
                        cleartext ? ConnectionSpec.CLEARTEXT : ConnectionSpec.MODERN_TLS))
                .addInterceptor(chain -> {
                    okhttp3.Response response = chain.proceed(chain.request());
                    ResponseBody original = response.body();
                    if (original == null) {
                        return response;
                    }
                    ResponseBody capped = response.peekBody(MAX_BODY_BYTES + 1);
                    original.close();
                    if (capped.contentLength() > MAX_BODY_BYTES) {
                        throw new ResponseTooLargeException();
                    }
                    return response.newBuilder().body(capped).build();
                })
                .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
                .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build();
    }
}
