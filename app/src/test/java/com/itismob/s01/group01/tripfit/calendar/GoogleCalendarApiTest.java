package com.itismob.s01.group01.tripfit.calendar;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;

import okhttp3.OkHttpClient;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import retrofit2.Response;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class GoogleCalendarApiTest {

    private static final String BEARER = "Bearer tok-123";
    private static final String CAL = "cal-1@group.calendar.google.com";

    private MockWebServer server;
    private GoogleCalendarApi api;

    @Before
    public void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        api = CalendarHttp.create(server.url("/calendar/v3/"));
    }

    @After
    public void tearDown() throws IOException {
        server.shutdown();
    }

    private static EventDraft draft() {
        return new EventDraft("trip-1", "stop-1", "Senso-ji", "Asakusa", "Desc",
                "2026-12-01T09:00:00", "2026-12-01T10:00:00", "Asia/Tokyo");
    }

    private JsonObject bodyOf(RecordedRequest request) {
        return JsonParser.parseString(request.getBody().readUtf8()).getAsJsonObject();
    }

    @Test
    public void listsOwnedCalendarsWithFieldMask() throws Exception {
        server.enqueue(new MockResponse().setBody(
                "{\"items\":[{\"id\":\"c1\",\"summary\":\"Trippings - Ana\"}]}"));
        Response<CalendarDtos.CalendarList> response = api.calendarList(BEARER, "owner",
                CalendarHttp.CALENDAR_LIST_FIELDS, null).execute();
        RecordedRequest request = server.takeRequest();
        assertEquals("GET", request.getMethod());
        assertEquals("/calendar/v3/users/me/calendarList", request.getRequestUrl().encodedPath());
        assertEquals("owner", request.getRequestUrl().queryParameter("minAccessRole"));
        assertEquals("nextPageToken,items(id,summary)", request.getRequestUrl().queryParameter("fields"));
        assertEquals(BEARER, request.getHeader("Authorization"));
        assertEquals("c1", response.body().items.get(0).id);
        assertEquals("Trippings - Ana", response.body().items.get(0).summary);
    }

    @Test
    public void createsACalendar() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"id\":\"" + CAL + "\"}"));
        Response<CalendarDtos.CalendarResource> response = api.insertCalendar(BEARER,
                new CalendarDtos.CalendarBody("Trippings - Ana", "Created by Trippings", "UTC"))
                .execute();
        RecordedRequest request = server.takeRequest();
        assertEquals("POST", request.getMethod());
        assertEquals("/calendar/v3/calendars", request.getRequestUrl().encodedPath());
        JsonObject body = bodyOf(request);
        assertEquals("Trippings - Ana", body.get("summary").getAsString());
        assertEquals("Created by Trippings", body.get("description").getAsString());
        assertEquals("UTC", body.get("timeZone").getAsString());
        assertEquals(CAL, response.body().id);
    }

    @Test
    public void listsEventsOfOneTripAndFollowsPages() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"nextPageToken\":\"p2\",\"items\":"
                + "[{\"id\":\"e1\",\"extendedProperties\":{\"private\":{\"tripfitTripId\":\"trip-1\","
                + "\"tripfitHash\":\"h\"}}}]}"));
        Response<CalendarDtos.EventList> first = api.events(BEARER, CAL, CalendarDtos.tripFilter("trip-1"),
                CalendarHttp.EVENT_FIELDS, null).execute();
        RecordedRequest request = server.takeRequest();
        assertEquals("/calendar/v3/calendars/cal-1@group.calendar.google.com/events",
                request.getRequestUrl().encodedPath());
        assertEquals("tripfitTripId=trip-1",
                request.getRequestUrl().queryParameter("privateExtendedProperty"));
        assertTrue(request.getRequestUrl().encodedQuery()
                .contains("privateExtendedProperty=tripfitTripId%3Dtrip-1"));
        assertEquals("false", request.getRequestUrl().queryParameter("showDeleted"));
        assertEquals("250", request.getRequestUrl().queryParameter("maxResults"));
        assertEquals("nextPageToken,items(id,extendedProperties/private)",
                request.getRequestUrl().queryParameter("fields"));
        assertNull(request.getRequestUrl().queryParameter("pageToken"));
        assertEquals("p2", first.body().nextPageToken);
        assertEquals("h", first.body().items.get(0).extendedProperties.privateProps
                .get(CalendarDtos.PROP_HASH));

        server.enqueue(new MockResponse().setBody("{\"items\":[]}"));
        api.events(BEARER, CAL, CalendarDtos.tripFilter("trip-1"), CalendarHttp.EVENT_FIELDS, "p2").execute();
        assertEquals("p2", server.takeRequest().getRequestUrl().queryParameter("pageToken"));
    }

    @Test
    public void insertsAnEventWithPrivateMarkersAndNoDefaultReminders() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"id\":\"x\"}"));
        EventDraft draft = draft();
        api.insertEvent(BEARER, CAL, CalendarDtos.EventBody.from(draft, false)).execute();
        RecordedRequest request = server.takeRequest();
        assertEquals("POST", request.getMethod());
        assertEquals("/calendar/v3/calendars/cal-1@group.calendar.google.com/events",
                request.getRequestUrl().encodedPath());
        JsonObject body = bodyOf(request);
        assertEquals(draft.eventId, body.get("id").getAsString());
        assertEquals("Senso-ji", body.get("summary").getAsString());
        assertEquals("Asakusa", body.get("location").getAsString());
        assertEquals("Desc", body.get("description").getAsString());
        assertEquals("2026-12-01T09:00:00",
                body.getAsJsonObject("start").get("dateTime").getAsString());
        assertEquals("Asia/Tokyo", body.getAsJsonObject("start").get("timeZone").getAsString());
        assertEquals("2026-12-01T10:00:00",
                body.getAsJsonObject("end").get("dateTime").getAsString());
        assertFalse(body.getAsJsonObject("reminders").get("useDefault").getAsBoolean());
        JsonObject marks = body.getAsJsonObject("extendedProperties").getAsJsonObject("private");
        assertEquals("trip-1", marks.get("tripfitTripId").getAsString());
        assertEquals("stop-1", marks.get("tripfitStopId").getAsString());
        assertEquals(draft.hash, marks.get("tripfitHash").getAsString());
        assertFalse(body.has("status"));
    }

    @Test
    public void aRestoredEventCarriesStatusConfirmed() throws Exception {
        server.enqueue(new MockResponse().setBody("{\"id\":\"x\"}"));
        EventDraft draft = draft();
        api.updateEvent(BEARER, CAL, draft.eventId, CalendarHttp.SEND_UPDATES_NONE,
                CalendarDtos.EventBody.from(draft, true)).execute();
        RecordedRequest request = server.takeRequest();
        assertEquals("PUT", request.getMethod());
        assertEquals("/calendar/v3/calendars/cal-1@group.calendar.google.com/events/"
                + draft.eventId, request.getRequestUrl().encodedPath());
        assertEquals("none", request.getRequestUrl().queryParameter("sendUpdates"));
        assertEquals("confirmed", bodyOf(request).get("status").getAsString());
    }

    @Test
    public void deletesAnEvent() throws Exception {
        server.enqueue(new MockResponse().setResponseCode(204));
        Response<Void> response = api.deleteEvent(BEARER, CAL, "evt1",
                CalendarHttp.SEND_UPDATES_NONE).execute();
        RecordedRequest request = server.takeRequest();
        assertEquals("DELETE", request.getMethod());
        assertEquals("/calendar/v3/calendars/cal-1@group.calendar.google.com/events/evt1",
                request.getRequestUrl().encodedPath());
        assertEquals(BEARER, request.getHeader("Authorization"));
        assertTrue(response.isSuccessful());
    }

    @Test
    public void neverFollowsRedirectsSoTheTokenStaysPut() throws Exception {
        MockWebServer other = new MockWebServer();
        other.start();
        try {
            server.enqueue(new MockResponse().setResponseCode(302)
                    .setHeader("Location", other.url("/steal").toString()));
            Response<CalendarDtos.CalendarList> response = api.calendarList(BEARER, "owner",
                    CalendarHttp.CALENDAR_LIST_FIELDS, null).execute();
            assertEquals(302, response.code());
            assertEquals(0, other.getRequestCount());
        } finally {
            other.shutdown();
        }
    }

    @Test
    public void clientHasTimeoutsAndOnlyTheBodyCapInterceptor() {
        OkHttpClient client = CalendarHttp.client();
        assertEquals(1, client.interceptors().size()); // the size cap: nothing that logs
        assertTrue(client.networkInterceptors().isEmpty());
        assertFalse(client.followRedirects());
        assertFalse(client.followSslRedirects());
        assertTrue(client.connectTimeoutMillis() > 0);
        assertTrue(client.readTimeoutMillis() > 0);
        assertTrue(client.callTimeoutMillis() > 0);
    }

    @Test
    public void productionBaseUrlIsGoogleOverHttps() {
        assertEquals("https://www.googleapis.com/calendar/v3/", CalendarHttp.BASE_URL);
    }
}
