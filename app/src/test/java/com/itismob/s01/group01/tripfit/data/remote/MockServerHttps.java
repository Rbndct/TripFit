package com.itismob.s01.group01.tripfit.data.remote;

import java.io.IOException;

import okhttp3.HttpUrl;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.mockwebserver.MockWebServer;

/**
 * Production code only talks https, but MockWebServer is plain http. Tests address the server as
 * {@code https://localhost:<port>/} and add {@link #rewriteToHttp()} as the LAST application
 * interceptor, which downgrades the wire request to http and hands the original https request
 * back on the response (so authenticators and header interceptors see what production sees).
 */
public final class MockServerHttps {

    private MockServerHttps() {
    }

    /** {@code https://localhost:<port>/} for a started server. */
    public static HttpUrl base(MockWebServer server) {
        return server.url("/").newBuilder().scheme("https").build();
    }

    /** Replaces a leading {@code http://} so the URL passes the production https rule. */
    public static String https(String url) {
        return url == null ? null : url.replaceFirst("http://", "https://");
    }

    public static Interceptor rewriteToHttp() {
        return new Interceptor() {
            @Override
            public Response intercept(Chain chain) throws IOException {
                Request original = chain.request();
                if (!original.url().isHttps() || !isLocal(original.url().host())) {
                    return chain.proceed(original);
                }
                Request wire = original.newBuilder().url(original.url().newBuilder().scheme("http").build()).build();
                return chain.proceed(wire).newBuilder().request(original).build();
            }
        };
    }

    /** The client with the downgrade appended after every interceptor it already has. */
    public static OkHttpClient wrap(OkHttpClient client) {
        return client.newBuilder().addInterceptor(rewriteToHttp()).build();
    }

    private static boolean isLocal(String host) {
        return host.equals("localhost") || host.equals("127.0.0.1");
    }
}
