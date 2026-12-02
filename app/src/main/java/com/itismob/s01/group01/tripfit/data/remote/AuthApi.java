package com.itismob.s01.group01.tripfit.data.remote;

import com.itismob.s01.group01.tripfit.data.remote.dto.AuthCredentialsRequest;
import com.itismob.s01.group01.tripfit.data.remote.dto.AuthSessionDto;
import com.itismob.s01.group01.tripfit.data.remote.dto.AuthUserDto;
import com.itismob.s01.group01.tripfit.data.remote.dto.IdTokenRequest;
import com.itismob.s01.group01.tripfit.data.remote.dto.RefreshRequest;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.POST;

/**
 * Supabase Auth (GoTrue) over REST; the base URL is {@code SUPABASE_URL + "/auth/v1/"}.
 *
 * <p>Headers are per call so the caller decides them: {@code apikey} is the publishable/anon key, and
 * {@code authorization} is null for the three grant calls (Retrofit omits a null header) unless a
 * legacy JWT anon key needs {@code Bearer}. Only {@link #logout} and {@link #getUser} carry the user's access token.
 */
public interface AuthApi {

    @POST("signup")
    Call<AuthSessionDto> signUp(@Header("apikey") String apiKey,
                                @Header("Authorization") String authorization,
                                @Body AuthCredentialsRequest body);

    @POST("token?grant_type=password")
    Call<AuthSessionDto> signInWithPassword(@Header("apikey") String apiKey,
                                            @Header("Authorization") String authorization,
                                            @Body AuthCredentialsRequest body);

    /** Exchanges a Google ID token (plus the raw nonce) for a Supabase session. */
    @POST("token?grant_type=id_token")
    Call<AuthSessionDto> signInWithIdToken(@Header("apikey") String apiKey,
                                           @Header("Authorization") String authorization,
                                           @Body IdTokenRequest body);

    @POST("token?grant_type=refresh_token")
    Call<AuthSessionDto> refresh(@Header("apikey") String apiKey,
                                 @Header("Authorization") String authorization,
                                 @Body RefreshRequest body);

    /** The signed-in user's profile; {@code bearer} is "Bearer &lt;user access token&gt;". */
    @GET("user")
    Call<AuthUserDto> getUser(@Header("apikey") String apiKey,
                              @Header("Authorization") String bearer);

    /** Revokes this device's session only ({@code scope=local}); {@code bearer} is "Bearer &lt;user access token&gt;". */
    @POST("logout?scope=local")
    Call<ResponseBody> logout(@Header("apikey") String apiKey,
                              @Header("Authorization") String bearer);
}
