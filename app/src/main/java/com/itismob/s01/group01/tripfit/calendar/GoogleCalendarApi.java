package com.itismob.s01.group01.tripfit.calendar;

import androidx.annotation.Nullable;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.Header;
import retrofit2.http.POST;
import retrofit2.http.PUT;
import retrofit2.http.Path;
import retrofit2.http.Query;

/**
 * The few Google Calendar v3 calls the sync needs. {@code bearer} is "Bearer &lt;access token&gt;",
 * passed per call because the token can change mid-sync (reauthorisation).
 */
public interface GoogleCalendarApi {

    @GET("users/me/calendarList")
    Call<CalendarDtos.CalendarList> calendarList(@Header("Authorization") String bearer,
                                                 @Query("minAccessRole") String minAccessRole,
                                                 @Query("fields") String fields,
                                                 @Nullable @Query("pageToken") String pageToken);

    @POST("calendars")
    Call<CalendarDtos.CalendarResource> insertCalendar(@Header("Authorization") String bearer,
                                                       @Body CalendarDtos.CalendarBody body);

    @GET("calendars/{calendarId}/events?showDeleted=false&maxResults=250")
    Call<CalendarDtos.EventList> events(@Header("Authorization") String bearer,
                                        @Path("calendarId") String calendarId,
                                        @Query(value = "privateExtendedProperty", encoded = true) String propertyFilter,
                                        @Query("fields") String fields,
                                        @Nullable @Query("pageToken") String pageToken);

    @POST("calendars/{calendarId}/events")
    Call<CalendarDtos.EventResource> insertEvent(@Header("Authorization") String bearer,
                                                 @Path("calendarId") String calendarId,
                                                 @Body CalendarDtos.EventBody body);

    @PUT("calendars/{calendarId}/events/{eventId}")
    Call<CalendarDtos.EventResource> updateEvent(@Header("Authorization") String bearer,
                                                 @Path("calendarId") String calendarId,
                                                 @Path("eventId") String eventId,
                                                 @Query("sendUpdates") String sendUpdates,
                                                 @Body CalendarDtos.EventBody body);

    @DELETE("calendars/{calendarId}/events/{eventId}")
    Call<Void> deleteEvent(@Header("Authorization") String bearer,
                           @Path("calendarId") String calendarId,
                           @Path("eventId") String eventId,
                           @Query("sendUpdates") String sendUpdates);
}
