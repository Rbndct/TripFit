package com.itismob.s01.group01.tripfit.backup;

import com.itismob.s01.group01.tripfit.data.remote.UserScope;
import com.itismob.s01.group01.tripfit.data.remote.dto.TripDocumentDeletion;
import com.itismob.s01.group01.tripfit.data.remote.dto.TripDocumentRow;

import okhttp3.ResponseBody;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.Headers;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.Query;
import retrofit2.http.Tag;

/**
 * PostgREST access to {@code trip_documents}; the base URL is {@code SUPABASE_URL + "/rest/v1/"}.
 * Every call takes a {@link UserScope} tag so it can only go out under the user it was prepared
 * for. The server fills {@code user_id} (from the token) and {@code updated_at}; neither is sent.
 *
 * <p>Package-private on purpose: only {@link TripBackupRepository} may call it, and it always
 * passes a non-null scope after the consent and session guards. An unscoped call would send
 * whichever user's token is current, so no other code can reach this interface.
 */
interface TripBackupApi {

    /** Insert or merge on the primary key {@code (user_id, trip_id)}. */
    @Headers("Prefer: resolution=merge-duplicates,return=minimal")
    @POST("trip_documents?on_conflict=user_id,trip_id")
    Call<ResponseBody> upsert(@Body TripDocumentRow row, @Tag UserScope scope);

    /**
     * {@code tripIdFilter} is a PostgREST filter expression such as {@code eq.<uuid>}. A PATCH
     * that matches no row still answers 204, which the repository reports as SUCCESS.
     */
    @Headers("Prefer: return=minimal")
    @PATCH("trip_documents")
    Call<ResponseBody> markDeleted(@Query("trip_id") String tripIdFilter,
                                   @Body TripDocumentDeletion body, @Tag UserScope scope);
}
